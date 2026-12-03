package cn.boheng.frame.module.flow.engine.completion;

/**
 * 完成判据的实现契约。
 *
 * <p>实现必须是**纯函数**，且满足四条约束（doc/17 第二节）：</p>
 * <ul>
 *   <li>C1 单调：新事件只能让完成度增加</li>
 *   <li>C2 幂等：同一 event_key 重复到达不改变结论（入参已去重）</li>
 *   <li>C3 可重放：不读时钟、不查库、不调外部服务</li>
 *   <li>C4 可解释：结算时给出 reason 与 missing</li>
 * </ul>
 *
 * <p>每一条都可以写成单测断言，不是口号。</p>
 */
public interface CompletionRule {

    /**
     * 本实现对应的判据类型
     */
    CompletionRuleType type();

    /**
     * 求值。方法内不得有副作用
     */
    CompletionVerdict evaluate(CompletionContext ctx);

}
