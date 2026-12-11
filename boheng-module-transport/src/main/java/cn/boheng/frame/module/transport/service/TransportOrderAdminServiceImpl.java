package cn.boheng.frame.module.transport.service;

import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.framework.common.util.object.BeanUtils;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderBatchCreateReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderBatchCreateRespVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderCreateReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderItemRespVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderPageReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderRespVO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportItemDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportOrderDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportRequestDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportRouteConfigDO;
import cn.boheng.frame.module.transport.dal.mysql.TransportItemMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportOrderMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportRequestMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportRouteConfigMapper;
import cn.boheng.frame.module.wms.api.TransportWmsApi;
import cn.boheng.frame.module.wms.api.dto.TransportSlotReservationDTO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.boheng.frame.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_MATERIAL_NOT_FOUND;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_MATERIAL_SLOT_MISSING;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_ORDER_NOT_EXISTS;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_ROUTE_NOT_FOUND;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_SLOT_NOT_FOUND;

/** 运输单查询与手工下单实现（支持单件与批量自动拆趟）。 */
@Service
@Validated
public class TransportOrderAdminServiceImpl implements TransportOrderAdminService {

    @Resource
    private TransportOrderMapper orderMapper;
    @Resource
    private TransportRequestMapper requestMapper;
    @Resource
    private TransportItemMapper itemMapper;
    @Resource
    private TransportRouteConfigMapper routeConfigMapper;
    @Resource
    private TransportVehicleService vehicleService;
    @Resource
    private TransportWmsApi transportWmsApi;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createOrder(TransportOrderCreateReqVO reqVO) {
        TransportOrderBatchCreateReqVO.Item item = new TransportOrderBatchCreateReqVO.Item();
        item.setMaterialCode(reqVO.getMaterialCode());
        item.setSourceSlotCode(reqVO.getSourceSlotCode());
        item.setTargetSlotCode(reqVO.getTargetSlotCode());
        item.setQuantity(reqVO.getQuantity());

        TransportOrderBatchCreateReqVO batch = new TransportOrderBatchCreateReqVO();
        batch.setRouteCode(reqVO.getRouteCode());
        batch.setItems(List.of(item));
        batch.setRemark(reqVO.getRemark());
        return createBatchOrders(batch).getOrderIds().get(0);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TransportOrderBatchCreateRespVO createBatchOrders(TransportOrderBatchCreateReqVO reqVO) {
        TransportRouteConfigDO route = requireEnabled(reqVO.getRouteCode());
        List<ResolvedItem> resolved = new ArrayList<>(reqVO.getItems().size());
        for (TransportOrderBatchCreateReqVO.Item raw : reqVO.getItems()) {
            Long materialId = requireMaterial(raw.getMaterialCode());
            TransportSlotReservationDTO source = resolveSource(raw.getSourceSlotCode(), materialId);
            TransportSlotReservationDTO target = requireSlot(raw.getTargetSlotCode());
            BigDecimal qty = raw.getQuantity() == null ? BigDecimal.ONE : raw.getQuantity();
            resolved.add(new ResolvedItem(materialId, source, target, qty));
        }

        // 单趟承载上限 = min(路线允许上限, 已启用车辆最大车载库位数)
        int vehicleCap = vehicleService.resolveMaxTripCapacity(route.getCargoKind(), route.getPlateType());
        int routeCap = route.getAgvLoadCapacity() == null || route.getAgvLoadCapacity() <= 0
                ? vehicleCap : route.getAgvLoadCapacity();
        int tripCapacity = Math.max(1, Math.min(routeCap, vehicleCap));

        String token = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        boolean isBatch = resolved.size() > 1;
        TransportRequestDO request = TransportRequestDO.builder()
                .requestNo("TR-" + token)
                .requestType("MATERIAL_TRANSFER")
                .transportMode(isBatch ? "SAME_DESTINATION" : "SINGLE")
                .sourceType("MANUAL")
                .sourceRef("MANUAL-" + token)
                .priority(route.getPriority() == null ? 100 : route.getPriority())
                .status("ACCEPTED")
                .idempotencyKey("MANUAL:" + token)
                .remark(reqVO.getRemark())
                .build();
        requestMapper.insert(request);

        int totalTrips = (resolved.size() + tripCapacity - 1) / tripCapacity;
        List<Long> orderIds = new ArrayList<>(totalTrips);
        List<String> orderNos = new ArrayList<>(totalTrips);

        for (int tripIdx = 0; tripIdx < totalTrips; tripIdx++) {
            int from = tripIdx * tripCapacity;
            int to = Math.min(from + tripCapacity, resolved.size());
            List<ResolvedItem> chunk = resolved.subList(from, to);
            int seqNo = tripIdx + 1;
            String orderNo = totalTrips == 1 ? ("TO-" + token) : ("TO-" + token + "-" + seqNo);

            TransportOrderDO order = TransportOrderDO.builder()
                    .orderNo(orderNo)
                    .requestId(request.getId())
                    .sequenceNo(seqNo)
                    .planVersion(1)
                    .routeCode(route.getRouteCode())
                    .plateType(route.getPlateType())
                    .targetItemCount(chunk.size())
                    .loadedItemCount(0)
                    .currentCycleNo(0)
                    .primaryExecutorType(route.getRouteType())
                    .allocationMode("LOCAL")
                    .status("CREATED")
                    .version(0)
                    .build();
            orderMapper.insert(order);
            orderIds.add(order.getId());
            orderNos.add(order.getOrderNo());

            for (int i = 0; i < chunk.size(); i++) {
                ResolvedItem ri = chunk.get(i);
                TransportItemDO itemDO = TransportItemDO.builder()
                        .itemNo(order.getOrderNo() + "-" + (i + 1))
                        .orderId(order.getId())
                        .requestId(request.getId())
                        .loadCycleNo(seqNo)
                        .materialInstanceId(ri.materialId())
                        .quantity(ri.quantity())
                        .sourceSlotId(ri.source().getSlotId())
                        .sourceSlotCode(ri.source().getSlotCode())
                        .targetSlotId(ri.target().getSlotId())
                        .targetSlotCode(ri.target().getSlotCode())
                        .currentSlotId(ri.source().getSlotId())
                        .currentSlotCode(ri.source().getSlotCode())
                        .cargoKind(route.getCargoKind())
                        .sequenceNo(i + 1)
                        .status("WAITING")
                        .version(0)
                        .build();
                itemMapper.insert(itemDO);
            }
        }

        request.setActiveOrderId(orderIds.get(0));
        requestMapper.updateById(request);
        return TransportOrderBatchCreateRespVO.builder()
                .requestId(request.getId())
                .requestNo(request.getRequestNo())
                .tripCapacity(tripCapacity)
                .totalTrips(totalTrips)
                .orderIds(orderIds)
                .orderNos(orderNos)
                .build();
    }

    @Override
    public PageResult<TransportOrderRespVO> getOrderPage(TransportOrderPageReqVO reqVO) {
        PageResult<TransportOrderDO> page = orderMapper.selectPage(reqVO);
        List<TransportOrderRespVO> list = assemble(page.getList(), false);
        return new PageResult<>(list, page.getTotal());
    }

    @Override
    public TransportOrderRespVO getOrder(Long id) {
        TransportOrderDO order = orderMapper.selectById(id);
        if (order == null) {
            throw exception(TRANSPORT_ORDER_NOT_EXISTS);
        }
        return assemble(List.of(order), true).get(0);
    }

    private List<TransportOrderRespVO> assemble(List<TransportOrderDO> orders, boolean withItems) {
        if (orders.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> orderIds = orders.stream().map(TransportOrderDO::getId).toList();
        List<Long> requestIds = orders.stream().map(TransportOrderDO::getRequestId).distinct().toList();
        Map<Long, List<TransportItemDO>> items = itemMapper.selectByOrderIds(orderIds).stream()
                .collect(Collectors.groupingBy(TransportItemDO::getOrderId));
        Map<Long, TransportRequestDO> requests = requestMapper.selectBatchIds(requestIds).stream()
                .collect(Collectors.toMap(TransportRequestDO::getId, Function.identity()));
        Map<Long, Long> tripCountByRequest = orderMapper.selectList(new LambdaQueryWrapper<TransportOrderDO>()
                        .in(TransportOrderDO::getRequestId, requestIds)).stream()
                .collect(Collectors.groupingBy(TransportOrderDO::getRequestId, Collectors.counting()));
        Map<String, TransportRouteConfigDO> routes = mapByCodes(
                orders.stream().map(TransportOrderDO::getRouteCode).distinct().toList());
        return orders.stream().map(order -> {
            TransportOrderRespVO vo = BeanUtils.toBean(order, TransportOrderRespVO.class);
            TransportRequestDO request = requests.get(order.getRequestId());
            if (request != null) {
                vo.setRequestNo(request.getRequestNo());
                vo.setRemark(request.getRemark());
            }
            vo.setTotalTrips(tripCountByRequest.getOrDefault(order.getRequestId(), 1L).intValue());
            TransportRouteConfigDO route = routes.get(order.getRouteCode());
            if (route != null) {
                vo.setRouteName(route.getRouteName());
            }
            List<TransportItemDO> orderItems = items.getOrDefault(order.getId(), List.of());
            if (!orderItems.isEmpty()) {
                TransportItemDO first = orderItems.get(0);
                vo.setMaterialInstanceId(first.getMaterialInstanceId());
                vo.setSourceSlotCode(orderItems.stream().map(TransportItemDO::getSourceSlotCode)
                        .collect(Collectors.joining(", ")));
                vo.setTargetSlotCode(orderItems.stream().map(TransportItemDO::getTargetSlotCode)
                        .collect(Collectors.joining(", ")));
            }
            if (withItems) {
                vo.setItems(BeanUtils.toBean(orderItems, TransportOrderItemRespVO.class));
            }
            return vo;
        }).toList();
    }

    private TransportRouteConfigDO requireEnabled(String routeCode) {
        TransportRouteConfigDO route = routeConfigMapper.selectEnabledByCode(routeCode);
        if (route == null) {
            throw exception(TRANSPORT_ROUTE_NOT_FOUND, routeCode);
        }
        return route;
    }

    private Map<String, TransportRouteConfigDO> mapByCodes(List<String> codes) {
        List<String> present = codes.stream().filter(code -> code != null && !code.isBlank()).distinct().toList();
        if (present.isEmpty()) {
            return Map.of();
        }
        return routeConfigMapper.selectList(new LambdaQueryWrapper<TransportRouteConfigDO>()
                        .in(TransportRouteConfigDO::getRouteCode, present)).stream()
                .collect(Collectors.toMap(TransportRouteConfigDO::getRouteCode, Function.identity(), (a, b) -> a));
    }

    private Long requireMaterial(String materialCode) {
        Long materialInstanceId = transportWmsApi.resolveMaterialInstanceId(materialCode);
        if (materialInstanceId == null) {
            throw exception(TRANSPORT_MATERIAL_NOT_FOUND, materialCode);
        }
        return materialInstanceId;
    }

    private TransportSlotReservationDTO resolveSource(String sourceSlotCode, Long materialInstanceId) {
        if (sourceSlotCode != null && !sourceSlotCode.isBlank()) {
            return requireSlot(sourceSlotCode);
        }
        TransportSlotReservationDTO slot = transportWmsApi.getMaterialRootSlot(materialInstanceId);
        if (slot == null) {
            throw exception(TRANSPORT_MATERIAL_SLOT_MISSING, materialInstanceId);
        }
        return slot;
    }

    private TransportSlotReservationDTO requireSlot(String slotRef) {
        TransportSlotReservationDTO slot = transportWmsApi.resolveSlot(slotRef);
        if (slot == null) {
            throw exception(TRANSPORT_SLOT_NOT_FOUND, slotRef);
        }
        return slot;
    }

    private record ResolvedItem(Long materialId, TransportSlotReservationDTO source,
                                TransportSlotReservationDTO target, BigDecimal quantity) {
    }
}
