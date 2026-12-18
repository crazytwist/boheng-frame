package cn.boheng.frame.module.transport.service;

import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.framework.tenant.core.util.TenantUtils;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehiclePageReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehicleRespVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehicleSaveReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehicleSlotRespVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehicleSlotSaveReqVO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportItemDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportOrderDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportRouteConfigDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportVehicleDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportVehicleSlotDO;
import cn.boheng.frame.module.transport.dal.mysql.TransportItemMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportVehicleMapper;
import cn.boheng.frame.module.transport.dal.mysql.TransportVehicleSlotMapper;
import cn.boheng.frame.module.transport.client.agv.StandardAgvClient;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static cn.boheng.frame.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_NO_AVAILABLE_VEHICLE;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_VEHICLE_BUSY;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_VEHICLE_CODE_DUPLICATE;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_VEHICLE_NOT_EXISTS;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_VEHICLE_SLOT_DUPLICATE;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_VEHICLE_SLOT_NOT_EXISTS;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_VEHICLE_SLOT_OCCUPIED;

/** Transport 运载车辆与车载库位服务实现。 */
@Service
public class TransportVehicleServiceImpl implements TransportVehicleService {

    public static final String STATE_IDLE = "IDLE";
    public static final String STATE_RUNNING = "RUNNING";
    public static final String STATE_CHARGING = "CHARGING";
    public static final String STATE_ERROR = "ERROR";
    public static final String STATE_OFFLINE = "OFFLINE";

    public static final String SLOT_FREE = "FREE";
    public static final String SLOT_RESERVED = "RESERVED";
    public static final String SLOT_OCCUPIED = "OCCUPIED";
    public static final String SLOT_FAULT = "FAULT";

    @Resource
    private TransportVehicleMapper vehicleMapper;
    @Resource
    private TransportVehicleSlotMapper vehicleSlotMapper;
    @Resource
    private TransportItemMapper itemMapper;
    @Resource
    private StandardAgvClient standardAgvClient;

    @Override
    public PageResult<TransportVehicleRespVO> getVehiclePage(TransportVehiclePageReqVO reqVO) {
        PageResult<TransportVehicleDO> page = vehicleMapper.selectPage(reqVO);
        if (page.getList().isEmpty()) {
            return new PageResult<>(Collections.emptyList(), page.getTotal());
        }
        List<Long> vehicleIds = page.getList().stream().map(TransportVehicleDO::getId).toList();
        Map<Long, List<TransportVehicleSlotDO>> slotsByVehicle = vehicleSlotMapper.selectByVehicleIds(vehicleIds)
                .stream().collect(Collectors.groupingBy(TransportVehicleSlotDO::getVehicleId));
        List<TransportVehicleRespVO> respList = page.getList().stream()
                .map(v -> toVehicleResp(v, slotsByVehicle.getOrDefault(v.getId(), Collections.emptyList())))
                .toList();
        return new PageResult<>(respList, page.getTotal());
    }

    @Override
    public TransportVehicleRespVO getVehicle(Long id) {
        TransportVehicleDO vehicle = requireVehicle(id);
        return toVehicleResp(vehicle, vehicleSlotMapper.selectByVehicleId(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createVehicle(TransportVehicleSaveReqVO reqVO) {
        String code = reqVO.getVehicleCode().trim();
        if (vehicleMapper.selectByCode(code) != null) {
            throw exception(TRANSPORT_VEHICLE_CODE_DUPLICATE, code);
        }
        TransportVehicleDO vehicle = TransportVehicleDO.builder()
                .vehicleCode(code)
                .vehicleName(reqVO.getVehicleName().trim())
                .vehicleType(defaultIfBlank(reqVO.getVehicleType(), "COMPOUND_AGV"))
                .protocolType(defaultIfBlank(reqVO.getProtocolType(), "STANDARD_AGV_V1"))
                .endpointUrl(reqVO.getEndpointUrl().trim())
                .supportedCargoKinds(defaultIfBlank(reqVO.getSupportedCargoKinds(), "PLATE,TUBE"))
                .minDispatchBatteryPct(reqVO.getMinDispatchBatteryPct() == null ? 20 : reqVO.getMinDispatchBatteryPct())
                .chargeTriggerBatteryPct(reqVO.getChargeTriggerBatteryPct() == null ? 15 : reqVO.getChargeTriggerBatteryPct())
                .heartbeatTimeoutSec(reqVO.getHeartbeatTimeoutSec() == null ? 15 : reqVO.getHeartbeatTimeoutSec())
                .runState(STATE_IDLE)
                .batteryPct(100)
                .enabled(reqVO.getEnabled() == null ? 1 : reqVO.getEnabled())
                .remark(reqVO.getRemark())
                .version(0)
                .build();
        vehicleMapper.insert(vehicle);
        return vehicle.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateVehicle(TransportVehicleSaveReqVO reqVO) {
        TransportVehicleDO existing = requireVehicle(reqVO.getId());
        String code = reqVO.getVehicleCode().trim();
        TransportVehicleDO byCode = vehicleMapper.selectByCode(code);
        if (byCode != null && !byCode.getId().equals(existing.getId())) {
            throw exception(TRANSPORT_VEHICLE_CODE_DUPLICATE, code);
        }
        existing.setVehicleCode(code);
        existing.setVehicleName(reqVO.getVehicleName().trim());
        existing.setVehicleType(defaultIfBlank(reqVO.getVehicleType(), existing.getVehicleType()));
        existing.setProtocolType(defaultIfBlank(reqVO.getProtocolType(), existing.getProtocolType()));
        existing.setEndpointUrl(reqVO.getEndpointUrl().trim());
        existing.setSupportedCargoKinds(defaultIfBlank(reqVO.getSupportedCargoKinds(), existing.getSupportedCargoKinds()));
        if (reqVO.getMinDispatchBatteryPct() != null) {
            existing.setMinDispatchBatteryPct(reqVO.getMinDispatchBatteryPct());
        }
        if (reqVO.getChargeTriggerBatteryPct() != null) {
            existing.setChargeTriggerBatteryPct(reqVO.getChargeTriggerBatteryPct());
        }
        if (reqVO.getHeartbeatTimeoutSec() != null) {
            existing.setHeartbeatTimeoutSec(reqVO.getHeartbeatTimeoutSec());
        }
        if (reqVO.getEnabled() != null) {
            existing.setEnabled(reqVO.getEnabled());
        }
        existing.setRemark(reqVO.getRemark());
        vehicleMapper.updateById(existing);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteVehicle(Long id) {
        TransportVehicleDO existing = requireVehicle(id);
        if (existing.getCurrentOrderId() != null) {
            throw exception(TRANSPORT_VEHICLE_BUSY, existing.getVehicleCode());
        }
        List<TransportVehicleSlotDO> slots = vehicleSlotMapper.selectByVehicleId(id);
        for (TransportVehicleSlotDO slot : slots) {
            if (SLOT_RESERVED.equals(slot.getAllocStatus()) || SLOT_OCCUPIED.equals(slot.getAllocStatus())) {
                throw exception(TRANSPORT_VEHICLE_SLOT_OCCUPIED, slot.getAreaCode(), slot.getPosCode());
            }
        }
        for (TransportVehicleSlotDO slot : slots) {
            vehicleSlotMapper.deleteById(slot.getId());
        }
        vehicleMapper.deleteById(id);
    }

    @Override
    public TransportVehicleRespVO syncSnapshot(Long vehicleId) {
        TransportVehicleDO vehicle = requireVehicle(vehicleId);
        JSONObject stateJson = standardAgvClient.getAgvState(vehicle.getEndpointUrl());
        if (stateJson != null) {
            Integer stateCode = stateJson.getInt("state");
            Integer battery = extractBattery(stateJson);
            onVehicleState(vehicle.getVehicleCode(), stateCode, battery);
        }
        JSONObject stationJson = standardAgvClient.getAgvStation(vehicle.getEndpointUrl());
        if (stationJson != null && StrUtil.isNotBlank(stationJson.getStr("station"))) {
            onVehicleStation(vehicle.getVehicleCode(), stationJson.getStr("station"));
        }
        JSONObject slotJson = standardAgvClient.getSlotState(vehicle.getEndpointUrl());
        if (slotJson != null && StrUtil.isNotBlank(slotJson.getStr("slotState"))) {
            onVehicleSlotState(vehicle.getVehicleCode(), slotJson.getStr("slotState"));
        }
        return getVehicle(vehicleId);
    }

    @Override
    public List<TransportVehicleSlotRespVO> getSlotList(Long vehicleId) {
        requireVehicle(vehicleId);
        return vehicleSlotMapper.selectByVehicleId(vehicleId).stream()
                .map(TransportVehicleServiceImpl::toSlotResp)
                .toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createSlot(TransportVehicleSlotSaveReqVO reqVO) {
        TransportVehicleDO vehicle = requireVehicle(reqVO.getVehicleId());
        String area = reqVO.getAreaCode().trim();
        String pos = reqVO.getPosCode().trim();
        if (vehicleSlotMapper.selectByVehicleAndPos(vehicle.getId(), area, pos) != null) {
            throw exception(TRANSPORT_VEHICLE_SLOT_DUPLICATE, area, pos);
        }
        TransportVehicleSlotDO slot = TransportVehicleSlotDO.builder()
                .vehicleId(vehicle.getId())
                .vehicleCode(vehicle.getVehicleCode())
                .areaCode(area)
                .posCode(pos)
                .cargoKind(defaultIfBlank(reqVO.getCargoKind(), "ANY"))
                .plateType(StrUtil.trimToNull(reqVO.getPlateType()))
                .sortNo(reqVO.getSortNo() == null ? 10 : reqVO.getSortNo())
                .allocStatus(SLOT_FREE)
                .sensorOccupied(0)
                .enabled(reqVO.getEnabled() == null ? 1 : reqVO.getEnabled())
                .remark(reqVO.getRemark())
                .version(0)
                .build();
        vehicleSlotMapper.insert(slot);
        return slot.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSlot(TransportVehicleSlotSaveReqVO reqVO) {
        TransportVehicleSlotDO existing = requireSlot(reqVO.getId());
        String area = reqVO.getAreaCode().trim();
        String pos = reqVO.getPosCode().trim();
        TransportVehicleSlotDO dup = vehicleSlotMapper.selectByVehicleAndPos(existing.getVehicleId(), area, pos);
        if (dup != null && !dup.getId().equals(existing.getId())) {
            throw exception(TRANSPORT_VEHICLE_SLOT_DUPLICATE, area, pos);
        }
        existing.setAreaCode(area);
        existing.setPosCode(pos);
        existing.setCargoKind(defaultIfBlank(reqVO.getCargoKind(), existing.getCargoKind()));
        existing.setPlateType(StrUtil.trimToNull(reqVO.getPlateType()));
        if (reqVO.getSortNo() != null) {
            existing.setSortNo(reqVO.getSortNo());
        }
        if (reqVO.getEnabled() != null) {
            existing.setEnabled(reqVO.getEnabled());
        }
        existing.setRemark(reqVO.getRemark());
        vehicleSlotMapper.updateById(existing);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteSlot(Long id) {
        TransportVehicleSlotDO existing = requireSlot(id);
        if (SLOT_RESERVED.equals(existing.getAllocStatus()) || SLOT_OCCUPIED.equals(existing.getAllocStatus())) {
            throw exception(TRANSPORT_VEHICLE_SLOT_OCCUPIED, existing.getAreaCode(), existing.getPosCode());
        }
        vehicleSlotMapper.deleteById(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void resetSlot(Long id) {
        TransportVehicleSlotDO existing = requireSlot(id);
        vehicleSlotMapper.update(null, new UpdateWrapper<TransportVehicleSlotDO>()
                .eq("id", existing.getId())
                .set("alloc_status", SLOT_FREE)
                .set("sensor_occupied", 0)
                .set("occupied_order_id", null)
                .set("occupied_item_id", null)
                .set("material_instance_id", null)
                .set("last_sync_at", LocalDateTime.now()));
    }

    @Override
    public void onVehicleState(String vehicleCode, Integer stateCode, Integer batteryPct) {
        TransportVehicleDO located = locateVehicleByCode(vehicleCode);
        if (located == null) {
            return;
        }
        TenantUtils.execute(located.getTenantId(), () -> {
            TransportVehicleDO vehicle = vehicleMapper.selectById(located.getId());
            if (vehicle == null) {
                return;
            }
            if (stateCode != null) {
                vehicle.setRunState(mapVendorState(stateCode));
            }
            if (batteryPct != null && batteryPct >= 0 && batteryPct <= 100) {
                vehicle.setBatteryPct(batteryPct);
            }
            vehicle.setLastHeartbeatAt(LocalDateTime.now());
            vehicleMapper.updateById(vehicle);
        });
    }

    @Override
    public void onVehicleStation(String vehicleCode, String station) {
        TransportVehicleDO located = locateVehicleByCode(vehicleCode);
        if (located == null || StrUtil.isBlank(station)) {
            return;
        }
        TenantUtils.execute(located.getTenantId(), () -> {
            TransportVehicleDO vehicle = vehicleMapper.selectById(located.getId());
            if (vehicle == null) {
                return;
            }
            vehicle.setCurrentStation(station.trim());
            vehicle.setLastHeartbeatAt(LocalDateTime.now());
            vehicleMapper.updateById(vehicle);
        });
    }

    @Override
    public void onVehicleSlotState(String vehicleCode, String slotStateText) {
        TransportVehicleDO located = locateVehicleByCode(vehicleCode);
        if (located == null || StrUtil.isBlank(slotStateText)) {
            return;
        }
        Map<String, Integer> parsed = parseSlotState(slotStateText);
        if (parsed.isEmpty()) {
            return;
        }
        TenantUtils.execute(located.getTenantId(), () -> {
            TransportVehicleDO vehicle = vehicleMapper.selectById(located.getId());
            if (vehicle == null) {
                return;
            }
            LocalDateTime now = LocalDateTime.now();
            List<TransportVehicleSlotDO> slots = vehicleSlotMapper.selectByVehicleId(vehicle.getId());
            for (TransportVehicleSlotDO slot : slots) {
                String fullKey = slot.getAreaCode() + ":" + slot.getPosCode();
                Integer sensor = parsed.containsKey(fullKey) ? parsed.get(fullKey) : parsed.get(slot.getPosCode());
                if (sensor != null) {
                    slot.setSensorOccupied(sensor);
                    slot.setLastSyncAt(now);
                    vehicleSlotMapper.updateById(slot);
                }
            }
            vehicle.setLastHeartbeatAt(now);
            vehicleMapper.updateById(vehicle);
        });
    }

    @Override
    public VehicleAllocation allocateForOrder(TransportOrderDO order, TransportRouteConfigDO route, List<TransportItemDO> items) {
        int need = items.size();
        Integer routeCap = route.getAgvLoadCapacity();
        if (routeCap != null && routeCap > 0 && need > routeCap) {
            throw exception(TRANSPORT_NO_AVAILABLE_VEHICLE,
                    "待搬件数(" + need + ")超过路线单趟上限(" + routeCap + ")");
        }
        List<TransportVehicleDO> candidates = vehicleMapper.selectEnabledList();
        if (candidates.isEmpty()) {
            throw exception(TRANSPORT_NO_AVAILABLE_VEHICLE, "当前没有已启用的 AGV 车辆");
        }
        List<String> rejectReasons = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        String routeCargo = defaultIfBlank(route.getCargoKind(), "PLATE");

        for (TransportVehicleDO vehicle : candidates) {
            String reason = checkVehicleEligibility(vehicle, routeCargo, now);
            if (reason != null) {
                rejectReasons.add(vehicle.getVehicleCode() + ":" + reason);
                continue;
            }
            List<TransportVehicleSlotDO> freeSlots = findEligibleSlots(vehicle.getId(), routeCargo, route.getPlateType());
            if (freeSlots.size() < need) {
                rejectReasons.add(vehicle.getVehicleCode() + ":可用车载位不足(" + freeSlots.size() + "/" + need + ")");
                continue;
            }
            // 乐观锁占用车辆
            vehicle.setCurrentOrderId(order.getId());
            vehicle.setRunState(STATE_RUNNING);
            if (vehicleMapper.updateById(vehicle) == 0) {
                rejectReasons.add(vehicle.getVehicleCode() + ":并发抢占失败");
                continue;
            }
            List<TransportVehicleSlotDO> allocated = new ArrayList<>(need);
            for (int i = 0; i < need; i++) {
                TransportVehicleSlotDO slot = freeSlots.get(i);
                TransportItemDO item = items.get(i);
                slot.setAllocStatus(SLOT_RESERVED);
                slot.setOccupiedOrderId(order.getId());
                slot.setOccupiedItemId(item.getId());
                slot.setMaterialInstanceId(item.getMaterialInstanceId());
                if (vehicleSlotMapper.updateById(slot) == 0) {
                    throw exception(TRANSPORT_NO_AVAILABLE_VEHICLE,
                            "车载位 " + slot.getAreaCode() + ":" + slot.getPosCode() + " 并发占用冲突");
                }
                item.setRobotAreaCode(slot.getAreaCode());
                item.setRobotPosCode(slot.getPosCode());
                itemMapper.updateById(item);
                allocated.add(slot);
            }
            return new VehicleAllocation(vehicle, allocated);
        }
        throw exception(TRANSPORT_NO_AVAILABLE_VEHICLE, String.join("；", rejectReasons));
    }

    @Override
    public void releaseForOrder(Long orderId, boolean succeeded, String reason) {
        List<TransportVehicleSlotDO> occupiedSlots = vehicleSlotMapper.selectByOccupiedOrderId(orderId);
        for (TransportVehicleSlotDO slot : occupiedSlots) {
            boolean sensorHasCargo = Integer.valueOf(1).equals(slot.getSensorOccupied());
            if (!succeeded && sensorHasCargo) {
                // 失败且物理传感器仍报有货：锁定为 FAULT 并保留物料引用，人工核验复位前禁止再派
                String faultRemark = buildFaultRemark(orderId, reason);
                slot.setAllocStatus(SLOT_FAULT);
                slot.setOccupiedOrderId(null);
                slot.setOccupiedItemId(null);
                slot.setRemark(faultRemark);
                vehicleSlotMapper.update(null, new UpdateWrapper<TransportVehicleSlotDO>()
                        .eq("id", slot.getId())
                        .set("alloc_status", SLOT_FAULT)
                        .set("occupied_order_id", null)
                        .set("occupied_item_id", null)
                        .set("remark", faultRemark));
            } else {
                slot.setAllocStatus(SLOT_FREE);
                slot.setOccupiedOrderId(null);
                slot.setOccupiedItemId(null);
                slot.setMaterialInstanceId(null);
                vehicleSlotMapper.update(null, new UpdateWrapper<TransportVehicleSlotDO>()
                        .eq("id", slot.getId())
                        .set("alloc_status", SLOT_FREE)
                        .set("occupied_order_id", null)
                        .set("occupied_item_id", null)
                        .set("material_instance_id", null));
            }
        }
        TransportVehicleDO vehicle = vehicleMapper.selectOne(new LambdaQueryWrapper<TransportVehicleDO>()
                .eq(TransportVehicleDO::getCurrentOrderId, orderId));
        if (vehicle != null) {
            String nextState = STATE_RUNNING.equals(vehicle.getRunState()) ? STATE_IDLE : vehicle.getRunState();
            vehicle.setCurrentOrderId(null);
            vehicle.setRunState(nextState);
            vehicleMapper.update(null, new UpdateWrapper<TransportVehicleDO>()
                    .eq("id", vehicle.getId())
                    .set("current_order_id", null)
                    .set("run_state", nextState));
        }
    }

    @Override
    public int resolveMaxTripCapacity(String cargoKind, String plateType) {
        String targetCargo = defaultIfBlank(cargoKind, "PLATE");
        List<TransportVehicleDO> vehicles = vehicleMapper.selectEnabledList();
        int maxSlots = 0;
        for (TransportVehicleDO vehicle : vehicles) {
            if (!supportsCargo(vehicle.getSupportedCargoKinds(), targetCargo)) {
                continue;
            }
            int count = 0;
            for (TransportVehicleSlotDO slot : vehicleSlotMapper.selectByVehicleId(vehicle.getId())) {
                if (!Integer.valueOf(1).equals(slot.getEnabled())) {
                    continue;
                }
                if (!"ANY".equalsIgnoreCase(slot.getCargoKind()) && !targetCargo.equalsIgnoreCase(slot.getCargoKind())) {
                    continue;
                }
                if (StrUtil.isNotBlank(slot.getPlateType()) && StrUtil.isNotBlank(plateType)
                        && !slot.getPlateType().equalsIgnoreCase(plateType)) {
                    continue;
                }
                count++;
            }
            if (count > maxSlots) {
                maxSlots = count;
            }
        }
        return Math.max(1, maxSlots);
    }

    private String checkVehicleEligibility(TransportVehicleDO vehicle, String cargoKind, LocalDateTime now) {
        if (vehicle.getCurrentOrderId() != null) {
            return "执行中(order=" + vehicle.getCurrentOrderId() + ")";
        }
        if (!STATE_IDLE.equals(vehicle.getRunState())) {
            return "状态=" + vehicle.getRunState();
        }
        int minBattery = vehicle.getMinDispatchBatteryPct() == null ? 20 : vehicle.getMinDispatchBatteryPct();
        int battery = vehicle.getBatteryPct() == null ? 0 : vehicle.getBatteryPct();
        if (battery < minBattery) {
            return "电量不足(" + battery + "%<" + minBattery + "%)";
        }
        Integer timeoutSec = vehicle.getHeartbeatTimeoutSec();
        if (timeoutSec != null && timeoutSec > 0) {
            if (vehicle.getLastHeartbeatAt() == null) {
                return "无心跳记录";
            }
            long elapsed = Duration.between(vehicle.getLastHeartbeatAt(), now).getSeconds();
            if (elapsed > timeoutSec) {
                return "心跳超时(" + elapsed + "s>" + timeoutSec + "s)";
            }
        }
        if (!supportsCargo(vehicle.getSupportedCargoKinds(), cargoKind)) {
            return "不支持载荷" + cargoKind;
        }
        return null;
    }

    private List<TransportVehicleSlotDO> findEligibleSlots(Long vehicleId, String cargoKind, String plateType) {
        List<TransportVehicleSlotDO> slots = vehicleSlotMapper.selectByVehicleId(vehicleId);
        List<TransportVehicleSlotDO> eligible = new ArrayList<>();
        for (TransportVehicleSlotDO slot : slots) {
            if (!Integer.valueOf(1).equals(slot.getEnabled())) {
                continue;
            }
            if (!SLOT_FREE.equals(slot.getAllocStatus())) {
                continue;
            }
            if (Integer.valueOf(1).equals(slot.getSensorOccupied())) {
                continue;
            }
            if (!"ANY".equalsIgnoreCase(slot.getCargoKind()) && !cargoKind.equalsIgnoreCase(slot.getCargoKind())) {
                continue;
            }
            if (StrUtil.isNotBlank(slot.getPlateType()) && StrUtil.isNotBlank(plateType)
                    && !slot.getPlateType().equalsIgnoreCase(plateType)) {
                continue;
            }
            eligible.add(slot);
        }
        return eligible;
    }

    private TransportVehicleDO locateVehicleByCode(String vehicleCode) {
        if (StrUtil.isBlank(vehicleCode)) {
            return null;
        }
        return TenantUtils.executeIgnore(() -> vehicleMapper.selectByCode(vehicleCode.trim()));
    }

    private TransportVehicleDO requireVehicle(Long id) {
        TransportVehicleDO vehicle = id == null ? null : vehicleMapper.selectById(id);
        if (vehicle == null) {
            throw exception(TRANSPORT_VEHICLE_NOT_EXISTS);
        }
        return vehicle;
    }

    private TransportVehicleSlotDO requireSlot(Long id) {
        TransportVehicleSlotDO slot = id == null ? null : vehicleSlotMapper.selectById(id);
        if (slot == null) {
            throw exception(TRANSPORT_VEHICLE_SLOT_NOT_EXISTS);
        }
        return slot;
    }

    /** 解析 "1:有;2:无;3:有" 或 "HC_1:1:有;HC_1:2:无" 为 posKey -> 0/1。 */
    static Map<String, Integer> parseSlotState(String text) {
        Map<String, Integer> result = new HashMap<>();
        if (StrUtil.isBlank(text)) {
            return result;
        }
        for (String entry : text.split("[;；,]")) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int idx = trimmed.lastIndexOf(':');
            if (idx < 0) {
                idx = trimmed.lastIndexOf('：');
            }
            if (idx <= 0 || idx >= trimmed.length() - 1) {
                continue;
            }
            String key = trimmed.substring(0, idx).trim();
            String val = trimmed.substring(idx + 1).trim();
            Integer occupied = parseOccupiedFlag(val);
            if (occupied != null) {
                result.put(key, occupied);
            }
        }
        return result;
    }

    private static Integer parseOccupiedFlag(String val) {
        if ("有".equals(val) || "1".equals(val) || "true".equalsIgnoreCase(val) || "occupied".equalsIgnoreCase(val)) {
            return 1;
        }
        if ("无".equals(val) || "0".equals(val) || "false".equalsIgnoreCase(val) || "free".equalsIgnoreCase(val)) {
            return 0;
        }
        return null;
    }

    private static String mapVendorState(int stateCode) {
        return switch (stateCode) {
            case 1 -> STATE_IDLE;
            case 2 -> STATE_RUNNING;
            case 3 -> STATE_CHARGING;
            case 4 -> STATE_ERROR;
            default -> STATE_OFFLINE;
        };
    }

    private static Integer extractBattery(JSONObject json) {
        for (String key : List.of("battery", "batteryPct", "power", "soc", "electric")) {
            if (json.containsKey(key) && json.get(key) != null) {
                return json.getInt(key);
            }
        }
        return null;
    }

    private static boolean supportsCargo(String supported, String target) {
        if (StrUtil.isBlank(supported)) {
            return true;
        }
        Set<String> set = Arrays.stream(supported.split(","))
                .map(s -> s.trim().toUpperCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
        return set.contains("ANY") || set.contains(target.toUpperCase(Locale.ROOT));
    }

    private static String buildFaultRemark(Long orderId, String reason) {
        String text = "运单" + orderId + "失败且传感器有货:" + (reason == null ? "" : reason);
        return text.length() > 240 ? text.substring(0, 240) : text;
    }

    private static String defaultIfBlank(String value, String fallback) {
        return StrUtil.isBlank(value) ? fallback : value.trim();
    }

    private static TransportVehicleRespVO toVehicleResp(TransportVehicleDO v, List<TransportVehicleSlotDO> slots) {
        TransportVehicleRespVO vo = new TransportVehicleRespVO();
        vo.setId(v.getId());
        vo.setVehicleCode(v.getVehicleCode());
        vo.setVehicleName(v.getVehicleName());
        vo.setVehicleType(v.getVehicleType());
        vo.setProtocolType(v.getProtocolType());
        vo.setEndpointUrl(v.getEndpointUrl());
        vo.setSupportedCargoKinds(v.getSupportedCargoKinds());
        vo.setMinDispatchBatteryPct(v.getMinDispatchBatteryPct());
        vo.setChargeTriggerBatteryPct(v.getChargeTriggerBatteryPct());
        vo.setHeartbeatTimeoutSec(v.getHeartbeatTimeoutSec());
        vo.setRunState(v.getRunState());
        vo.setBatteryPct(v.getBatteryPct());
        vo.setCurrentStation(v.getCurrentStation());
        vo.setCurrentOrderId(v.getCurrentOrderId());
        vo.setLastHeartbeatAt(v.getLastHeartbeatAt());
        vo.setEnabled(v.getEnabled());
        vo.setRemark(v.getRemark());
        vo.setCreateTime(v.getCreateTime());

        int total = 0;
        int free = 0;
        int occupied = 0;
        int sensor = 0;
        int fault = 0;
        for (TransportVehicleSlotDO s : slots) {
            if (!Integer.valueOf(1).equals(s.getEnabled())) {
                continue;
            }
            total++;
            boolean hasSensor = Integer.valueOf(1).equals(s.getSensorOccupied());
            if (hasSensor) {
                sensor++;
            }
            if (SLOT_FAULT.equals(s.getAllocStatus())) {
                fault++;
            } else if (SLOT_RESERVED.equals(s.getAllocStatus()) || SLOT_OCCUPIED.equals(s.getAllocStatus())) {
                occupied++;
            } else if (SLOT_FREE.equals(s.getAllocStatus()) && !hasSensor) {
                free++;
            }
        }
        vo.setTotalSlotCount(total);
        vo.setFreeSlotCount(free);
        vo.setOccupiedSlotCount(occupied);
        vo.setSensorOccupiedCount(sensor);
        vo.setFaultSlotCount(fault);
        return vo;
    }

    private static TransportVehicleSlotRespVO toSlotResp(TransportVehicleSlotDO s) {
        TransportVehicleSlotRespVO vo = new TransportVehicleSlotRespVO();
        vo.setId(s.getId());
        vo.setVehicleId(s.getVehicleId());
        vo.setVehicleCode(s.getVehicleCode());
        vo.setAreaCode(s.getAreaCode());
        vo.setPosCode(s.getPosCode());
        vo.setCargoKind(s.getCargoKind());
        vo.setPlateType(s.getPlateType());
        vo.setSortNo(s.getSortNo());
        vo.setAllocStatus(s.getAllocStatus());
        vo.setSensorOccupied(s.getSensorOccupied());
        vo.setOccupiedOrderId(s.getOccupiedOrderId());
        vo.setOccupiedItemId(s.getOccupiedItemId());
        vo.setMaterialInstanceId(s.getMaterialInstanceId());
        vo.setLastSyncAt(s.getLastSyncAt());
        vo.setEnabled(s.getEnabled());
        vo.setRemark(s.getRemark());
        return vo;
    }
}
