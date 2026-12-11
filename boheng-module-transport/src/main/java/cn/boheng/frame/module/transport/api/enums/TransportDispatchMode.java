package cn.boheng.frame.module.transport.api.enums;

/**
 * 复合机器人任务下发粒度模式。
 */
public enum TransportDispatchMode {
    /** 分步下发（PICK / MOVE / PLACE 逐段调度）。 */
    STEP_BY_STEP,
    /** 复合打包下发（一次下发 step1 + step2 + step3）。 */
    COMPOSITE,
    /** 调用车端已标定的预置工作流。 */
    PRESET_FLOW
}
