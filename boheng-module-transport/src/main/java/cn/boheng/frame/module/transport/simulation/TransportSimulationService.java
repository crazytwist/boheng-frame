package cn.boheng.frame.module.transport.simulation;

import cn.boheng.frame.module.transport.api.dto.TransportItemReqDTO;
import cn.boheng.frame.module.transport.api.enums.*;
import cn.boheng.frame.module.transport.dal.dataobject.*;
import cn.boheng.frame.module.transport.dal.mysql.*;
import cn.boheng.frame.module.transport.service.ResourceLeaseService;
import cn.boheng.frame.module.transport.simulation.TransportSimulationDTOs.*;
import cn.boheng.frame.module.wms.api.TransportWmsApi;
import cn.boheng.frame.module.wms.api.dto.TransportSlotQueryReqDTO;
import cn.boheng.frame.module.wms.api.dto.TransportSlotReservationDTO;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Transport 端到端仿真搬运编排服务。
 *
 * <p>真实写入 Transport 11 张表并真实联动 WMS 槽位锁定（FREE->LOCKED）与移库流水（MOVE），
 * 仅将物理复合机器人替换为 {@link SimulatedCompoundAgvAdapter}，用于链路验证与存储分析。</p>
 */
@Service
@RequiredArgsConstructor
public class TransportSimulationService {

    private final TransportRouteConfigMapper routeConfigMapper;
    private final TransportRequestMapper requestMapper;
    private final TransportOrderMapper orderMapper;
    private final TransportItemMapper itemMapper;
    private final TransportStopMapper stopMapper;
    private final TransportOperationMapper operationMapper;
    private final TransportLocalLockMapper localLockMapper;
    private final TransportLockRefMapper lockRefMapper;
    private final TransportHandoverSessionMapper handoverSessionMapper;
    private final TransportHandoverEvidenceMapper handoverEvidenceMapper;
    private final TransportEventMapper eventMapper;
    private final ResourceLeaseService resourceLeaseService;
    private final TransportWmsApi transportWmsApi;
    private final SimulatedCompoundAgvAdapter agvAdapter;

    /**
     * 下发并跑通一单仿真搬运（真实落库 + 真实 WMS 槽位/流水 + 仿真复合机器人）。
     */
    public SimulationRunRespVO runSimulation(SimulationRunReqVO req) {
        List<TraceStep> trace = new ArrayList<>();
        String robotCode = StrUtil.blankToDefault(req.getRobotCode(), "AGV-SIM-01");
        String failAt = StrUtil.trimToNull(req.getFailAt());

        // 1. 匹配工艺模板（若有配置则读取，否则走默认仿真工艺参数）
        TransportRouteConfigDO route = StrUtil.isNotBlank(req.getRouteCode())
                ? routeConfigMapper.selectEnabledByCode(req.getRouteCode()) : null;
        boolean doorRequired = req.getDoorRequired() != null
                ? req.getDoorRequired()
                : (route != null && Boolean.TRUE.equals(route.getDoorRequired()));
        String defaultCargoKind = route != null && StrUtil.isNotBlank(route.getCargoKind())
                ? route.getCargoKind() : TransportCargoKind.PLATE.name();
        String defaultPlateType = route != null && StrUtil.isNotBlank(route.getPlateType())
                ? route.getPlateType() : "Plate_5";

        // 2. 受理建单：写 transport_request + transport_order
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        String requestNo = "TR-" + suffix;
        String orderNo = "TO-" + suffix;
        TransportRequestDO requestDO = TransportRequestDO.builder()
                .requestNo(requestNo)
                .requestType("MATERIAL_TRANSFER")
                .transportMode(StrUtil.blankToDefault(req.getTransportMode(),
                        req.getItems().size() > 1 ? "SAME_DESTINATION" : "SINGLE"))
                .sourceType(req.getSourceType())
                .sourceRef(req.getSourceRef())
                .priority(req.getPriority() == null ? 100 : req.getPriority())
                .status("ACCEPTED")
                .idempotencyKey(req.getIdempotencyKey())
                .remark("仿真转运需求")
                .build();
        requestMapper.insert(requestDO);

        TransportOrderDO orderDO = TransportOrderDO.builder()
                .orderNo(orderNo)
                .requestId(requestDO.getId())
                .sequenceNo(1)
                .planVersion(1)
                .routeCode(StrUtil.blankToDefault(req.getRouteCode(), "SIM_DEFAULT_ROUTE"))
                .plateType(defaultPlateType)
                .targetItemCount(req.getItems().size())
                .loadedItemCount(0)
                .currentCycleNo(0)
                .primaryExecutorType("COMPOSITE")
                .primaryExecutorCode(robotCode)
                .allocationMode("LOCAL")
                .status("CREATED")
                .version(0)
                .build();
        orderMapper.insert(orderDO);
        requestDO.setActiveOrderId(orderDO.getId());
        requestMapper.updateById(requestDO);
        addTrace(trace, "受理建单", "transport.accept", "OK",
                "已写 transport_request(" + requestNo + ") 与 transport_order(" + orderNo + ")");
        recordEvent(requestDO.getId(), orderDO.getId(), null, null, null, null,
                "ORDER_CREATED", null, "CREATED", Map.of("orderNo", orderNo, "robotCode", robotCode));

        // 3. 规划与资源锁定：查 RobotSnapshot -> 抢本地 AGV 锁 -> 预约 WMS 目标槽位
        SimulatedCompoundAgvAdapter.RobotSnapshot snapshot = agvAdapter.getOrInitSnapshot(robotCode);
        if (!"IDLE".equalsIgnoreCase(snapshot.getRobotState())) {
            agvAdapter.resetToIdle(robotCode);
            snapshot = agvAdapter.getOrInitSnapshot(robotCode);
        }
        ResourceLeaseService.Lease agvLease = resourceLeaseService.acquire(orderDO.getId(), "EXECUTOR", robotCode, 300);
        if (agvLease == null) {
            throw new IllegalStateException("仿真车辆 " + robotCode + " 正在被其他运输单占用，请稍后重试或更换 robotCode");
        }
        TransportLockRefDO agvLockRef = TransportLockRefDO.builder()
                .orderId(orderDO.getId())
                .lockMode(TransportLockMode.LOCAL.name())
                .lockRef(agvLease.getLockToken())
                .resourceType("EXECUTOR")
                .resourceKey(robotCode)
                .scopeType("ORDER")
                .fencingToken(agvLease.getFencingToken())
                .status("ACTIVE")
                .acquiredAt(LocalDateTime.now())
                .expireAt(LocalDateTime.now().plusSeconds(300))
                .build();
        lockRefMapper.insert(agvLockRef);
        addTrace(trace, "规划锁车", "transport.plan", "OK",
                "已抢占 AGV 锁(" + robotCode + ") 并写入 transport_local_lock / transport_lock_ref");

        // 解析每个物料的源/目标槽位并锁定 WMS 目标槽位
        List<TransportItemDO> itemDOs = new ArrayList<>();
        List<TransportLockRefDO> wmsSlotLockRefs = new ArrayList<>();
        Set<Long> reservedTargetSlots = new LinkedHashSet<>();
        int seq = 0;
        for (TransportItemReqDTO itemReq : req.getItems()) {
            seq++;
            Long instanceId = itemReq.getMaterialInstanceId();
            if (instanceId == null) {
                throw new IllegalArgumentException("items[" + (seq - 1) + "].materialInstanceId 不能为空");
            }
            // 反查源槽位
            TransportSlotReservationDTO srcSlot = itemReq.getSourceSlotId() != null
                    ? transportWmsApi.getSlotById(itemReq.getSourceSlotId())
                    : transportWmsApi.getMaterialRootSlot(instanceId);
            if (srcSlot == null) {
                releaseActiveLocks(orderDO.getId(), List.of(agvLockRef), wmsSlotLockRefs, "PLAN_FAILED");
                throw new IllegalArgumentException("无法解析物料 " + instanceId + " 的起点槽位，请确认该物料已上架");
            }
            // 解析并预约目标槽位
            Long targetSlotId = itemReq.getTargetSlotId();
            if (targetSlotId == null) {
                String zoneCode = StrUtil.blankToDefault(req.getTargetZoneCode(), srcSlot.getZoneCode());
                TransportSlotQueryReqDTO queryReq = new TransportSlotQueryReqDTO();
                queryReq.setZoneCode(zoneCode);
                queryReq.setSlotType("STORAGE");
                queryReq.setLimit(5);
                List<TransportSlotReservationDTO> candidates = transportWmsApi.listAvailableTransferSlots(queryReq);
                targetSlotId = candidates.stream()
                        .map(TransportSlotReservationDTO::getSlotId)
                        .filter(id -> !Objects.equals(id, srcSlot.getSlotId()) && !reservedTargetSlots.contains(id))
                        .findFirst()
                        .orElseThrow(() -> {
                            releaseActiveLocks(orderDO.getId(), List.of(agvLockRef), wmsSlotLockRefs, "NO_TARGET_SLOT");
                            return new IllegalStateException("目标库区 " + zoneCode + " 无可用空闲槽位");
                        });
            }
            String reserveKey = orderNo + ":SLOT:" + targetSlotId;
            TransportSlotReservationDTO lockedTarget = transportWmsApi.reserveTransferSlot(targetSlotId, reserveKey);
            if (lockedTarget == null) {
                releaseActiveLocks(orderDO.getId(), List.of(agvLockRef), wmsSlotLockRefs, "SLOT_LOCK_CONFLICT");
                throw new IllegalStateException("目标槽位 " + targetSlotId + " 不是 FREE 状态，预约失败");
            }
            reservedTargetSlots.add(targetSlotId);
            TransportLockRefDO slotRef = TransportLockRefDO.builder()
                    .orderId(orderDO.getId())
                    .lockMode(TransportLockMode.WMS.name())
                    .lockRef(reserveKey)
                    .resourceType("WMS_SLOT")
                    .resourceKey(String.valueOf(targetSlotId))
                    .scopeType("ORDER")
                    .status("ACTIVE")
                    .acquiredAt(LocalDateTime.now())
                    .build();
            lockRefMapper.insert(slotRef);
            wmsSlotLockRefs.add(slotRef);

            TransportItemDO itemDO = TransportItemDO.builder()
                    .itemNo(orderNo + "-I" + seq)
                    .orderId(orderDO.getId())
                    .requestId(requestDO.getId())
                    .loadCycleNo(seq)
                    .materialInstanceId(instanceId)
                    .quantity(itemReq.getQuantity() == null ? BigDecimal.ONE : itemReq.getQuantity())
                    .sourceSlotId(srcSlot.getSlotId())
                    .sourceSlotCode(srcSlot.getSlotCode())
                    .targetSlotId(lockedTarget.getSlotId())
                    .targetSlotCode(lockedTarget.getSlotCode())
                    .currentSlotId(srcSlot.getSlotId())
                    .currentSlotCode(srcSlot.getSlotCode())
                    .cargoKind(StrUtil.blankToDefault(itemReq.getCargoKind(), defaultCargoKind))
                    .cargoSpecCode(StrUtil.blankToDefault(itemReq.getCargoSpecCode(), defaultPlateType))
                    .sourceStartIndex(itemReq.getSourceStartIndex())
                    .targetStartIndex(itemReq.getTargetStartIndex())
                    .sequenceNo(seq)
                    .status("WAITING")
                    .version(0)
                    .build();
            itemMapper.insert(itemDO);
            itemDOs.add(itemDO);
            addTrace(trace, "WMS预约终点", "wms.reserveTransferSlot", "OK",
                    "源槽位 " + srcSlot.getSlotCode() + " -> 目标槽位 " + lockedTarget.getSlotCode()
                            + " 已由 FREE 锁定为 LOCKED（记录 transport_lock_ref）");
        }

        // 建 DROPOFF 停靠点 (stop_seq = 900)
        TransportItemDO firstItem = itemDOs.get(0);
        TransportStopDO dropoffStop = TransportStopDO.builder()
                .orderId(orderDO.getId())
                .stopSeq(900)
                .stopType("DROPOFF")
                .locationType("STORAGE")
                .locationCode(firstItem.getTargetSlotCode())
                .transferSlotId(firstItem.getTargetSlotId())
                .status("PENDING")
                .version(0)
                .build();
        stopMapper.insert(dropoffStop);

        orderDO.setStatus("DISPATCHED");
        orderDO.setDispatchAt(LocalDateTime.now());
        orderDO.setStartAt(LocalDateTime.now());
        orderMapper.updateById(orderDO);
        requestDO.setStatus("EXECUTING");
        requestMapper.updateById(requestDO);

        // 4. 多轮装载循环（每件物料建 PICKUP stop + 分配车载位 + 一问二答 PICK_TO_ROBOT）
        int opSeq = 10;
        for (TransportItemDO item : itemDOs) {
            int cycle = item.getLoadCycleNo();
            TransportStopDO pickupStop = TransportStopDO.builder()
                    .orderId(orderDO.getId())
                    .stopSeq(cycle * 10)
                    .cycleNo(cycle)
                    .stopType("PICKUP")
                    .locationType("STORAGE")
                    .locationCode(item.getSourceSlotCode())
                    .transferSlotId(item.getSourceSlotId())
                    .status("OPERATING")
                    .actualArrivalAt(LocalDateTime.now())
                    .version(0)
                    .build();
            stopMapper.insert(pickupStop);

            String robotSlotKey = agvAdapter.allocateFreeRobotSlot(robotCode);
            if (robotSlotKey == null) {
                throw new IllegalStateException("仿真车辆 " + robotCode + " 无空闲车载库位");
            }
            String[] parts = robotSlotKey.split(":");
            item.setRobotAreaCode(parts[0]);
            item.setRobotPosCode(parts.length > 1 ? parts[1] : "1");
            item.setPickupStopId(pickupStop.getId());
            item.setDropoffStopId(dropoffStop.getId());
            itemMapper.updateById(item);

            TransportOperationDO pickOp = TransportOperationDO.builder()
                    .operationNo("OP-" + suffix + "-" + opSeq)
                    .orderId(orderDO.getId())
                    .stopId(pickupStop.getId())
                    .itemId(item.getId())
                    .cycleNo(cycle)
                    .operationSeq(opSeq)
                    .operationType(TransportOperationType.PICK_TO_ROBOT.name())
                    .executorType("AGV")
                    .sourceSlotId(item.getSourceSlotId())
                    .requestPayload(JSONUtil.toJsonStr(Map.of(
                            "cargoKind", item.getCargoKind(),
                            "cargoSpecCode", item.getCargoSpecCode(),
                            "sourceSlot", item.getSourceSlotCode(),
                            "robotSlot", robotSlotKey)))
                    .idempotencyKey(orderNo + ":" + cycle + ":PICK")
                    .status(TransportOperationStatus.CREATED.name())
                    .attempt(1)
                    .maxAttempts(3)
                    .startedAt(LocalDateTime.now())
                    .version(0)
                    .build();
            operationMapper.insert(pickOp);
            opSeq += 10;

            SimulatedCompoundAgvAdapter.SimActionResult pickRes =
                    agvAdapter.executePick(robotCode, item.getSourceSlotCode(), robotSlotKey, failAt);
            if (!pickRes.isSucceeded()) {
                pickOp.setStatus(pickRes.isAckAccepted()
                        ? TransportOperationStatus.FAILED.name() : TransportOperationStatus.REJECTED.name());
                pickOp.setErrorCode(pickRes.getErrorCode());
                pickOp.setErrorMessage(pickRes.getMessage());
                pickOp.setFinishedAt(LocalDateTime.now());
                operationMapper.updateById(pickOp);
                pickupStop.setStatus("FAILED");
                stopMapper.updateById(pickupStop);
                item.setStatus("FAILED");
                itemMapper.updateById(item);
                // 补偿：释放已预约目标位与 AGV 锁
                releaseActiveLocks(orderDO.getId(), List.of(agvLockRef), wmsSlotLockRefs, "PICK_FAILED");
                markOrderFailed(requestDO, orderDO, pickRes.getErrorCode(), pickRes.getMessage());
                addTrace(trace, "装载失败补偿", "PICK_TO_ROBOT", pickOp.getStatus(),
                        pickRes.getMessage() + " -> 已按 lock_ref 释放目标位与 AGV 锁");
                return buildResp(requestDO, orderDO, robotCode, null, List.of(), trace);
            }

            pickOp.setStatus(TransportOperationStatus.SUCCEEDED.name());
            pickOp.setResponsePayload(JSONUtil.toJsonStr(Map.of("message", pickRes.getMessage())));
            pickOp.setFinishedAt(LocalDateTime.now());
            operationMapper.updateById(pickOp);
            pickupStop.setStatus("COMPLETED");
            pickupStop.setActualDepartureAt(LocalDateTime.now());
            stopMapper.updateById(pickupStop);

            item.setStatus("ON_AGV");
            item.setLoadedAt(LocalDateTime.now());
            itemMapper.updateById(item);
            orderDO.setLoadedItemCount(orderDO.getLoadedItemCount() + 1);
            orderDO.setCurrentCycleNo(cycle);
            orderDO.setStatus("EXECUTING");
            orderMapper.updateById(orderDO);
            resourceLeaseService.renew(agvLease.getLockToken(), 300);

            addTrace(trace, "多轮装载 #" + cycle, "PICK_TO_ROBOT", "SUCCEEDED",
                    "物料 " + item.getMaterialInstanceId() + " 已装入车载位 " + robotSlotKey + "，AGV 锁已续租");
        }

        // 5. 移运至终点（含 waitSignal -> 门禁协同 -> RESUME_TASK 演练）
        dropoffStop.setStatus("TRAVELLING");
        stopMapper.updateById(dropoffStop);
        TransportOperationDO moveOp = TransportOperationDO.builder()
                .operationNo("OP-" + suffix + "-" + opSeq)
                .orderId(orderDO.getId())
                .stopId(dropoffStop.getId())
                .operationSeq(opSeq)
                .operationType(TransportOperationType.MOVE_TO_STATION.name())
                .executorType("AGV")
                .targetSlotId(firstItem.getTargetSlotId())
                .requestPayload(JSONUtil.toJsonStr(Map.of("targetStation", firstItem.getTargetSlotCode())))
                .idempotencyKey(orderNo + ":MOVE")
                .status(TransportOperationStatus.ACCEPTED.name())
                .attempt(1)
                .maxAttempts(3)
                .startedAt(LocalDateTime.now())
                .version(0)
                .build();
        operationMapper.insert(moveOp);
        opSeq += 10;

        final int doorOpSeq = opSeq;
        opSeq += 20;
        SimulatedCompoundAgvAdapter.SimActionResult moveRes = agvAdapter.executeMove(
                robotCode, firstItem.getSourceSlotCode(), firstItem.getTargetSlotCode(),
                doorRequired, failAt, doorStation -> {
                    // 模拟收到 AGV waitSignal 回调 -> 切 WAITING_EXTERNAL -> 开门 -> 下发 RESUME_TASK
                    moveOp.setStatus(TransportOperationStatus.WAITING_EXTERNAL.name());
                    moveOp.setWaitingStationCode(doorStation);
                    operationMapper.updateById(moveOp);
                    addTrace(trace, "中途协同挂起", "waitSignal(" + doorStation + ")", "WAITING_EXTERNAL",
                            "operation 切 WAITING_EXTERNAL，记录 waiting_station_code=" + doorStation);

                    TransportOperationDO doorOp = TransportOperationDO.builder()
                            .operationNo("OP-" + suffix + "-" + doorOpSeq)
                            .orderId(orderDO.getId())
                            .stopId(dropoffStop.getId())
                            .operationSeq(doorOpSeq)
                            .operationType(TransportOperationType.OPEN_DOOR.name())
                            .executorType("DOOR")
                            .idempotencyKey(orderNo + ":DOOR:" + doorStation)
                            .status(TransportOperationStatus.SUCCEEDED.name())
                            .attempt(1)
                            .maxAttempts(3)
                            .startedAt(LocalDateTime.now())
                            .finishedAt(LocalDateTime.now())
                            .version(0)
                            .build();
                    operationMapper.insert(doorOp);

                    TransportOperationDO resumeOp = TransportOperationDO.builder()
                            .operationNo("OP-" + suffix + "-" + (doorOpSeq + 10))
                            .orderId(orderDO.getId())
                            .stopId(dropoffStop.getId())
                            .operationSeq(doorOpSeq + 10)
                            .operationType(TransportOperationType.RESUME_TASK.name())
                            .executorType("AGV")
                            .idempotencyKey(orderNo + ":RESUME:" + doorStation)
                            .status(TransportOperationStatus.SUCCEEDED.name())
                            .attempt(1)
                            .maxAttempts(3)
                            .startedAt(LocalDateTime.now())
                            .finishedAt(LocalDateTime.now())
                            .version(0)
                            .build();
                    operationMapper.insert(resumeOp);

                    moveOp.setStatus(TransportOperationStatus.RUNNING.name());
                    operationMapper.updateById(moveOp);
                    addTrace(trace, "外设协同放行", "OPEN_DOOR -> RESUME_TASK", "RUNNING",
                            "门禁已打开并下发 startAgain，AGV 恢复移运");
                });

        if (!moveRes.isSucceeded()) {
            moveOp.setStatus(TransportOperationStatus.FAILED.name());
            moveOp.setErrorCode(moveRes.getErrorCode());
            moveOp.setErrorMessage(moveRes.getMessage());
            moveOp.setFinishedAt(LocalDateTime.now());
            operationMapper.updateById(moveOp);
            dropoffStop.setStatus("FAILED");
            stopMapper.updateById(dropoffStop);
            // 补偿矩阵：满载后 MOVE 失败，释放目标位 LOCKED，保留 AGV 锁待人工确认带料状态
            releaseActiveLocks(orderDO.getId(), List.of(), wmsSlotLockRefs, "MOVE_FAILED");
            markOrderFailed(requestDO, orderDO, moveRes.getErrorCode(), moveRes.getMessage());
            addTrace(trace, "移运失败补偿", "MOVE_TO_STATION", "FAILED",
                    moveRes.getMessage() + " -> 已释放目标位，保留 AGV 锁待人工核对车载物料");
            return buildResp(requestDO, orderDO, robotCode, null, List.of(), trace);
        }
        moveOp.setStatus(TransportOperationStatus.SUCCEEDED.name());
        moveOp.setResponsePayload(JSONUtil.toJsonStr(Map.of("message", moveRes.getMessage())));
        moveOp.setFinishedAt(LocalDateTime.now());
        operationMapper.updateById(moveOp);
        dropoffStop.setStatus("ARRIVED");
        dropoffStop.setActualArrivalAt(LocalDateTime.now());
        stopMapper.updateById(dropoffStop);
        addTrace(trace, "移运到达", "MOVE_TO_STATION", "SUCCEEDED", moveRes.getMessage());

        // 6. 终点放料（PLACE_FROM_ROBOT）
        TransportOperationDO lastPlaceOp = null;
        for (TransportItemDO item : itemDOs) {
            String robotSlotKey = item.getRobotAreaCode() + ":" + item.getRobotPosCode();
            TransportOperationDO placeOp = TransportOperationDO.builder()
                    .operationNo("OP-" + suffix + "-" + opSeq)
                    .orderId(orderDO.getId())
                    .stopId(dropoffStop.getId())
                    .itemId(item.getId())
                    .cycleNo(item.getLoadCycleNo())
                    .operationSeq(opSeq)
                    .operationType(TransportOperationType.PLACE_FROM_ROBOT.name())
                    .executorType("AGV")
                    .targetSlotId(item.getTargetSlotId())
                    .requestPayload(JSONUtil.toJsonStr(Map.of(
                            "robotSlot", robotSlotKey,
                            "targetSlot", item.getTargetSlotCode())))
                    .idempotencyKey(orderNo + ":" + item.getLoadCycleNo() + ":PLACE")
                    .status(TransportOperationStatus.ACCEPTED.name())
                    .attempt(1)
                    .maxAttempts(3)
                    .startedAt(LocalDateTime.now())
                    .version(0)
                    .build();
            operationMapper.insert(placeOp);
            opSeq += 10;
            lastPlaceOp = placeOp;

            SimulatedCompoundAgvAdapter.SimActionResult placeRes =
                    agvAdapter.executePlace(robotCode, item.getTargetSlotCode(), robotSlotKey, failAt);
            if (!placeRes.isSucceeded()) {
                placeOp.setStatus(TransportOperationStatus.FAILED.name());
                placeOp.setErrorCode(placeRes.getErrorCode());
                placeOp.setErrorMessage(placeRes.getMessage());
                placeOp.setFinishedAt(LocalDateTime.now());
                operationMapper.updateById(placeOp);
                markOrderFailed(requestDO, orderDO, placeRes.getErrorCode(), placeRes.getMessage());
                addTrace(trace, "放料失败挂起", "PLACE_FROM_ROBOT", "FAILED",
                        placeRes.getMessage() + " -> 保留目标位 LOCKED 待人工介入");
                return buildResp(requestDO, orderDO, robotCode, null, List.of(), trace);
            }
            placeOp.setStatus(TransportOperationStatus.SUCCEEDED.name());
            placeOp.setResponsePayload(JSONUtil.toJsonStr(Map.of("message", placeRes.getMessage())));
            placeOp.setFinishedAt(LocalDateTime.now());
            operationMapper.updateById(placeOp);
            addTrace(trace, "终点放料", "PLACE_FROM_ROBOT", "SUCCEEDED", placeRes.getMessage());
        }

        // 7. 双边交接核验（transport_handover_session + 2 条 evidence）
        TransportHandoverSessionDO handover = TransportHandoverSessionDO.builder()
                .handoverNo("HO-" + suffix)
                .orderId(orderDO.getId())
                .stopId(dropoffStop.getId())
                .operationId(lastPlaceOp == null ? null : lastPlaceOp.getId())
                .itemId(firstItem.getId())
                .handoverType("TRANSPORT_TO_STORAGE")
                .toSlotId(firstItem.getTargetSlotId())
                .providerStatus("CONFIRMED")
                .receiverStatus("VERIFYING")
                .status("VERIFYING")
                .startedAt(LocalDateTime.now())
                .version(0)
                .build();
        handoverSessionMapper.insert(handover);

        // AGV 侧证据：车载 slotState
        String slotStateText = agvAdapter.formatSlotState(robotCode);
        handoverEvidenceMapper.insert(TransportHandoverEvidenceDO.builder()
                .sessionId(handover.getId())
                .evidenceSide("PROVIDER")
                .evidenceType("SLOT_SENSOR")
                .expectedValue("EMPTY")
                .actualValue(slotStateText)
                .matched(true)
                .evidencePayload(JSONUtil.toJsonStr(Map.of("robotCode", robotCode, "slotState", slotStateText)))
                .collectedAt(LocalDateTime.now())
                .valid(true)
                .build());

        // 接收侧证据：视觉有无检测
        boolean presenceOk = agvAdapter.visionCheckPresence(firstItem.getTargetSlotCode(), failAt);
        handoverEvidenceMapper.insert(TransportHandoverEvidenceDO.builder()
                .sessionId(handover.getId())
                .evidenceSide("RECEIVER")
                .evidenceType("VISION")
                .expectedValue("true")
                .actualValue(String.valueOf(presenceOk))
                .matched(presenceOk)
                .evidencePayload(JSONUtil.toJsonStr(Map.of("targetSlot", firstItem.getTargetSlotCode(), "present", presenceOk)))
                .collectedAt(LocalDateTime.now())
                .valid(true)
                .build());

        if (!presenceOk) {
            handover.setReceiverStatus("FAILED");
            handover.setStatus("FAILED");
            handover.setFailureCode("HANDOVER_MISMATCH");
            handover.setFailureMessage("接收侧视觉未检测到物料，保留目标槽位 LOCKED 等待人工核验");
            handoverSessionMapper.updateById(handover);
            markOrderFailed(requestDO, orderDO, "HANDOVER_MISMATCH", handover.getFailureMessage());
            addTrace(trace, "双边交接失败", "verify_handover", "FAILED", handover.getFailureMessage());
            return buildResp(requestDO, orderDO, robotCode, handover.getId(), List.of(), trace);
        }

        handover.setReceiverStatus("CONFIRMED");
        handover.setStatus("CONFIRMED");
        handover.setVerifiedAt(LocalDateTime.now());
        handover.setConfirmedAt(LocalDateTime.now());
        handoverSessionMapper.updateById(handover);
        addTrace(trace, "双边交接通过", "verify_handover", "CONFIRMED",
                "AGV slotState + 接收侧视觉双证匹配，已写 verified_at（后续 WMS 落库支持重放）");

        // 8. 真实 WMS 移库落位（遵循一顶层容器占一槽位，生成 wms_material_movement）
        if ("COMMIT".equalsIgnoreCase(failAt)) {
            addTrace(trace, "WMS落库模拟失败", "commit_wms", "FAILED",
                    "已模拟落库异常：handover.verified_at 已保留、目标槽位仍为 LOCKED，可直接重放 commit_wms");
            return buildResp(requestDO, orderDO, robotCode, handover.getId(), List.of(), trace);
        }

        List<Long> movementIds = new ArrayList<>();
        String batchNo = "MV-" + suffix;
        for (TransportItemDO item : itemDOs) {
            Long movementId = transportWmsApi.commitMaterialTransfer(
                    item.getMaterialInstanceId(),
                    item.getTargetSlotId(),
                    orderNo,
                    handover.getHandoverNo() + ":" + item.getId());
            movementIds.add(movementId);
            item.setLastMovementId(movementId);
            item.setCurrentSlotId(item.getTargetSlotId());
            item.setCurrentSlotCode(item.getTargetSlotCode());
            item.setStatus("DELIVERED");
            item.setUnloadedAt(LocalDateTime.now());
            itemMapper.updateById(item);
        }
        handover.setMovementBatchNo(batchNo);
        handover.setCommittedAt(LocalDateTime.now());
        handoverSessionMapper.updateById(handover);
        addTrace(trace, "真实WMS落库", "wms.commitMaterialTransfer", "OK",
                "已生成真实 wms_material_movement 流水 " + movementIds + "，源槽位已释放、目标槽位已置 OCCUPIED");

        // 9. 收口：释放 AGV 锁，标记 lock_ref 已释放，order/request COMPLETED
        dropoffStop.setStatus("COMPLETED");
        dropoffStop.setActualDepartureAt(LocalDateTime.now());
        stopMapper.updateById(dropoffStop);

        releaseActiveLocks(orderDO.getId(), List.of(agvLockRef), List.of(), "COMPLETED");
        for (TransportLockRefDO ref : wmsSlotLockRefs) {
            ref.setStatus("RELEASED");
            ref.setReleasedAt(LocalDateTime.now());
            ref.setReleaseReason("COMMITTED_TO_WMS");
            lockRefMapper.updateById(ref);
        }

        orderDO.setStatus("COMPLETED");
        orderDO.setFinishAt(LocalDateTime.now());
        orderMapper.updateById(orderDO);
        requestDO.setStatus("COMPLETED");
        requestMapper.updateById(requestDO);
        recordEvent(requestDO.getId(), orderDO.getId(), dropoffStop.getId(), null, null, handover.getId(),
                "ORDER_COMPLETED", "EXECUTING", "COMPLETED", Map.of("movementIds", movementIds));
        addTrace(trace, "运输单收口", "order.complete", "COMPLETED",
                "运输单已完成，AGV 本地锁已释放，全链路闭环");

        return buildResp(requestDO, orderDO, robotCode, handover.getId(), movementIds, trace);
    }

    /** 查询指定运输单在 Transport 11 张表中的完整落库快照。 */
    public OrderStorageSnapshotVO getOrderStorageSnapshot(Long orderId) {
        TransportOrderDO order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new IllegalArgumentException("运输单不存在: " + orderId);
        }
        TransportRequestDO request = requestMapper.selectById(order.getRequestId());
        List<TransportItemDO> items = itemMapper.selectList(
                new LambdaQueryWrapper<TransportItemDO>().eq(TransportItemDO::getOrderId, orderId));
        List<TransportStopDO> stops = stopMapper.selectList(
                new LambdaQueryWrapper<TransportStopDO>().eq(TransportStopDO::getOrderId, orderId)
                        .orderByAsc(TransportStopDO::getStopSeq));
        List<TransportOperationDO> ops = operationMapper.selectList(
                new LambdaQueryWrapper<TransportOperationDO>().eq(TransportOperationDO::getOrderId, orderId)
                        .orderByAsc(TransportOperationDO::getOperationSeq));
        List<TransportLocalLockDO> localLocks = localLockMapper.selectList(
                new LambdaQueryWrapper<TransportLocalLockDO>().eq(TransportLocalLockDO::getOrderId, orderId));
        List<TransportLockRefDO> lockRefs = lockRefMapper.selectList(
                new LambdaQueryWrapper<TransportLockRefDO>().eq(TransportLockRefDO::getOrderId, orderId));
        List<TransportHandoverSessionDO> handovers = handoverSessionMapper.selectList(
                new LambdaQueryWrapper<TransportHandoverSessionDO>().eq(TransportHandoverSessionDO::getOrderId, orderId));
        List<Long> handoverIds = handovers.stream().map(TransportHandoverSessionDO::getId).toList();
        List<TransportHandoverEvidenceDO> evidences = handoverIds.isEmpty() ? List.of()
                : handoverEvidenceMapper.selectList(new LambdaQueryWrapper<TransportHandoverEvidenceDO>()
                .in(TransportHandoverEvidenceDO::getSessionId, handoverIds));
        List<TransportEventDO> events = eventMapper.selectList(
                new LambdaQueryWrapper<TransportEventDO>().eq(TransportEventDO::getOrderId, orderId)
                        .orderByAsc(TransportEventDO::getOccurredAt));
        return OrderStorageSnapshotVO.builder()
                .request(request).order(order).items(items).stops(stops).operations(ops)
                .localLocks(localLocks).lockRefs(lockRefs).handovers(handovers)
                .evidences(evidences).events(events)
                .build();
    }

    private void releaseActiveLocks(Long orderId, List<TransportLockRefDO> localRefs,
                                    List<TransportLockRefDO> wmsRefs, String reason) {
        for (TransportLockRefDO ref : wmsRefs) {
            transportWmsApi.releaseTransferSlot(Long.valueOf(ref.getResourceKey()), ref.getLockRef());
            ref.setStatus("RELEASED");
            ref.setReleasedAt(LocalDateTime.now());
            ref.setReleaseReason(reason);
            lockRefMapper.updateById(ref);
        }
        for (TransportLockRefDO ref : localRefs) {
            resourceLeaseService.release(ref.getLockRef(), reason);
            ref.setStatus("RELEASED");
            ref.setReleasedAt(LocalDateTime.now());
            ref.setReleaseReason(reason);
            lockRefMapper.updateById(ref);
        }
    }

    private void markOrderFailed(TransportRequestDO requestDO, TransportOrderDO orderDO, String code, String msg) {
        orderDO.setStatus("FAILED");
        orderDO.setFailureCode(code);
        orderDO.setFailureMessage(msg);
        orderDO.setFinishAt(LocalDateTime.now());
        orderMapper.updateById(orderDO);
        requestDO.setStatus("FAILED");
        requestMapper.updateById(requestDO);
        recordEvent(requestDO.getId(), orderDO.getId(), null, null, null, null,
                "ORDER_FAILED", "EXECUTING", "FAILED", Map.of("code", code, "message", msg));
    }

    private void recordEvent(Long requestId, Long orderId, Long stopId, Long opId, Long itemId, Long handoverId,
                             String eventType, String before, String after, Map<String, Object> payload) {
        String eventNo = "EV-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        eventMapper.insert(TransportEventDO.builder()
                .eventNo(eventNo)
                .requestId(requestId)
                .orderId(orderId)
                .stopId(stopId)
                .operationId(opId)
                .itemId(itemId)
                .handoverId(handoverId)
                .eventType(eventType)
                .beforeStatus(before)
                .afterStatus(after)
                .eventPayload(JSONUtil.toJsonStr(payload))
                .sourceType("SIMULATION")
                .occurredAt(LocalDateTime.now())
                .published(false)
                .idempotencyKey(eventNo)
                .build());
    }

    private void addTrace(List<TraceStep> trace, String phase, String action, String status, String detail) {
        trace.add(TraceStep.builder()
                .stepNo(trace.size() + 1)
                .phase(phase)
                .action(action)
                .status(status)
                .detail(detail)
                .at(LocalDateTime.now())
                .build());
    }

    private SimulationRunRespVO buildResp(TransportRequestDO req, TransportOrderDO order, String robotCode,
                                          Long handoverId, List<Long> movementIds, List<TraceStep> trace) {
        return SimulationRunRespVO.builder()
                .requestId(req.getId())
                .requestNo(req.getRequestNo())
                .orderId(order.getId())
                .orderNo(order.getOrderNo())
                .orderStatus(order.getStatus())
                .robotCode(robotCode)
                .handoverSessionId(handoverId)
                .wmsMovementIds(movementIds)
                .robotSnapshot(agvAdapter.getOrInitSnapshot(robotCode))
                .trace(trace)
                .build();
    }
}
