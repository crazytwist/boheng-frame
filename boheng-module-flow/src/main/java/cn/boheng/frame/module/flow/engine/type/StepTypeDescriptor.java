package cn.boheng.frame.module.flow.engine.type;

import cn.boheng.frame.module.flow.enums.CompletionMode;
import cn.boheng.frame.module.flow.enums.StepRole;
import cn.boheng.frame.module.flow.service.definition.model.FlowIssue;

import java.util.List;

/**
 * 一种步骤类型的说明书。定义层用它做发布校验，运行层用它决定怎么收尾。
 * 新增一种能力 = 写一个 Descriptor + 一个 Executor，注册进 Spring 容器即可，不改 Flow 核心。
 */
public interface StepTypeDescriptor {

    /**
     * 类型唯一 key，如 device.command。注册表按它去重。
     */
    String type();

    /**
     * 角色。决定调度器怎么对待这个节点。
     */
    StepRole role();

    /**
     * 完成方式。决定执行器返回后调度器怎么结算。
     */
    CompletionMode completionMode();

    /**
     * type_config 反序列化的目标类型。配置 POJO 放在 engine/type/config 下。
     */
    Class<?> configType();

    /**
     * 失败后是否允许重试。物理动作可以重发，人工确认重试没有意义。
     */
    default boolean retryable() {
        return true;
    }

    /**
     * 回报兜底超时（毫秒）：节点已经下发成功、进入等待后，最多再等多久。
     *
     * <p>这个值不能和 {@code timeoutMs} 共用一个字段，两者差一个量级：
     * 受理超时是秒级（一次 HTTP 往返），执行超时是分钟级（设备自己的 callback_timeout_sec），
     * 回报超时是分钟到小时级（设备干完活 + 网络抖动 + 对方系统排队）。
     * 塞进同一个字段，结果必然是「要么太短误杀，要么太长挂死」。</p>
     *
     * <p>传配置对象而不是无参：同一能力在不同设备上量级差很远
     * （酶标仪读数按秒，液相走梯度按小时），只能由节点配置决定，不能由类型写死。</p>
     *
     * <p><b>只对需要「等结果回来」的类型有意义</b>。同步返回的类型填了也没人读——
     * 引擎只在落 WAITING 时调用它。</p>
     *
     * @param config 已按 {@link #configType()} 反序列化的节点配置，可能为 null
     * @return 毫秒。<b>0 = 未声明</b>，调用方按自己的默认口径兜底（保持历史行为）；
     *         <b>&lt;0 = 显式不设兜底</b>，节点一直等下去，由人工或取消收口
     */
    default long awaitTimeoutMs(Object config) {
        return 0;
    }

    /**
     * 发布期校验类型专属配置。发现问题往 issues 里追加，nodeId 由调用方带入。
     */
    void validate(Object config, String nodeId, List<FlowIssue> issues);

}
