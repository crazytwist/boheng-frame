package cn.boheng.frame.module.flow.engine.type.config;

import lombok.Data;

/**
 * device.command 的类型配置。
 * v3 起设备编码和动作从 flow_step 独立列收敛到这里。
 */
@Data
public class DeviceCommandConfig {

    /**
     * 台账上的设备编码
     */
    private String deviceCode;

    /**
     * 该设备类型下的动作编码
     */
    private String actionCode;

    /**
     * 设备参数集主键。运行期读取其默认值，再由步骤默认参数和节点映射覆盖。
     */
    private Long paramSetId;

    /**
     * 解析规则编码。空则用动作上配置的规则
     */
    private String codecCode;

    /**
     * 回报兜底超时（秒）。设备受理之后，最多再等它多久回报结果。
     *
     * <p>和节点执行超时分工不同：执行超时管「这一次下发请求」，秒级；
     * 本字段管「设备把活干完」，分钟到小时级。流式跑一管 5 分钟、液相走梯度 2 小时、
     * 培养箱孵育过夜，都是正常值，用执行超时去等它们必然误杀。</p>
     *
     * <p>不填取 {@code FlowConstants.DEFAULT_AWAIT_TIMEOUT_MS}。</p>
     */
    private Long awaitTimeoutSec;

}
