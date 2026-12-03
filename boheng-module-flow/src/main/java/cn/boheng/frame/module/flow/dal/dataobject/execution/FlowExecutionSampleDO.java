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
 * 执行与样本的关联。双向查询的基础。
 *
 * <p>没有这张表时，样本只活在 {@code flow_execution.input_params} 的 JSON 里，
 * 「这个样本做过哪些实验」只能翻 JSON，无法索引、无法 join、无法按样本过滤权限。</p>
 *
 * <p>{@code role} 不能省：同一批次「投入 1 个母样本、产出 4 个子样本」，
 * 缺了方向会把产出数算成参与者数。</p>
 */
@TableName("flow_execution_sample")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FlowExecutionSampleDO extends TenantBaseDO {

    /**
     * 方向：本执行投入的样本
     */
    public static final String ROLE_INPUT = "INPUT";

    /**
     * 方向：本执行产出的样本
     */
    public static final String ROLE_OUTPUT = "OUTPUT";

    /**
     * 主键，雪花算法
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 执行
     */
    private Long executionId;

    /**
     * 样本业务编号，与 SampleApi 的 sampleId 相同，不是 wms_sample_info 的主键
     */
    private String sampleId;

    /**
     * 方向：INPUT 投入 / OUTPUT 产出
     */
    private String role;

    /**
     * 同执行同角色内的顺序。流式扇出按它排序；单一投入时为空
     */
    private Integer seq;

    /**
     * 绑定时刻。与 create_time 的区别：绑定可能晚于行创建（如产出后补登记）
     */
    private LocalDateTime boundAt;

}
