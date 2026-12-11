package cn.boheng.frame.module.transport.service;

import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.framework.common.util.object.BeanUtils;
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

/** 运输单查询与手工下单实现。基础版只记账，不向车辆下发。 */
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
    private TransportWmsApi transportWmsApi;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createOrder(TransportOrderCreateReqVO reqVO) {
        TransportRouteConfigDO route = requireEnabled(reqVO.getRouteCode());
        Long materialInstanceId = requireMaterial(reqVO.getMaterialCode());
        TransportSlotReservationDTO source = resolveSource(reqVO.getSourceSlotCode(), materialInstanceId);
        TransportSlotReservationDTO target = requireSlot(reqVO.getTargetSlotCode());
        String token = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();

        TransportRequestDO request = TransportRequestDO.builder()
                .requestNo("TR-" + token)
                .requestType("MATERIAL_TRANSFER")
                .transportMode("SINGLE")
                .sourceType("MANUAL")
                .sourceRef("MANUAL-" + token)
                .priority(route.getPriority() == null ? 100 : route.getPriority())
                .status("ACCEPTED")
                .idempotencyKey("MANUAL:" + token)
                .remark(reqVO.getRemark())
                .build();
        requestMapper.insert(request);

        TransportOrderDO order = TransportOrderDO.builder()
                .orderNo("TO-" + token)
                .requestId(request.getId())
                .sequenceNo(1)
                .planVersion(1)
                .routeCode(route.getRouteCode())
                .plateType(route.getPlateType())
                .targetItemCount(1)
                .loadedItemCount(0)
                .currentCycleNo(0)
                .primaryExecutorType(route.getRouteType())
                .allocationMode("LOCAL")
                .status("CREATED")
                .version(0)
                .build();
        orderMapper.insert(order);

        TransportItemDO item = TransportItemDO.builder()
                .itemNo(order.getOrderNo() + "-1")
                .orderId(order.getId())
                .requestId(request.getId())
                .loadCycleNo(1)
                .materialInstanceId(materialInstanceId)
                .quantity(reqVO.getQuantity() == null ? BigDecimal.ONE : reqVO.getQuantity())
                .sourceSlotId(source.getSlotId())
                .sourceSlotCode(source.getSlotCode())
                .targetSlotId(target.getSlotId())
                .targetSlotCode(target.getSlotCode())
                .currentSlotId(source.getSlotId())
                .currentSlotCode(source.getSlotCode())
                .cargoKind(route.getCargoKind())
                .sequenceNo(1)
                .status("WAITING")
                .version(0)
                .build();
        itemMapper.insert(item);

        request.setActiveOrderId(order.getId());
        requestMapper.updateById(request);
        return order.getId();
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
        if (orders == null || orders.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> orderIds = orders.stream().map(TransportOrderDO::getId).toList();
        Map<Long, List<TransportItemDO>> items = itemMapper.selectByOrderIds(orderIds).stream()
                .collect(Collectors.groupingBy(TransportItemDO::getOrderId));
        Map<Long, TransportRequestDO> requests = requestMapper.selectBatchIds(
                        orders.stream().map(TransportOrderDO::getRequestId).distinct().toList()).stream()
                .collect(Collectors.toMap(TransportRequestDO::getId, Function.identity()));
        Map<String, TransportRouteConfigDO> routes = mapByCodes(
                orders.stream().map(TransportOrderDO::getRouteCode).distinct().toList());
        return orders.stream().map(order -> {
            TransportOrderRespVO vo = BeanUtils.toBean(order, TransportOrderRespVO.class);
            TransportRequestDO request = requests.get(order.getRequestId());
            if (request != null) {
                vo.setRequestNo(request.getRequestNo());
                vo.setRemark(request.getRemark());
            }
            TransportRouteConfigDO route = routes.get(order.getRouteCode());
            if (route != null) {
                vo.setRouteName(route.getRouteName());
            }
            List<TransportItemDO> orderItems = items.getOrDefault(order.getId(), List.of());
            if (!orderItems.isEmpty()) {
                TransportItemDO first = orderItems.get(0);
                vo.setMaterialInstanceId(first.getMaterialInstanceId());
                vo.setSourceSlotCode(first.getSourceSlotCode());
                vo.setTargetSlotCode(first.getTargetSlotCode());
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
}
