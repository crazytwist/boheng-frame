package cn.boheng.frame.module.flow.engine.execution;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 样本编号、子流程收口和定义指纹这三处守卫。
 */
class FlowExecutionGuardTest {

    @Test
    void sampleCodeKeepsBusinessBarcode() {
        assertEquals("S001", FlowExecutionEngine.sampleCode("S001"));
        assertEquals("S001", FlowExecutionEngine.sampleCode("  S001  "));
        assertNull(FlowExecutionEngine.sampleCode("   "));
        assertNull(FlowExecutionEngine.sampleCode(null));
    }

    @Test
    void childGroupWaitsUntilPlannedCountExists() {
        assertFalse(FlowExecutionEngine.childGroupReady(1, 2, true));
        assertTrue(FlowExecutionEngine.childGroupReady(2, 2, true));
        assertFalse(FlowExecutionEngine.childGroupReady(2, 2, false));
        assertEquals(2, FlowExecutionEngine.declaredChildCount("{\"children\":2}"));
        assertEquals(-1, FlowExecutionEngine.declaredChildCount(null));
    }

    @Test
    void checksumDriftRequiresBothSides() {
        assertTrue(FlowExecutionEngine.checksumDrifted("aaa", "bbb"));
        assertFalse(FlowExecutionEngine.checksumDrifted("aaa", "aaa"));
        assertFalse(FlowExecutionEngine.checksumDrifted(null, "bbb"));
        assertFalse(FlowExecutionEngine.checksumDrifted("aaa", "  "));
    }
}
