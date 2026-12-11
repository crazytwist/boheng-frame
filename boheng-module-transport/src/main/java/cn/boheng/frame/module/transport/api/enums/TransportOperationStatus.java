package cn.boheng.frame.module.transport.api.enums;

/**
 * Transport 动作台账状态（覆写一问二答 + 中途协同挂起状态机）。
 */
public enum TransportOperationStatus {
    /** 台账已建立，尚未下发。 */
    CREATED,
    /** 同步第一答通过，设备已受理。 */
    ACCEPTED,
    /** 同步第一答拒单，物理动作未启动。 */
    REJECTED,
    /** 设备正在执行中。 */
    RUNNING,
    /** 收到 waitSignal，等待外部协同（如开门/机台就绪）后放行。 */
    WAITING_EXTERNAL,
    /** 异步第二答完成，执行成功。 */
    SUCCEEDED,
    /** 执行失败或超时对账失败。 */
    FAILED,
    /** 已跳过。 */
    SKIPPED
}
