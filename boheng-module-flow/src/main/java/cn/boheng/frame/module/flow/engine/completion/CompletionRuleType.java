package cn.boheng.frame.module.flow.engine.completion;

/**
 * 完成判据。六种，覆盖「一个节点怎么算完」的全部常见形态。
 *
 * <p>注意 ALL_SUCCESS / ANY_SUCCESS 是本枚举 ALL_OF / ANY_OF 的特例，
 * 它们原来写在 FANOUT 的完成策略里，本期起收敛到这里，不再有第二套口径。</p>
 */
public enum CompletionRuleType {

    /**
     * 收到终态事件即完成。单次回调、同步动作、人工确认、定时都用它
     */
    TERMINAL,

    /**
     * 收满 expectedCount 条事件即完成（不分成功失败，成功与否看终态事件的 success）
     */
    COUNT,

    /**
     * 指定的 event_key 集合全部到齐即完成
     */
    ALL_OF,

    /**
     * 任一事件到达即完成（多设备竞速）
     */
    ANY_OF,

    /**
     * 收满 threshold 条即完成，允许剩余事件继续到达
     */
    THRESHOLD,

    /**
     * 声明式表达不了时，交给 CompletionJudge Bean。
     * Bean 必须是纯函数：只能看事件与配置，不能发命令、查库、读时钟。
     */
    CUSTOM

}
