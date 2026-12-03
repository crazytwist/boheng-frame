package cn.boheng.frame.module.flow.engine.completion;

import java.util.List;

/**
 * 求值结论。三种状态，没有第四种——
 * 「要不要重发」不在判定范围内，那属于重发策略，不能由判据决定。
 *
 * <p>结算时 {@code received / expected / missing / reason} 会一并落进
 * flow_step_signal，满足 C4「可解释」：审计问「为什么算完」必须能答。</p>
 */
public record CompletionVerdict(
        Status status,
        String reason,
        int received,
        int expected,
        List<String> missing) {

    public enum Status {

        /**
         * 还没到判据要求，节点继续等待
         */
        PENDING,

        /**
         * 达到判据，按成功结算
         */
        COMPLETE,

        /**
         * 达到判据但结论是失败，或判据被违反
         */
        FAILED
    }

    public static CompletionVerdict pending(int received, int expected) {
        return new CompletionVerdict(Status.PENDING,
                "已收到 " + received + "/" + expected, received, expected, List.of());
    }

    public static CompletionVerdict complete(String reason, int received, int expected) {
        return new CompletionVerdict(Status.COMPLETE, reason, received, expected, List.of());
    }

    public static CompletionVerdict failed(String reason, int received, int expected, List<String> missing) {
        return new CompletionVerdict(Status.FAILED, reason, received, expected,
                missing == null ? List.of() : missing);
    }

    /**
     * 是否可以结算（PENDING 不结算）
     */
    public boolean settled() {
        return status != Status.PENDING;
    }

    /**
     * 结算结论是否为成功。PENDING 时无意义
     */
    public boolean success() {
        return status == Status.COMPLETE;
    }
}
