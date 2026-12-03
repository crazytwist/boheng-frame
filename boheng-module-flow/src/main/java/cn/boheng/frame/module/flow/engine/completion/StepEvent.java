package cn.boheng.frame.module.flow.engine.completion;

import java.time.LocalDateTime;

/**
 * 一个节点事件（内存对象，落库对应 flow_step_event）。
 *
 * <p>事件是**事实**：设备回调一次就是一条，不管它算不算完。
 * 「算不算完」由 {@link CompletionRule} 决定，事件本身不做判断。</p>
 *
 * @param eventKey 幂等键。厂商 eventId / 孔位号 / 批次号；都没有时由调用方用 seq+body 哈希兜底
 * @param terminal 本条是否为终态。由设备域按协议判定（DeviceResultJudge），流程域不改写
 * @param success  本条事件的结论。仅终态时有意义，非终态传 null
 */
public record StepEvent(
        Long executionId,
        String nodeId,
        int iterationNo,
        int attempt,
        String eventKey,
        String source,
        boolean terminal,
        Boolean success,
        String payload,
        LocalDateTime occurredAt,
        LocalDateTime receivedAt) {

    /**
     * 事件来源常量。与 flow_step_event.source 的取值一致
     */
    public static final String SOURCE_DEVICE = "DEVICE";
    public static final String SOURCE_TIMER = "TIMER";
    public static final String SOURCE_MANUAL = "MANUAL";
    public static final String SOURCE_CHILD = "CHILD";
    public static final String SOURCE_EXTERNAL = "EXTERNAL";

    /**
     * 设备回调事件。eventKey 默认取命令号（单次回调场景天然唯一）
     */
    public static StepEvent ofDevice(Long executionId, String nodeId, int iterationNo, int attempt,
                                     String eventKey, boolean terminal, Boolean success, String payload) {
        return new StepEvent(executionId, nodeId, iterationNo, attempt, eventKey,
                SOURCE_DEVICE, terminal, success, payload, null, LocalDateTime.now());
    }
}
