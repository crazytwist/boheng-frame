package cn.boheng.frame.module.transport.service;

import cn.boheng.frame.framework.common.exception.ServiceException;
import cn.boheng.frame.module.transport.dal.dataobject.TransportItemDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportOrderDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportRouteConfigDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportVehicleDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportVehicleSlotDO;
import cn.boheng.frame.module.transport.dal.mysql.TransportItemMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportVehicleMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportVehicleSlotMapper;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 运载车辆选车、电量准入、车载库位防撞料与释位逻辑单测。 */
class TransportVehicleServiceTest {

    @Test
    void parseSlotState_shouldHandleChineseAndNumericFormats() {
        Map<String, Integer> parsed = TransportVehicleServiceImpl.parseSlotState("1:有;2:无;3:1;HC_1:4:0");
        assertEquals(1, parsed.get("1"));
        assertEquals(0, parsed.get("2"));
        assertEquals(1, parsed.get("3"));
        assertEquals(0, parsed.get("HC_1:4"));
    }

    @Test
    void allocateForOrder_shouldRejectLowBatteryVehicle() throws Exception {
        TransportVehicleDO lowBat = TransportVehicleDO.builder()
                .id(1L).vehicleCode("AGV-01").enabled(1).runState("IDLE")
                .batteryPct(15).minDispatchBatteryPct(20).supportedCargoKinds("PLATE").build();
        TransportVehicleServiceImpl service = buildService(List.of(lowBat), List.of(), null);

        TransportOrderDO order = TransportOrderDO.builder().id(100L).orderNo("TO-1").build();
        TransportRouteConfigDO route = TransportRouteConfigDO.builder().cargoKind("PLATE").agvLoadCapacity(1).build();
        TransportItemDO item = TransportItemDO.builder().id(200L).materialInstanceId(300L).build();

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.allocateForOrder(order, route, List.of(item)));
        assertTrue(ex.getMessage().contains("电量不足"));
    }

    @Test
    void allocateForOrder_shouldSkipSensorOccupiedSlotAndAssignSecondSlot() throws Exception {
        TransportVehicleDO agv = TransportVehicleDO.builder()
                .id(1L).vehicleCode("AGV-01").enabled(1).runState("IDLE")
                .batteryPct(90).minDispatchBatteryPct(20).supportedCargoKinds("PLATE,TUBE").build();
        TransportVehicleSlotDO slot1 = TransportVehicleSlotDO.builder()
                .id(11L).vehicleId(1L).areaCode("HC_1").posCode("1").cargoKind("ANY")
                .allocStatus("FREE").sensorOccupied(1).enabled(1).build();
        TransportVehicleSlotDO slot2 = TransportVehicleSlotDO.builder()
                .id(12L).vehicleId(1L).areaCode("HC_1").posCode("2").cargoKind("ANY")
                .allocStatus("FREE").sensorOccupied(0).enabled(1).build();
        TransportVehicleServiceImpl service = buildService(List.of(agv), List.of(slot1, slot2), null);

        TransportOrderDO order = TransportOrderDO.builder().id(100L).orderNo("TO-1").build();
        TransportRouteConfigDO route = TransportRouteConfigDO.builder().cargoKind("PLATE").agvLoadCapacity(2).build();
        TransportItemDO item = TransportItemDO.builder().id(200L).materialInstanceId(300L).build();

        TransportVehicleService.VehicleAllocation alloc = service.allocateForOrder(order, route, List.of(item));
        assertEquals("AGV-01", alloc.getVehicle().getVehicleCode());
        assertEquals("2", alloc.getSlots().get(0).getPosCode());
        assertEquals("HC_1", item.getRobotAreaCode());
        assertEquals("2", item.getRobotPosCode());
        assertEquals("RESERVED", slot2.getAllocStatus());
        assertEquals(100L, agv.getCurrentOrderId());
    }

    @Test
    void releaseForOrder_shouldMarkFaultWhenFailedAndSensorOccupied() throws Exception {
        TransportVehicleSlotDO slot = TransportVehicleSlotDO.builder()
                .id(12L).vehicleId(1L).areaCode("HC_1").posCode("2")
                .allocStatus("RESERVED").sensorOccupied(1)
                .occupiedOrderId(100L).occupiedItemId(200L).materialInstanceId(300L).build();
        TransportVehicleDO agv = TransportVehicleDO.builder()
                .id(1L).vehicleCode("AGV-01").runState("RUNNING").currentOrderId(100L).build();
        TransportVehicleServiceImpl service = buildService(List.of(agv), List.of(slot), agv);

        service.releaseForOrder(100L, false, "AGV_ERROR");

        assertEquals("FAULT", slot.getAllocStatus());
        assertNull(slot.getOccupiedOrderId());
        assertEquals(300L, slot.getMaterialInstanceId());
        assertNull(agv.getCurrentOrderId());
        assertEquals("IDLE", agv.getRunState());
    }

    @Test
    void buildStartTask_shouldPackTwoItemsAsPickPickMovePlacePlace() {
        TransportOrderDO order = TransportOrderDO.builder().orderNo("TO-BATCH-1").build();
        TransportRouteConfigDO route = TransportRouteConfigDO.builder()
                .cargoKind("PLATE").plateType("PLATE")
                .sourceZoneCode("ZONE-A").targetZoneCode("HPLC").targetStationCode("HPLC_R1C1").build();
        TransportItemDO i1 = TransportItemDO.builder()
                .sourceSlotCode("ZONE-A_R1C1").targetSlotCode("HPLC_R1C1")
                .robotAreaCode("HC_1").robotPosCode("1").build();
        TransportItemDO i2 = TransportItemDO.builder()
                .sourceSlotCode("ZONE-A_R1C2").targetSlotCode("HPLC_R1C2")
                .robotAreaCode("HC_1").robotPosCode("2").build();

        cn.hutool.json.JSONObject body = TransportOrderDispatchService.buildStartTask(order, route, List.of(i1, i2));
        cn.hutool.json.JSONArray cmds = body.getJSONArray("agvCmdList");
        assertEquals(4, cmds.size());
        assertEquals("1", cmds.getJSONObject(0).getJSONObject("step1").getStr("agvPos"));
        assertNull(cmds.getJSONObject(0).get("step2"));
        assertEquals("2", cmds.getJSONObject(1).getJSONObject("step1").getStr("agvPos"));
        assertEquals("HPLC_R1C1", cmds.getJSONObject(1).getJSONObject("step2").getStr("agvStationName"));
        assertEquals("1", cmds.getJSONObject(2).getJSONObject("step3").getStr("agvPos"));
        assertEquals("HPLC_R1C1", cmds.getJSONObject(2).getJSONObject("step3").getStr("desPos"));
        assertEquals("2", cmds.getJSONObject(3).getJSONObject("step3").getStr("agvPos"));
        assertEquals("HPLC_R1C2", cmds.getJSONObject(3).getJSONObject("step3").getStr("desPos"));
    }

    @Test
    void resolveMaxTripCapacity_shouldReturnVehicleEnabledSlotCount() throws Exception {
        TransportVehicleDO agv = TransportVehicleDO.builder()
                .id(1L).vehicleCode("AGV-SIM-01").enabled(1).supportedCargoKinds("PLATE,TUBE").build();
        TransportVehicleSlotDO s1 = TransportVehicleSlotDO.builder()
                .id(1L).vehicleId(1L).cargoKind("ANY").enabled(1).build();
        TransportVehicleSlotDO s2 = TransportVehicleSlotDO.builder()
                .id(2L).vehicleId(1L).cargoKind("PLATE").enabled(1).build();
        TransportVehicleSlotDO disabled = TransportVehicleSlotDO.builder()
                .id(3L).vehicleId(1L).cargoKind("PLATE").enabled(0).build();
        TransportVehicleServiceImpl service = buildService(List.of(agv), List.of(s1, s2, disabled), null);
        assertEquals(2, service.resolveMaxTripCapacity("PLATE", null));
    }

    private static TransportVehicleServiceImpl buildService(List<TransportVehicleDO> enabledVehicles,
                                                            List<TransportVehicleSlotDO> slots,
                                                            TransportVehicleDO singleVehicle) throws Exception {
        TransportVehicleMapper vehicleMapper = proxy(TransportVehicleMapper.class, (proxy, method, args) -> {
            return switch (method.getName()) {
                case "selectEnabledList", "selectList" -> enabledVehicles;
                case "selectOne" -> singleVehicle;
                case "updateById", "update" -> 1;
                default -> null;
            };
        });
        TransportVehicleSlotMapper slotMapper = proxy(TransportVehicleSlotMapper.class, (proxy, method, args) -> {
            return switch (method.getName()) {
                case "selectByVehicleId", "selectByOccupiedOrderId", "selectList" -> slots;
                case "updateById", "update" -> 1;
                default -> null;
            };
        });
        TransportItemMapper itemMapper = proxy(TransportItemMapper.class, (proxy, method, args) ->
                "updateById".equals(method.getName()) ? 1 : null);

        TransportVehicleServiceImpl service = new TransportVehicleServiceImpl();
        inject(service, "vehicleMapper", vehicleMapper);
        inject(service, "vehicleSlotMapper", slotMapper);
        inject(service, "itemMapper", itemMapper);
        return service;
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> iface, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, handler);
    }

    private static void inject(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }
}
