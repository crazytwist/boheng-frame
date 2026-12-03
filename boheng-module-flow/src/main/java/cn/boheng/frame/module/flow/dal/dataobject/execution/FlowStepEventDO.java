package cn.boheng.frame.module.flow.dal.dataobject.execution;

import cn.boheng.frame.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.time.LocalDateTime;

/**
 * 节点事件事实。一条命令的每次回调落一行，只增不改。
 *
 * <p>与 {@link FlowStepSignalDO} 的分工：「事件是事实，信号是结论」。
 * 事件可以有 0..N 条（分 5 批回报就是 5 条），信号只有 0..1 条（达到完成判据才产生）。
 * 把两者分开，才能表达「一条命令多次回调」（doc/17 第一节）。</p>
 *
 * <p>幂等靠 {@code event_key}：同一命令同一事件键重发，唯一键挡掉，计数不变。</p>
 */
@TableName("flow_step_event")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FlowStepEventDO extends TenantBaseDO {

    /**
     * 主键，雪花算法
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 所属运行
     */
    private Long executionId;

    /**
     * 节点编码
     */
    private String nodeId;

    /**
     * 循环轮次。非循环节点恒为 0
     */
    private Integer iterationNo;

    /**
     * 该轮第几次尝试。重试后属于新的一轮事件
     */
    private Integer attempt;

    /**
     * 事件幂等键。厂商 eventId / 孔位号 / 批次号；都没有时用 seq+body 哈希
     */
    private String eventKey;

    /**
     * 事件来源：DEVICE / TIMER / MANUAL / CHILD / EXTERNAL
     */
    private String source;

    /**
     * 本条是否为终态。由设备域按协议判定，流程域不改写
     */
    private Boolean terminal;

    /**
     * 本条事件的结论。仅终态时有值，供 TerminalRule 判定
     */
    private Boolean success;

    /**
     * 事件原文或解析后结果。结算时作为节点输出的来源
     */
    private String payload;

    /**
     * 业务发生时间（设备自报时间戳）。设备不给则为空，不用收到时间顶替
     */
    private LocalDateTime occurredAt;

    /**
     * 平台收到时间（记录时基）。永不回填为业务时间
     */
    private LocalDateTime receivedAt;

}
