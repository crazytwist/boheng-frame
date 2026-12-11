package cn.boheng.frame.module.transport.simulation;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * 仿真复合机器人适配器（内存中模拟 AGV 底盘 + 机械臂 + 车载库位 + 视觉 + 协同暂停）。
 *
 * <p>严格遵循 doc/22 定义的不变动作逻辑：
 * 一问二答（ACK -> DONE/ERROR）、中途 waitSignal -> resumeTask 协同握手、四维遥测快照演化。</p>
 */
@Component
public class SimulatedCompoundAgvAdapter {

    /** 每台仿真车辆的四维快照状态。 */
    private final Map<String, RobotSnapshot> snapshots = new ConcurrentHashMap<>();

    /** 获取或初始化一台仿真复合机器人（默认 4 个车载库位、满电 IDLE）。 */
    public RobotSnapshot getOrInitSnapshot(String robotCode) {
        return snapshots.computeIfAbsent(robotCode, code -> {
            Map<String, Boolean> slots = new LinkedHashMap<>();
            slots.put("HC_1:1", false);
            slots.put("HC_1:2", false);
            slots.put("HC_2:1", false);
            slots.put("HC_2:2", false);
            return RobotSnapshot.builder()
                    .robotCode(code)
                    .robotState("IDLE")
                    .batteryPct(92)
                    .stationCode("WAIT_HOME")
                    .slotOccupancy(slots)
                    .updatedAt(LocalDateTime.now())
                    .build();
        });
    }

    /** 分配一个空闲的车载槽位（返回如 "HC_1:1"）。 */
    public synchronized String allocateFreeRobotSlot(String robotCode) {
        RobotSnapshot snap = getOrInitSnapshot(robotCode);
        for (Map.Entry<String, Boolean> entry : snap.getSlotOccupancy().entrySet()) {
            if (!Boolean.TRUE.equals(entry.getValue())) {
                return entry.getKey();
            }
        }
        return null;
    }

    /** 格式化当前车载库位状态字符串（对齐文档 "1:有;2:无;..."）。 */
    public String formatSlotState(String robotCode) {
        RobotSnapshot snap = getOrInitSnapshot(robotCode);
        StringBuilder sb = new StringBuilder();
        int idx = 1;
        for (Map.Entry<String, Boolean> entry : snap.getSlotOccupancy().entrySet()) {
            if (idx > 1) {
                sb.append(';');
            }
            sb.append(idx).append(':').append(Boolean.TRUE.equals(entry.getValue()) ? "有" : "无");
            idx++;
        }
        return sb.toString();
    }

    /**
     * 仿真 L1 取料（PICK_TO_ROBOT）：一答校验 -> 移动到源站抓取 -> 车载槽位由无变有 -> 二答回执。
     */
    public SimActionResult executePick(String robotCode, String sourceStation, String robotSlotKey, String failAt) {
        RobotSnapshot snap = getOrInitSnapshot(robotCode);
        if ("REJECT_PICK".equalsIgnoreCase(failAt)) {
            return SimActionResult.rejected("SIM_E400", "仿真一答拒单：车端参数校验未通过");
        }
        snap.setRobotState("RUNNING");
        snap.setStationCode(sourceStation);
        snap.setUpdatedAt(LocalDateTime.now());
        if ("PICK".equalsIgnoreCase(failAt)) {
            snap.setRobotState("ERROR");
            snap.setUpdatedAt(LocalDateTime.now());
            return SimActionResult.failed("SIM_E501", "仿真二答失败：机械臂取料夹爪未检测到物料");
        }
        snap.getSlotOccupancy().put(robotSlotKey, true);
        snap.setBatteryPct(Math.max(10, snap.getBatteryPct() - 1));
        snap.setRobotState("IDLE");
        snap.setUpdatedAt(LocalDateTime.now());
        return SimActionResult.succeeded("取料完成，车载位 " + robotSlotKey + " 已置为[有]，slotState=" + formatSlotState(robotCode));
    }

    /**
     * 仿真 L1 移运（MOVE_TO_STATION）：支持中途 doorRequired 触发 waitSignal 回调 -> 外部协同 -> RESUME_TASK 放行。
     */
    public SimActionResult executeMove(String robotCode, String fromStation, String toStation,
                                       boolean doorRequired, String failAt,
                                       Consumer<String> onWaitSignal) {
        RobotSnapshot snap = getOrInitSnapshot(robotCode);
        snap.setRobotState("RUNNING");
        snap.setStationCode(fromStation + "-" + toStation);
        snap.setUpdatedAt(LocalDateTime.now());
        if (doorRequired && onWaitSignal != null) {
            String doorStation = "DOOR_" + toStation;
            snap.setStationCode(doorStation);
            snap.setUpdatedAt(LocalDateTime.now());
            // 触发 waitSignal 回调，由 Transport 侧挂起并完成开门协同 + RESUME_TASK
            onWaitSignal.accept(doorStation);
        }
        if ("MOVE".equalsIgnoreCase(failAt)) {
            snap.setRobotState("ERROR");
            snap.setUpdatedAt(LocalDateTime.now());
            return SimActionResult.failed("SIM_E502", "仿真二答失败：底盘导航避障超时");
        }
        snap.setStationCode(toStation);
        snap.setBatteryPct(Math.max(10, snap.getBatteryPct() - 2));
        snap.setRobotState("IDLE");
        snap.setUpdatedAt(LocalDateTime.now());
        return SimActionResult.succeeded("已抵达目标站点 " + toStation);
    }

    /**
     * 仿真 L1 放料（PLACE_FROM_ROBOT）：车载槽位由有变无 -> 二答回执。
     */
    public SimActionResult executePlace(String robotCode, String targetStation, String robotSlotKey, String failAt) {
        RobotSnapshot snap = getOrInitSnapshot(robotCode);
        snap.setRobotState("RUNNING");
        snap.setStationCode(targetStation);
        snap.setUpdatedAt(LocalDateTime.now());
        if ("PLACE".equalsIgnoreCase(failAt)) {
            snap.setRobotState("ERROR");
            snap.setUpdatedAt(LocalDateTime.now());
            return SimActionResult.failed("SIM_E503", "仿真二答失败：放料传感器未就位");
        }
        snap.getSlotOccupancy().put(robotSlotKey, false);
        snap.setBatteryPct(Math.max(10, snap.getBatteryPct() - 1));
        snap.setRobotState("IDLE");
        snap.setUpdatedAt(LocalDateTime.now());
        return SimActionResult.succeeded("放料完成，车载位 " + robotSlotKey + " 已置为[无]，slotState=" + formatSlotState(robotCode));
    }

    /** 仿真视觉识别有无（接收侧/AGV 侧交接证据）。 */
    public boolean visionCheckPresence(String targetSlotCode, String failAt) {
        return !"HANDOVER".equalsIgnoreCase(failAt);
    }

    /** 仿真恢复空闲状态（故障演练后一键复位或补偿时使用）。 */
    public void resetToIdle(String robotCode) {
        RobotSnapshot snap = getOrInitSnapshot(robotCode);
        snap.setRobotState("IDLE");
        snap.setUpdatedAt(LocalDateTime.now());
    }

    /** 仿真四维遥测快照。 */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RobotSnapshot {
        private String robotCode;
        private String robotState;
        private Integer batteryPct;
        private String stationCode;
        private Map<String, Boolean> slotOccupancy;
        private LocalDateTime updatedAt;
    }

    /** 仿真动作回执（模拟一问二答结果）。 */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SimActionResult {
        private boolean ackAccepted;
        private boolean succeeded;
        private String errorCode;
        private String message;

        public static SimActionResult succeeded(String message) {
            return SimActionResult.builder().ackAccepted(true).succeeded(true).message(message).build();
        }

        public static SimActionResult rejected(String code, String message) {
            return SimActionResult.builder().ackAccepted(false).succeeded(false).errorCode(code).message(message).build();
        }

        public static SimActionResult failed(String code, String message) {
            return SimActionResult.builder().ackAccepted(true).succeeded(false).errorCode(code).message(message).build();
        }
    }
}
