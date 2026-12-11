package cn.boheng.frame.module.transport.service;

import cn.boheng.frame.framework.tenant.core.util.TenantUtils;
import cn.boheng.frame.module.transport.api.enums.TransportOperationStatus;
import cn.boheng.frame.module.transport.api.enums.TransportOperationType;
import cn.boheng.frame.module.transport.dal.dataobject.TransportItemDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportOperationDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportOrderDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportRequestDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportRouteConfigDO;
import cn.boheng.frame.module.transport.dal.mysql.TransportItemMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportOperationMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportOrderMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportRequestMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportRouteConfigMapper;
import cn.boheng.frame.module.transport.simulation.agv.SimAgvClient;
import cn.boheng.frame.module.wms.api.TransportWmsApi;
import cn.hutool.json.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

import static cn.boheng.frame.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_ORDER_NOT_EXECUTABLE;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_ORDER_NOT_EXISTS;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_ROUTE_NOT_FOUND;

/** 把已创建的运输单下发给仿真车，并按回调推进状态、完成 WMS 移库。 */
@Service
public class TransportOrderDispatchService {

    @Resource
    private TransportOrderMapper orderMapper;
    @Resource
    private TransportRequestMapper requestMapper;
    @Resource
    private TransportItemMapper itemMapper;
    @Resource
    private TransportOperationMapper operationMapper;
    @Resource
    private TransportRouteConfigMapper routeConfigMapper;
    @Resource
    private TransportWmsApi transportWmsApi;
    @Resource
    private SimAgvClient simAgvClient;
    @Resource
    private TransactionTemplate transactionTemplate;

    /** 执行一张已创建的运输单。 */
    public void execute(Long orderId) {
        TransportOrderDO located = TenantUtils.executeIgnore(() -> orderMapper.selectById(orderId));
        if (located == null) {
            throw exception(TRANSPORT_ORDER_NOT_EXISTS);
        }
        TenantUtils.execute(located.getTenantId(), () -> dispatch(orderId));
    }

    /** 处理仿真车 taskState 回调。taskId 使用运输单号。 */
    public void onTaskState(String taskId, String runState) {
        TransportOrderDO located = TenantUtils.executeIgnore(() ->
                orderMapper.selectOne(TransportOrderDO::getOrderNo, taskId));
        if (located == null) {
            return;
        }
        TenantUtils.execute(located.getTenantId(), () -> applyTaskState(located.getId(), runState));
    }

    /** 处理仿真车 waitSignal 回调，只记录等待站点，不结束任务。 */
    public void onWaitSignal(String taskId, String station) {
        TransportOrderDO located = TenantUtils.executeIgnore(() ->
                orderMapper.selectOne(TransportOrderDO::getOrderNo, taskId));
        if (located == null) {
            return;
        }
        TenantUtils.execute(located.getTenantId(), () -> {
            TransportOperationDO operation = findOperation(located.getId());
            if (operation == null || isTerminal(operation.getStatus())) {
                return;
            }
            operation.setStatus(TransportOperationStatus.WAITING_EXTERNAL.name());
            operation.setWaitingStationCode(station);
            operationMapper.updateById(operation);
        });
    }

    private void dispatch(Long orderId) {
        TransportOrderDO order = orderMapper.selectById(orderId);
        if (order == null) {
            throw exception(TRANSPORT_ORDER_NOT_EXISTS);
        }
        if (!"CREATED".equals(order.getStatus())) {
            throw exception(TRANSPORT_ORDER_NOT_EXECUTABLE, order.getOrderNo(), order.getStatus());
        }
        TransportRouteConfigDO route = routeConfigMapper.selectEnabledByCode(order.getRouteCode());
        if (route == null) {
            throw exception(TRANSPORT_ROUTE_NOT_FOUND, order.getRouteCode());
        }
        List<TransportItemDO> items = itemMapper.selectByOrderIds(List.of(orderId));
        if (items.isEmpty()) {
            throw exception(TRANSPORT_ORDER_NOT_EXECUTABLE, order.getOrderNo(), "NO_ITEM");
        }
        TransportItemDO item = items.get(0);
        JSONObject body = buildStartTask(order, route, item);
        transactionTemplate.executeWithoutResult(status -> markDispatched(order, item, body));
        JSONObject ack;
        try {
            ack = simAgvClient.startTask(body);
        } catch (RuntimeException ex) {
            transactionTemplate.executeWithoutResult(status -> markFailed(orderId, "AGV_UNREACHABLE", ex.getMessage()));
            throw ex;
        }
        if (ack.getInt("code", 1) != 0) {
            String message = ack.getStr("message", "仿真车拒单");
            transactionTemplate.executeWithoutResult(status -> markFailed(orderId, "AGV_REJECTED", message));
            throw exception(TRANSPORT_ORDER_NOT_EXECUTABLE, order.getOrderNo(), message);
        }
    }

    private void applyTaskState(Long orderId, String runState) {
        transactionTemplate.executeWithoutResult(status -> {
            TransportOrderDO order = orderMapper.selectById(orderId);
            TransportOperationDO operation = findOperation(orderId);
            if (order == null || "COMPLETED".equals(order.getStatus()) || "FAILED".equals(order.getStatus())) {
                return;
            }
            if ("1".equals(runState)) {
                order.setStatus("EXECUTING");
                if (order.getStartAt() == null) {
                    order.setStartAt(LocalDateTime.now());
                }
                orderMapper.updateById(order);
                touchRequest(order.getRequestId(), "EXECUTING");
                if (operation != null && !isTerminal(operation.getStatus())) {
                    operation.setStatus(TransportOperationStatus.RUNNING.name());
                    operationMapper.updateById(operation);
                }
                return;
            }
            if ("2".equals(runState)) {
                complete(order, operation);
                return;
            }
            if ("255".equals(runState)) {
                markFailed(orderId, "AGV_ERROR", "仿真车回报执行失败");
            }
        });
    }

    private void complete(TransportOrderDO order, TransportOperationDO operation) {
        List<TransportItemDO> items = itemMapper.selectByOrderIds(List.of(order.getId()));
        if (items.isEmpty()) {
            markFailed(order.getId(), "NO_ITEM", "运输单没有明细");
            return;
        }
        TransportItemDO item = items.get(0);
        try {
            transportWmsApi.commitMaterialTransfer(item.getMaterialInstanceId(), item.getTargetSlotId(),
                    order.getOrderNo(), "HO-" + order.getOrderNo());
        } catch (RuntimeException ex) {
            markFailed(order.getId(), "WMS_COMMIT_FAILED", ex.getMessage());
            return;
        }
        item.setStatus("DELIVERED");
        item.setCurrentSlotId(item.getTargetSlotId());
        item.setCurrentSlotCode(item.getTargetSlotCode());
        item.setUnloadedAt(LocalDateTime.now());
        itemMapper.updateById(item);
        order.setStatus("COMPLETED");
        order.setLoadedItemCount(1);
        order.setFinishAt(LocalDateTime.now());
        orderMapper.updateById(order);
        touchRequest(order.getRequestId(), "COMPLETED");
        if (operation != null) {
            operation.setStatus(TransportOperationStatus.SUCCEEDED.name());
            operation.setFinishedAt(LocalDateTime.now());
            operationMapper.updateById(operation);
        }
    }

    private void markDispatched(TransportOrderDO order, TransportItemDO item, JSONObject body) {
        order.setStatus("DISPATCHED");
        order.setDispatchAt(LocalDateTime.now());
        order.setPrimaryExecutorCode("AGV-SIM-01");
        orderMapper.updateById(order);
        touchRequest(order.getRequestId(), "EXECUTING");
        TransportOperationDO operation = TransportOperationDO.builder()
                .operationNo(order.getOrderNo() + "-COMPOSITE")
                .orderId(order.getId())
                .itemId(item.getId())
                .cycleNo(1)
                .operationSeq(10)
                .operationType(TransportOperationType.COMPOSITE_TRANSFER.name())
                .executorType("AGV")
                .sourceSlotId(item.getSourceSlotId())
                .targetSlotId(item.getTargetSlotId())
                .requestPayload(body.toString())
                .idempotencyKey(order.getOrderNo() + ":1:COMPOSITE")
                .status(TransportOperationStatus.ACCEPTED.name())
                .attempt(1)
                .maxAttempts(1)
                .startedAt(LocalDateTime.now())
                .version(0)
                .build();
        operationMapper.insert(operation);
    }

    private void markFailed(Long orderId, String code, String message) {
        TransportOrderDO order = orderMapper.selectById(orderId);
        if (order == null || "COMPLETED".equals(order.getStatus())) {
            return;
        }
        order.setStatus("FAILED");
        order.setFailureCode(code);
        order.setFailureMessage(trim(message));
        order.setFinishAt(LocalDateTime.now());
        orderMapper.updateById(order);
        touchRequest(order.getRequestId(), "FAILED");
        TransportOperationDO operation = findOperation(orderId);
        if (operation != null && !isTerminal(operation.getStatus())) {
            operation.setStatus(TransportOperationStatus.FAILED.name());
            operation.setErrorCode(code);
            operation.setErrorMessage(trim(message));
            operation.setFinishedAt(LocalDateTime.now());
            operationMapper.updateById(operation);
        }
    }

    private void touchRequest(Long requestId, String status) {
        if (requestId == null) {
            return;
        }
        TransportRequestDO request = requestMapper.selectById(requestId);
        if (request == null) {
            return;
        }
        request.setStatus(status);
        requestMapper.updateById(request);
    }

    private TransportOperationDO findOperation(Long orderId) {
        return operationMapper.selectOne(new LambdaQueryWrapper<TransportOperationDO>()
                .eq(TransportOperationDO::getOrderId, orderId)
                .eq(TransportOperationDO::getOperationType, TransportOperationType.COMPOSITE_TRANSFER.name())
                .orderByDesc(TransportOperationDO::getId)
                .last("LIMIT 1"));
    }

    private static boolean isTerminal(String status) {
        return TransportOperationStatus.SUCCEEDED.name().equals(status)
                || TransportOperationStatus.FAILED.name().equals(status);
    }

    private static JSONObject buildStartTask(TransportOrderDO order, TransportRouteConfigDO route, TransportItemDO item) {
        JSONObject step1 = new JSONObject();
        step1.set("taskName", "PICK");
        step1.set("sourceArea", route.getSourceZoneCode());
        step1.set("sourcePos", item.getSourceSlotCode());
        step1.set("agvArea", "HC_1");
        step1.set("agvPos", "1");
        JSONObject step2 = new JSONObject();
        step2.set("taskName", "MOVE");
        step2.set("agvStationName", route.getTargetStationCode());
        JSONObject step3 = new JSONObject();
        step3.set("taskName", "PLACE");
        step3.set("agvArea", "HC_1");
        step3.set("agvPos", "1");
        step3.set("desArea", route.getTargetZoneCode());
        step3.set("desPos", item.getTargetSlotCode());
        JSONObject command = new JSONObject();
        command.set("taskType", "TUBE".equals(route.getCargoKind()) ? "2" : "1");
        command.set("plateType", route.getPlateType() == null ? route.getCargoKind() : route.getPlateType());
        command.set("step1", step1);
        command.set("step2", step2);
        command.set("step3", step3);
        JSONObject body = new JSONObject();
        body.set("taskId", order.getOrderNo());
        body.set("agvCmdList", List.of(command));
        return body;
    }

    private static String trim(String message) {
        if (message == null) {
            return "";
        }
        return message.length() > 500 ? message.substring(0, 500) : message;
    }
}
