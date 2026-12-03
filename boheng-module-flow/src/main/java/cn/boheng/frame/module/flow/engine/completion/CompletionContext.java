package cn.boheng.frame.module.flow.engine.completion;

import java.util.List;

/**
 * 求值输入。**只给事件与配置**，不提供任何 Mapper / Spring Bean——
 * 这是 C3「可重放」约束的物理保证：想查库也没有工具。
 */
public record CompletionContext(
        Long executionId,
        String nodeId,
        int iterationNo,
        int attempt,
        List<StepEvent> events,
        CompletionSpec spec) {

    public int receivedCount() {
        return events == null ? 0 : events.size();
    }
}
