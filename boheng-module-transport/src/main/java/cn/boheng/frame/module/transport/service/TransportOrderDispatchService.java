package cn.boheng.frame.module.transport.service;

import cn.boheng.frame.framework.tenant.core.util.TenantUtils;
import cn.boheng.frame.module.transport.api.enums.TransportOperationStatus;
import cn.boheng.frame.module.transport.api.enums.TransportOperationType;
import cn.boheng.frame.module.transport.dal.dataobject.TransportItemDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportOperationDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportOrderDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportRequestDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportRouteConfigDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportVehicleDO;
import cn.boheng.frame.module.transport.dal.mysql.TransportItemMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportOperationMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportOrderMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportRequestMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportRouteConfigMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportVehicleMapper;
import cn.boheng.frame.module.transport.client.agv.StandardAgvClient;
import cn.boheng.frame.module.wms.api.TransportWmsApi;
import cn.hutool.json.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static cn.boheng.frame.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_ORDER_NOT_EXECUTABLE;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_ORDER_NOT_EXISTS;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_ROUTE_NOT_FOUND;

/** 把已创建的运输单按车辆与车载库位承载能力选车选位后下发给 AGV，并按回调推进状态、完成 WMS 移库、释位与趟间自动接力。 */
@Slf4j
@Service
public class TransportOrderDispatchService {

    /** 趟间自动接力异步线程，避免在回调线程内同步重入。 */
    private final ExecutorService relayExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "transport-trip-relay");
        t.setDaemon(true);
        return t;
    });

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
    private TransportVehicleMapper vehicleMapper;
    @Resource
    private TransportVehicleService vehicleService;
    @Resource
    private TransportWmsApi transportWmsApi;
    @Resource
    private StandardAgvClient standardAgvClient;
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

    /** 处理 AGV taskState 回调。taskId 使用运输单号。 */
    public void onTaskState(String taskId, String runState) {
        TransportOrderDO located = TenantUtils.executeIgnore(() ->
                orderMapper.selectOne(TransportOrderDO::getOrderNo, taskId));
        if (located == null) {
            return;
        }
        Long nextOrderId = TenantUtils.execute(located.getTenantId(), () -> applyTaskState(located.getId(), runState));
        if (nextOrderId != null) {
            relayExecutor.submit(() -> {
                try {
                    log.info("[transport] 上一趟 {} 已完成，自动接力执行下一趟 orderId={}", taskId, nextOrderId);
                    execute(nextOrderId);
                } catch (RuntimeException ex) {
                    log.warn("[transport] 自动接力下一趟 orderId={} 未能立即下发（保留在 CREATED 等重试）: {}",
                            nextOrderId, ex.getMessage());
                }
            });
        }
    }

    /**
     * 处理 AGV waitSignal 回调：记录协同等待，完成门禁协同后下发 startAgain 放行。
     * 回调线程只落等待状态，放行在异步线程执行，避免卡住车端上报。
     */
    public void onWaitSignal(String taskId, String station) {
        TransportOrderDO located = TenantUtils.executeIgnore(() ->
                orderMapper.selectOne(TransportOrderDO::getOrderNo, taskId));
        if (located == null) {
            return;
        }
        Boolean shouldResume = TenantUtils.execute(located.getTenantId(),
                () -> markWaitingExternal(located.getId(), station));
        if (!Boolean.TRUE.equals(shouldResume)) {
            return;
        }
        relayExecutor.submit(() -> {
            try {
                TenantUtils.execute(located.getTenantId(), () -> resumeAfterWait(located.getId(), station));
            } catch (RuntimeException ex) {
                log.warn("[transport] 任务 {} 在站点 {} 放行失败: {}", taskId, station, ex.getMessage());
                TenantUtils.execute(located.getTenantId(),
                        () -> markFailed(located.getId(), "AGV_RESUME_FAILED", ex.getMessage()));
            }
        });
    }

    /** 将复合动作切到 WAITING_EXTERNAL；同一站点重复 waitSignal 不再二次放行。 */
    private boolean markWaitingExternal(Long orderId, String station) {
        TransportOrderDO order = orderMapper.selectById(orderId);
        if (order == null || "COMPLETED".equals(order.getStatus()) || "FAILED".equals(order.getStatus())) {
            return false;
        }
        TransportOperationDO operation = findOperation(orderId);
        if (operation == null || isTerminal(operation.getStatus())) {
            return false;
        }
        if (TransportOperationStatus.WAITING_EXTERNAL.name().equals(operation.getStatus())
                && stationEquals(operation.getWaitingStationCode(), station)) {
            return false;
        }
        operation.setStatus(TransportOperationStatus.WAITING_EXTERNAL.name());
        operation.setWaitingStationCode(station);
        operationMapper.updateById(operation);
        return true;
    }

    /**
     * 协同放行：路线要求过门时先记开门台账，再向车端发 startAgain，并把主动作恢复为 RUNNING。
     */
    private void resumeAfterWait(Long orderId, String station) {
        TransportOrderDO order = orderMapper.selectById(orderId);
        if (order == null || "COMPLETED".equals(order.getStatus()) || "FAILED".equals(order.getStatus())) {
            return;
        }
        TransportOperationDO operation = findOperation(orderId);
        if (operation == null || isTerminal(operation.getStatus())) {
            return;
        }
        if (hasSucceededResume(orderId, station)) {
            return;
        }
        TransportRouteConfigDO route = routeConfigMapper.selectEnabledByCode(order.getRouteCode());
        if (route != null && Boolean.TRUE.equals(route.getDoorRequired())) {
            recordSucceededSideOperation(order, operation, TransportOperationType.OPEN_DOOR, "DOOR",
                    order.getOrderNo() + ":DOOR:" + defaultStation(station), 20);
        }
        TransportVehicleDO vehicle = order.getPrimaryExecutorId() == null
                ? null : vehicleMapper.selectById(order.getPrimaryExecutorId());
        String endpointUrl = vehicle == null ? null : vehicle.getEndpointUrl();
        JSONObject ack = standardAgvClient.startAgain(endpointUrl, order.getOrderNo());
        if (ack.getInt("code", 1) != 0) {
            markFailed(orderId, "AGV_RESUME_REJECTED", ack.getStr("message", "AGV 拒绝继续执行"));
            return;
        }
        recordSucceededSideOperation(order, operation, TransportOperationType.RESUME_TASK, "AGV",
                order.getOrderNo() + ":RESUME:" + defaultStation(station), 30);
        operation.setStatus(TransportOperationStatus.RUNNING.name());
        operationMapper.updateById(operation);
        log.info("[transport] 任务 {} 已在站点 {} 完成协同并下发 startAgain", order.getOrderNo(), station);
    }

    /** 记录开门或放行这类协同动作台账，已存在同幂等键则跳过。 */
    private void recordSucceededSideOperation(TransportOrderDO order, TransportOperationDO parent,
                                              TransportOperationType type, String executorType,
                                              String idempotencyKey, int seqOffset) {
        TransportOperationDO existing = operationMapper.selectOne(new LambdaQueryWrapper<TransportOperationDO>()
                .eq(TransportOperationDO::getIdempotencyKey, idempotencyKey)
                .last("LIMIT 1"));
        if (existing != null) {
            return;
        }
        int parentSeq = parent.getOperationSeq() == null ? 10 : parent.getOperationSeq();
        TransportOperationDO side = TransportOperationDO.builder()
                .operationNo(order.getOrderNo() + "-" + type.name())
                .orderId(order.getId())
                .itemId(parent.getItemId())
                .cycleNo(parent.getCycleNo())
                .operationSeq(parentSeq + seqOffset)
                .operationType(type.name())
                .executorType(executorType)
                .executorId(parent.getExecutorId())
                .waitingStationCode(parent.getWaitingStationCode())
                .idempotencyKey(idempotencyKey)
                .status(TransportOperationStatus.SUCCEEDED.name())
                .attempt(1)
                .maxAttempts(1)
                .startedAt(LocalDateTime.now())
                .finishedAt(LocalDateTime.now())
                .version(0)
                .build();
        operationMapper.insert(side);
    }

    /** 判断该站点是否已经成功下发过 startAgain。 */
    private boolean hasSucceededResume(Long orderId, String station) {
        TransportOrderDO order = orderMapper.selectById(orderId);
        if (order == null) {
            return false;
        }
        TransportOperationDO resume = operationMapper.selectOne(new LambdaQueryWrapper<TransportOperationDO>()
                .eq(TransportOperationDO::getOrderId, orderId)
                .eq(TransportOperationDO::getOperationType, TransportOperationType.RESUME_TASK.name())
                .eq(TransportOperationDO::getIdempotencyKey,
                        order.getOrderNo() + ":RESUME:" + defaultStation(station))
                .eq(TransportOperationDO::getStatus, TransportOperationStatus.SUCCEEDED.name())
                .last("LIMIT 1"));
        return resume != null;
    }

    private static boolean stationEquals(String left, String right) {
        return defaultStation(left).equals(defaultStation(right));
    }

    private static String defaultStation(String station) {
        return station == null || station.isBlank() ? "UNKNOWN" : station.trim();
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

        // 在事务内完成选车、预占车载库位、落 DISPATCHED 状态，再发 HTTP，避免回调先到造成并发覆盖
        DispatchEnvelope envelope = transactionTemplate.execute(status -> {
            TransportVehicleService.VehicleAllocation allocation = vehicleService.allocateForOrder(order, route, items);
            JSONObject body = buildStartTask(order, route, items);
            markDispatched(order, items.get(0), allocation.getVehicle(), body);
            return new DispatchEnvelope(allocation.getVehicle().getEndpointUrl(), body);
        });
        if (envelope == null) {
            return;
        }

        JSONObject ack;
        try {
            ack = standardAgvClient.startTask(envelope.endpointUrl(), envelope.body());
        } catch (RuntimeException ex) {
            transactionTemplate.executeWithoutResult(status -> markFailed(orderId, "AGV_UNREACHABLE", ex.getMessage()));
            throw ex;
        }
        if (ack.getInt("code", 1) != 0) {
            String message = ack.getStr("message", "AGV 拒单");
            transactionTemplate.executeWithoutResult(status -> markFailed(orderId, "AGV_REJECTED", message));
            throw exception(TRANSPORT_ORDER_NOT_EXECUTABLE, order.getOrderNo(), message);
        }
    }

    /** 返回需要在事务提交后自动接力执行的下一趟运输单 ID（无则返回 null）。 */
    private Long applyTaskState(Long orderId, String runState) {
        return transactionTemplate.execute(status -> {
            TransportOrderDO order = orderMapper.selectById(orderId);
            TransportOperationDO operation = findOperation(orderId);
            if (order == null || "COMPLETED".equals(order.getStatus()) || "FAILED".equals(order.getStatus())) {
                return null;
            }
            if ("1".equals(runState)) {
                order.setStatus("EXECUTING");
                if (order.getStartAt() == null) {
                    order.setStartAt(LocalDateTime.now());
                }
                orderMapper.updateById(order);
                touchRequest(order.getRequestId(), "EXECUTING", order.getId());
                if (operation != null && !isTerminal(operation.getStatus())) {
                    operation.setStatus(TransportOperationStatus.RUNNING.name());
                    operationMapper.updateById(operation);
                }
                return null;
            }
            if ("2".equals(runState)) {
                return complete(order, operation);
            }
            if ("255".equals(runState)) {
                markFailed(orderId, "AGV_ERROR", "AGV 回报执行失败");
            }
            return null;
        });
    }

    private Long complete(TransportOrderDO order, TransportOperationDO operation) {
        List<TransportItemDO> items = itemMapper.selectByOrderIds(List.of(order.getId()));
        if (items.isEmpty()) {
            markFailed(order.getId(), "NO_ITEM", "运输单没有明细");
            return null;
        }
        for (TransportItemDO item : items) {
            try {
                Long movementId = transportWmsApi.commitMaterialTransfer(
                        item.getMaterialInstanceId(), item.getTargetSlotId(),
                        order.getOrderNo(), "HO-" + order.getOrderNo() + "-" + item.getId());
                item.setLastMovementId(movementId);
            } catch (RuntimeException ex) {
                markFailed(order.getId(), "WMS_COMMIT_FAILED", ex.getMessage());
                return null;
            }
            item.setStatus("DELIVERED");
            item.setCurrentSlotId(item.getTargetSlotId());
            item.setCurrentSlotCode(item.getTargetSlotCode());
            item.setUnloadedAt(LocalDateTime.now());
            itemMapper.updateById(item);
        }
        order.setStatus("COMPLETED");
        order.setLoadedItemCount(items.size());
        order.setFinishAt(LocalDateTime.now());
        orderMapper.updateById(order);
        if (operation != null) {
            operation.setStatus(TransportOperationStatus.SUCCEEDED.name());
            operation.setFinishedAt(LocalDateTime.now());
            operationMapper.updateById(operation);
        }
        vehicleService.releaseForOrder(order.getId(), true, "COMPLETED");

        // 检查同需求下是否还有待跑的下一趟
        List<TransportOrderDO> siblingOrders = orderMapper.selectList(new LambdaQueryWrapper<TransportOrderDO>()
                .eq(TransportOrderDO::getRequestId, order.getRequestId())
                .orderByAsc(TransportOrderDO::getSequenceNo)
                .orderByAsc(TransportOrderDO::getId));
        TransportOrderDO nextCreated = siblingOrders.stream()
                .filter(o -> "CREATED".equals(o.getStatus()))
                .findFirst()
                .orElse(null);
        if (nextCreated != null) {
            touchRequest(order.getRequestId(), "EXECUTING", nextCreated.getId());
            return nextCreated.getId();
        }
        boolean allCompleted = siblingOrders.stream().allMatch(o -> "COMPLETED".equals(o.getStatus()));
        if (allCompleted) {
            touchRequest(order.getRequestId(), "COMPLETED", order.getId());
        }
        return null;
    }

    private void markDispatched(TransportOrderDO order, TransportItemDO firstItem, TransportVehicleDO vehicle, JSONObject body) {
        order.setStatus("DISPATCHED");
        order.setDispatchAt(LocalDateTime.now());
        order.setPrimaryExecutorId(vehicle.getId());
        order.setPrimaryExecutorCode(vehicle.getVehicleCode());
        orderMapper.updateById(order);
        touchRequest(order.getRequestId(), "EXECUTING", order.getId());
        TransportOperationDO operation = TransportOperationDO.builder()
                .operationNo(order.getOrderNo() + "-COMPOSITE")
                .orderId(order.getId())
                .itemId(firstItem.getId())
                .cycleNo(order.getSequenceNo() == null ? 1 : order.getSequenceNo())
                .operationSeq(10)
                .operationType(TransportOperationType.COMPOSITE_TRANSFER.name())
                .executorType("AGV")
                .executorId(vehicle.getId())
                .sourceSlotId(firstItem.getSourceSlotId())
                .targetSlotId(firstItem.getTargetSlotId())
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
        touchRequest(order.getRequestId(), "FAILED", order.getId());
        TransportOperationDO operation = findOperation(orderId);
        if (operation != null && !isTerminal(operation.getStatus())) {
            operation.setStatus(TransportOperationStatus.FAILED.name());
            operation.setErrorCode(code);
            operation.setErrorMessage(trim(message));
            operation.setFinishedAt(LocalDateTime.now());
            operationMapper.updateById(operation);
        }
        vehicleService.releaseForOrder(orderId, false, code + ":" + trim(message));
    }

    private void touchRequest(Long requestId, String status, Long activeOrderId) {
        if (requestId == null) {
            return;
        }
        TransportRequestDO request = requestMapper.selectById(requestId);
        if (request == null) {
            return;
        }
        request.setStatus(status);
        if (activeOrderId != null) {
            request.setActiveOrderId(activeOrderId);
        }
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

    /**
     * 组装 startTask 报文：
     * - 单件：1 条 command 包含 step1(取) + step2(移) + step3(放)；
     * - 多件：按「连取 N 件 → 移动 1 次 → 连放 N 件」拼装 agvCmdList，避免跑空车。
     */
    static JSONObject buildStartTask(TransportOrderDO order, TransportRouteConfigDO route, List<TransportItemDO> items) {
        String taskType = "TUBE".equals(route.getCargoKind()) ? "2" : "1";
        String plateType = route.getPlateType() == null ? route.getCargoKind() : route.getPlateType();
        List<JSONObject> cmdList = new ArrayList<>();

        if (items.size() == 1) {
            TransportItemDO item = items.get(0);
            JSONObject cmd = new JSONObject();
            cmd.set("taskType", taskType);
            cmd.set("plateType", plateType);
            cmd.set("step1", buildPickStep(route, item));
            cmd.set("step2", buildMoveStep(route));
            cmd.set("step3", buildPlaceStep(route, item));
            cmdList.add(cmd);
        } else {
            for (int i = 0; i < items.size(); i++) {
                JSONObject pickCmd = new JSONObject();
                pickCmd.set("taskType", taskType);
                pickCmd.set("plateType", plateType);
                pickCmd.set("step1", buildPickStep(route, items.get(i)));
                if (i == items.size() - 1) {
                    pickCmd.set("step2", buildMoveStep(route));
                }
                cmdList.add(pickCmd);
            }
            for (TransportItemDO item : items) {
                JSONObject placeCmd = new JSONObject();
                placeCmd.set("taskType", taskType);
                placeCmd.set("plateType", plateType);
                placeCmd.set("step3", buildPlaceStep(route, item));
                cmdList.add(placeCmd);
            }
        }

        JSONObject body = new JSONObject();
        body.set("taskId", order.getOrderNo());
        body.set("agvCmdList", cmdList);
        return body;
    }

    private static JSONObject buildPickStep(TransportRouteConfigDO route, TransportItemDO item) {
        JSONObject step1 = new JSONObject();
        step1.set("taskName", "PICK");
        step1.set("sourceArea", route.getSourceZoneCode());
        step1.set("sourcePos", item.getSourceSlotCode());
        step1.set("agvArea", item.getRobotAreaCode() == null ? "HC_1" : item.getRobotAreaCode());
        step1.set("agvPos", item.getRobotPosCode() == null ? "1" : item.getRobotPosCode());
        return step1;
    }

    private static JSONObject buildMoveStep(TransportRouteConfigDO route) {
        JSONObject step2 = new JSONObject();
        step2.set("taskName", "MOVE");
        step2.set("agvStationName", route.getTargetStationCode());
        return step2;
    }

    private static JSONObject buildPlaceStep(TransportRouteConfigDO route, TransportItemDO item) {
        JSONObject step3 = new JSONObject();
        step3.set("taskName", "PLACE");
        step3.set("agvArea", item.getRobotAreaCode() == null ? "HC_1" : item.getRobotAreaCode());
        step3.set("agvPos", item.getRobotPosCode() == null ? "1" : item.getRobotPosCode());
        step3.set("desArea", route.getTargetZoneCode());
        step3.set("desPos", item.getTargetSlotCode());
        return step3;
    }

    private static String trim(String message) {
        if (message == null) {
            return "";
        }
        return message.length() > 500 ? message.substring(0, 500) : message;
    }

    private record DispatchEnvelope(String endpointUrl, JSONObject body) {
    }
}
