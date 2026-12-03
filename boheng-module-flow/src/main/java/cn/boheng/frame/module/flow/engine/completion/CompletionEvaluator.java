package cn.boheng.frame.module.flow.engine.completion;

import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 判据求值的唯一入口。引擎与信号分发器只认它，不直接 new 判据。
 *
 * <p>注册方式：所有 {@link CompletionRule} 实现由 Spring 注入，按 type 建立索引。
 * 新增一种判据只需加一个实现类，调度侧零改动。</p>
 *
 * <p>这里同时守住 C4「可解释」：结算结论必须带计数，缺了直接抛异常，
 * 避免出现「节点成功了但说不清为什么」的记录。</p>
 */
@Component
public class CompletionEvaluator {

    private final Map<CompletionRuleType, CompletionRule> rules;

    public CompletionEvaluator(List<CompletionRule> ruleList) {
        Map<CompletionRuleType, CompletionRule> map = new EnumMap<>(CompletionRuleType.class);
        for (CompletionRule rule : ruleList) {
            CompletionRule previous = map.put(rule.type(), rule);
            if (previous != null) {
                throw new IllegalStateException("判据重复注册: " + rule.type());
            }
        }
        this.rules = Map.copyOf(map);
    }

    /**
     * 求值。配置不完整或判据未注册属于编码/配置错误，直接抛，不静默降级
     */
    public CompletionVerdict evaluate(CompletionContext ctx) {
        if (ctx.spec() == null) {
            throw new IllegalStateException("节点完成契约缺失: node=" + ctx.nodeId());
        }
        if (!ctx.spec().isWellFormed()) {
            throw new IllegalStateException("节点完成契约不完整: node=" + ctx.nodeId()
                    + " rule=" + ctx.spec().rule());
        }
        CompletionRule rule = rules.get(ctx.spec().rule());
        if (rule == null) {
            throw new IllegalStateException("完成判据未注册: " + ctx.spec().rule());
        }
        CompletionVerdict verdict = rule.evaluate(ctx);
        if (verdict == null) {
            throw new IllegalStateException("判据返回空结论: " + ctx.spec().rule());
        }
        if (verdict.settled() && verdict.expected() < 0) {
            throw new IllegalStateException("结算缺少预期条数，违反可解释约束: node=" + ctx.nodeId());
        }
        return verdict;
    }

    /**
     * 是否支持某判据。发布期校验用
     */
    public boolean supports(CompletionRuleType type) {
        return rules.containsKey(type);
    }

}
