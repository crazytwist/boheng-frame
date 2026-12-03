package cn.boheng.frame.module.flow.engine.completion;

/**
 * 谁触发完成判定。与 {@link CompletionRuleType} 正交：
 * trigger 决定「什么时候来判定」，rule 决定「判定什么」。
 */
public enum CompletionTrigger {

    /**
     * 执行器同步返回，当场结算
     */
    SYNC,

    /**
     * 设备回调 / 异步任务回报
     */
    CALLBACK,

    /**
     * 定时到点
     */
    TIMER,

    /**
     * 人工确认
     */
    MANUAL,

    /**
     * 子执行终态
     */
    CHILD,

    /**
     * 外部系统回报
     */
    EXTERNAL

}
