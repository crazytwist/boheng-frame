package cn.boheng.frame.module.flow.engine.completion.rule;

import cn.boheng.frame.module.flow.engine.completion.CompletionContext;
import cn.boheng.frame.module.flow.engine.completion.CompletionRule;
import cn.boheng.frame.module.flow.engine.completion.CompletionRuleType;
import cn.boheng.frame.module.flow.engine.completion.CompletionVerdict;
import cn.boheng.frame.module.flow.engine.completion.StepEvent;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 单事件判据：收到终态即完成。
 *
 * <p>存量节点的默认判据（设备命令、人工确认、定时、子流程终态）。
 * 中间回调（terminal=false）只累加计数，不结算——这正是「一条命令多次回调」的修复点：
 * 以前非终态回调连流水都不落，现在会作为事件留下来，进度可见、审计可查。</p>
 */
@Component
public class TerminalRule implements CompletionRule {

    @Override
    public CompletionRuleType type() {
        return CompletionRuleType.TERMINAL;
    }

    @Override
    public CompletionVerdict evaluate(CompletionContext ctx) {
        List<StepEvent> events = ctx.events() == null ? List.of() : ctx.events();
        StepEvent terminal = lastTerminal(events);
        if (terminal == null) {
            return CompletionVerdict.pending(events.size(), ctx.spec().expectedEvents());
        }
        // 终态但没带结论：按失败处理。宁可报警，不能静默当成功
        if (!Boolean.TRUE.equals(terminal.success())) {
            return CompletionVerdict.failed(
                    "终态事件判定为失败（eventKey=" + terminal.eventKey() + "）",
                    events.size(), ctx.spec().expectedEvents(), List.of());
        }
        return CompletionVerdict.complete(
                "收到终态事件（eventKey=" + terminal.eventKey() + "）",
                events.size(), ctx.spec().expectedEvents());
    }

    /**
     * 取最后一条终态事件。同一条命令理论上只有一个终态，
     * 出现多条时以最新为准（事件已按收到时间排序，但业务时间可能乱序，故显式取末尾）
     */
    private StepEvent lastTerminal(List<StepEvent> events) {
        StepEvent found = null;
        for (StepEvent event : events) {
            if (event.terminal()) {
                found = event;
            }
        }
        return found;
    }
}
