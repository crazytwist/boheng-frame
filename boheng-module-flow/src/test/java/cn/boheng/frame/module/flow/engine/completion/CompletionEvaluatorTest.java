package cn.boheng.frame.module.flow.engine.completion;

import cn.boheng.frame.module.flow.engine.completion.rule.TerminalRule;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 完成判据：钉住「事实与结论分离」的四条硬约束。
 *
 * <p>这些用例不碰库、不起 Spring——判据必须是纯函数（只吃事件与配置），
 * 所以它能被单测完整覆盖，也就意味着给定同一批事件永远得到同一个结论。</p>
 */
class CompletionEvaluatorTest {

    private final CompletionEvaluator evaluator =
            new CompletionEvaluator(List.of(new TerminalRule()));

    private static StepEvent event(String key, boolean terminal, Boolean success) {
        return new StepEvent(1L, "n1", 0, 1, key, StepEvent.SOURCE_DEVICE,
                terminal, success, "{}", null, LocalDateTime.now());
    }

    private CompletionVerdict evaluate(CompletionSpec spec, StepEvent... events) {
        return evaluator.evaluate(new CompletionContext(1L, "n1", 0, 1, List.of(events), spec));
    }

    /**
     * 只有中间回调：不结算。这是「一条命令回调多次」的核心——中间态绝不放行节点
     */
    @Test
    void terminalPendingOnProgressOnly() {
        CompletionVerdict verdict = evaluate(CompletionSpec.terminal(CompletionTrigger.CALLBACK),
                event("p1", false, null), event("p2", false, null));
        assertEquals(CompletionVerdict.Status.PENDING, verdict.status());
        assertFalse(verdict.settled());
        assertEquals(2, verdict.received());
    }

    /**
     * 终态到达即完成，且计数带着走（审计要回答「第几条算完的」）
     */
    @Test
    void terminalCompletesOnTerminalEvent() {
        CompletionVerdict verdict = evaluate(CompletionSpec.terminal(CompletionTrigger.CALLBACK),
                event("p1", false, null), event("cmd_9", true, true));
        assertEquals(CompletionVerdict.Status.COMPLETE, verdict.status());
        assertTrue(verdict.success());
        assertEquals(2, verdict.received());
        assertEquals(1, verdict.expected());
        assertTrue(verdict.reason().contains("cmd_9"));
    }

    /**
     * 终态但结论是失败：判失败，不能静默当成功
     */
    @Test
    void terminalFailsWhenTerminalEventFailed() {
        CompletionVerdict verdict = evaluate(CompletionSpec.terminal(CompletionTrigger.CALLBACK),
                event("cmd_9", true, false));
        assertEquals(CompletionVerdict.Status.FAILED, verdict.status());
        assertFalse(verdict.success());
    }

    /**
     * 终态但没带结论：按失败处理。宁可报警，也不能把「不知道」当成「成功」
     */
    @Test
    void terminalFailsWhenOutcomeMissing() {
        CompletionVerdict verdict = evaluate(CompletionSpec.terminal(CompletionTrigger.CALLBACK),
                event("cmd_9", true, null));
        assertEquals(CompletionVerdict.Status.FAILED, verdict.status());
    }

    /**
     * 配置不完整必须抛：把 COUNT 写成没给条数，静默降级成 TERMINAL 会让节点提前放行
     */
    @Test
    void malformedSpecThrows() {
        CompletionSpec broken = new CompletionSpec(CompletionTrigger.CALLBACK,
                CompletionRuleType.COUNT, null, null, null, null);
        assertFalse(broken.isWellFormed());
        assertThrows(IllegalStateException.class, () -> evaluate(broken, event("p1", false, null)));
    }

    /**
     * 判据未注册也要抛。本期只实现了 TERMINAL，其余类型必须显式暴露未就绪，
     * 不能悄悄退化成「收到就算完」
     */
    @Test
    void unregisteredRuleThrows() {
        CompletionSpec count = CompletionSpec.count(3);
        assertTrue(count.isWellFormed());
        assertThrows(IllegalStateException.class, () -> evaluate(count, event("p1", false, null)));
    }

    /**
     * 声明缺失（spec 为 null）直接抛，不允许「没有契约就当完成」
     */
    @Test
    void missingSpecThrows() {
        assertThrows(IllegalStateException.class, () -> evaluate(null, event("p1", true, true)));
    }

    /**
     * 判据要求的事件数：TERMINAL / ANY_OF 恒为 1，ALL_OF 等于键数，CUSTOM 未知返回 -1
     */
    @Test
    void expectedEventsCounts() {
        assertEquals(1, CompletionSpec.terminal(CompletionTrigger.CALLBACK).expectedEvents());
        assertEquals(3, CompletionSpec.count(3).expectedEvents());
        assertEquals(2, CompletionSpec.allOf(Set.of("a", "b")).expectedEvents());
        assertEquals(-1, new CompletionSpec(CompletionTrigger.CALLBACK,
                CompletionRuleType.CUSTOM, null, null, null, "myJudge").expectedEvents());
    }
}
