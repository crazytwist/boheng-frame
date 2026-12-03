package cn.boheng.frame.module.flow.engine.execution;

import org.junit.jupiter.api.Test;

import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowStepExecutionDO;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 执行引擎纯函数测试：FANOUT 子运行的业务键生成规则。
 *
 * <p>业务键是 Java 侧幂等建行的判据，格式固定为 {@code 父运行:父节点:尝试:组号}；
 * 数据库侧再由 flow_execution.business_key_guard 生成列 + uk_flow_execution_fanout
 * 唯一索引兜底。这里把最容易改坏的拼接规则钉住——格式一变，幂等就失效。
 */
class FlowExecutionEngineTest {

    /**
     * 业务键格式：父运行:父节点:尝试:组号
     */
    @Test
    void fanoutBusinessKeyFormat() {
        assertEquals("2108834011929083906:heavy_dispatch:1:0",
                FlowExecutionEngine.fanoutBusinessKey(2108834011929083906L, "heavy_dispatch", 1, 0));
    }

    /**
     * 同一父节点同一尝试下，组号是区分粒度——组号不同键不同
     */
    @Test
    void groupIndexDistinguishesFanout() {
        assertEquals("1:dispatch:1:0", FlowExecutionEngine.fanoutBusinessKey(1L, "dispatch", 1, 0));
        assertEquals("1:dispatch:1:1", FlowExecutionEngine.fanoutBusinessKey(1L, "dispatch", 1, 1));
        assertNotEquals(
                FlowExecutionEngine.fanoutBusinessKey(1L, "dispatch", 1, 0),
                FlowExecutionEngine.fanoutBusinessKey(1L, "dispatch", 1, 1));
    }

    /**
     * 不同尝试不同键——重试后的扇出与首轮扇出互不覆盖
     */
    @Test
    void attemptDistinguishesFanout() {
        assertNotEquals(
                FlowExecutionEngine.fanoutBusinessKey(1L, "dispatch", 1, 0),
                FlowExecutionEngine.fanoutBusinessKey(1L, "dispatch", 2, 0));
    }

    // ==================== 收尾判成败：只看最新一次尝试 ====================

    /**
     * F1 的核心用例：第 1 次失败、第 2 次成功，运行必须判成功。
     *
     * <p>重试不删旧行，旧行一直是 FAILED。改造前收尾对整张表做 any(DEAD||FAILED)，
     * 于是这条本该成功的运行被判失败——「重试反而把结论搞坏了」。</p>
     */
    @Test
    void retriedSuccessDoesNotFailTheExecution() {
        List<FlowStepExecutionDO> rows = List.of(
                row("rotate", 0, 1, "FAILED"),
                row("rotate", 0, 2, "SUCCESS"));

        assertFalse(FlowExecutionEngine.hasFailedNode(rows), "重试成功不能被旧失败行拖累");
    }

    /**
     * 真的失败：最后一次尝试也失败了，才判失败
     */
    @Test
    void exhaustedRetryStillFails() {
        List<FlowStepExecutionDO> rows = List.of(
                row("rotate", 0, 1, "FAILED"),
                row("rotate", 0, 2, "DEAD"));

        assertTrue(FlowExecutionEngine.hasFailedNode(rows));
    }

    /**
     * 循环里的「上一轮成功、这一轮失败」：判失败。轮次也参与取最新
     */
    @Test
    void failureInLaterIterationWins() {
        List<FlowStepExecutionDO> rows = List.of(
                row("assay", 0, 1, "SUCCESS"),
                row("assay", 1, 1, "DEAD"));

        assertTrue(FlowExecutionEngine.hasFailedNode(rows));
    }

    /**
     * 被分支裁掉的节点不算失败：它根本没执行，不该参与成败判定
     */
    @Test
    void skippedNodeIsNotFailure() {
        List<FlowStepExecutionDO> rows = List.of(
                row("assay", 0, 1, "SUCCESS"),
                row("cleanup", 0, 1, "SKIPPED"));

        assertFalse(FlowExecutionEngine.hasFailedNode(rows));
    }

    /**
     * 取最新时轮次优先于尝试序号：第 2 轮的第 1 次比第 1 轮的第 3 次更新
     */
    @Test
    void latestByNodePrefersIterationOverAttempt() {
        List<FlowStepExecutionDO> rows = List.of(
                row("assay", 0, 3, "FAILED"),
                row("assay", 1, 1, "SUCCESS"));

        assertEquals("SUCCESS",
                FlowExecutionEngine.latestByNode(rows).get("assay").getStatus());
    }

    /**
     * 造一行节点执行
     */
    private static FlowStepExecutionDO row(String nodeId, int iterationNo, int attempt, String status) {
        FlowStepExecutionDO row = new FlowStepExecutionDO();
        row.setNodeId(nodeId);
        row.setIterationNo(iterationNo);
        row.setAttempt(attempt);
        row.setStatus(status);
        return row;
    }

}
