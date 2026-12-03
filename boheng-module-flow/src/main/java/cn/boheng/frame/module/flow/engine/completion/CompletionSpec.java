package cn.boheng.frame.module.flow.engine.completion;

import cn.hutool.core.collection.CollUtil;

import java.util.Set;

/**
 * 节点完成契约的声明部分。设计器落库、发布期校验、运行期求值都读它。
 *
 * <p>本期只承载「达到什么条件算完成」，超时与重发策略（dispatchTimeoutMs /
 * awaitTimeoutMs / redispatchPolicy）在 S2 落地 SPLIT 形态时再加——那时才有写入方，
 * 现在加进来就是「DDL/配置有、代码不读」的死字段。</p>
 *
 * @param trigger       谁触发判定
 * @param rule          判据
 * @param expectedCount COUNT / THRESHOLD 用：预期事件总数
 * @param expectedKeys  ALL_OF 用：必须到齐的 event_key
 * @param threshold     THRESHOLD 用：放行所需的条数
 * @param judgeBean     CUSTOM 用：CompletionJudge 的 bean 名
 */
public record CompletionSpec(
        CompletionTrigger trigger,
        CompletionRuleType rule,
        Integer expectedCount,
        Set<String> expectedKeys,
        Integer threshold,
        String judgeBean) {

    /**
     * 单事件完成。存量节点（device.command / manual / timer / subflow）默认走这条
     */
    public static CompletionSpec terminal(CompletionTrigger trigger) {
        return new CompletionSpec(trigger, CompletionRuleType.TERMINAL, 1, null, null, null);
    }

    /**
     * 收满 n 条算完
     */
    public static CompletionSpec count(int expectedCount) {
        return new CompletionSpec(CompletionTrigger.CALLBACK, CompletionRuleType.COUNT,
                expectedCount, null, null, null);
    }

    /**
     * 指定键全部到齐算完
     */
    public static CompletionSpec allOf(Set<String> keys) {
        return new CompletionSpec(CompletionTrigger.CALLBACK, CompletionRuleType.ALL_OF,
                keys == null ? 0 : keys.size(), keys, null, null);
    }

    /**
     * 判据要求的事件数。CUSTOM 返回 -1（由 Bean 自己决定），ANY_OF 恒为 1。
     *
     * <p>这个值会写进 flow_step_signal.expected，让审计能回答「要求几条、实到几条」。
     */
    public int expectedEvents() {
        return switch (rule) {
            case TERMINAL, ANY_OF -> 1;
            case COUNT, THRESHOLD -> expectedCount == null ? 1 : expectedCount;
            case ALL_OF -> CollUtil.isEmpty(expectedKeys) ? 0 : expectedKeys.size();
            case CUSTOM -> -1;
        };
    }

    /**
     * 声明是否完整。发布期校验用；运行期发现不完整应当直接判失败，不能静默当成 TERMINAL
     */
    public boolean isWellFormed() {
        return switch (rule) {
            case COUNT, THRESHOLD -> expectedCount != null && expectedCount > 0;
            case ALL_OF -> CollUtil.isNotEmpty(expectedKeys);
            case CUSTOM -> judgeBean != null && !judgeBean.isBlank();
            case TERMINAL, ANY_OF -> true;
        };
    }
}
