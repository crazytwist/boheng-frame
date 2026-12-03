package cn.boheng.frame.module.flow.engine.type;

import cn.boheng.frame.module.flow.engine.type.builtin.ValidateStepType;
import cn.boheng.frame.module.flow.enums.FlowConstants;
import cn.boheng.frame.module.flow.enums.StepRole;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 控制类白名单与类型角色必须一一对应。
 *
 * <p>发布校验拿 {@link StepTypeRegistry#isControlType} 判断「节点可以不挂能力」。
 * 白名单漏一个类型，那种节点就会被当成「引用了不存在的步骤」在发布期拒掉——
 * 代码是对的，配不出来。`validate` 就漏过：它声明 {@code StepRole.CONTROL}，
 * 逻辑全在 type_config 里，本来不需要能力目录。</p>
 */
class StepTypeRegistryTest {

    /**
     * 五个控制类都必须进白名单
     */
    @Test
    void allControlTypesAreWhitelisted() {
        assertTrue(StepTypeRegistry.isControlType(FlowConstants.STEP_ROUTE));
        assertTrue(StepTypeRegistry.isControlType(FlowConstants.STEP_VALIDATE));
        assertTrue(StepTypeRegistry.isControlType(FlowConstants.STEP_LOOP));
        assertTrue(StepTypeRegistry.isControlType(FlowConstants.STEP_SUBFLOW));
        assertTrue(StepTypeRegistry.isControlType(FlowConstants.STEP_TIMER_WAIT));
    }

    /**
     * 动作类不该进白名单：它们必须挂到能力目录上，否则设备编码、参数集都没地方取
     */
    @Test
    void actionTypesAreNotControl() {
        assertFalse(StepTypeRegistry.isControlType(FlowConstants.STEP_DEVICE_COMMAND));
        assertFalse(StepTypeRegistry.isControlType(FlowConstants.STEP_DEVICE_TASK));
        assertFalse(StepTypeRegistry.isControlType(FlowConstants.STEP_MANUAL_TASK));
        assertFalse(StepTypeRegistry.isControlType(FlowConstants.STEP_SCRIPT_RUN));
        assertFalse(StepTypeRegistry.isControlType(FlowConstants.STEP_BEAN_INVOKE));
    }

    /**
     * 未知类型与空值一律按「不是控制类」处理：宁可在发布期报「步骤不存在」，
     * 也不要把一个写错类型的节点放过去，运行时才炸
     */
    @Test
    void unknownTypeIsNotControl() {
        assertFalse(StepTypeRegistry.isControlType("no.such.type"));
        assertFalse(StepTypeRegistry.isControlType(null));
    }

    /**
     * 白名单和角色声明必须对得上——这一条是防止将来新增控制类时又漏掉
     */
    @Test
    void validateDescriptorDeclaresControlRole() {
        ValidateStepType type = new ValidateStepType();

        assertTrue(StepRole.CONTROL == type.role(), "validate 声明为控制类");
        assertTrue(StepTypeRegistry.isControlType(type.type()),
                "声明成控制类就必须进白名单，否则发布期配不出来");
    }

}
