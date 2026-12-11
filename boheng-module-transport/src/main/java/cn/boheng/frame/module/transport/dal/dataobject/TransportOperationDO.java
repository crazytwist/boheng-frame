package cn.boheng.frame.module.transport.dal.dataobject;

import cn.boheng.frame.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Transport 原子动作（命令台账）DO。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("transport_operation")
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TransportOperationDO extends TenantBaseDO {

    /** 主键。 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /** 动作编号。 */
    private String operationNo;
    /** 所属运输单编号。 */
    private Long orderId;
    /** 所属停靠点编号。 */
    private Long stopId;
    /** 关联运输对象编号。 */
    private Long itemId;
    /** 装载轮次。 */
    private Integer cycleNo;
    /** 单内动作顺序。 */
    private Integer operationSeq;
    /** 标准动作类型，见 TransportOperationType。 */
    private String operationType;
    /** 执行器类型：AGV / ROBOT_ARM / MACHINE / DOOR / WMS。 */
    private String executorType;
    /** 执行器设备编号。 */
    private Long executorId;
    /** Device 命令编号。 */
    private Long deviceCommandId;
    /** 动作源槽位。 */
    private Long sourceSlotId;
    /** 动作目标槽位。 */
    private Long targetSlotId;
    /** 协同等待站点编码（收到 waitSignal 进入 WAITING_EXTERNAL 时记录）。 */
    private String waitingStationCode;
    /** 依赖动作编号列表（逗号分隔）。 */
    private String dependsOn;
    /** 动作请求参数快照 JSON。 */
    private String requestPayload;
    /** 动作结果快照 JSON。 */
    private String responsePayload;
    /** 动作幂等键。 */
    private String idempotencyKey;
    /** 动作状态，见 TransportOperationStatus。 */
    private String status;
    /** 当前尝试次数。 */
    private Integer attempt;
    /** 最大尝试次数。 */
    private Integer maxAttempts;
    /** 动作超时时间。 */
    private LocalDateTime timeoutAt;
    /** 开始时间。 */
    private LocalDateTime startedAt;
    /** 完成时间。 */
    private LocalDateTime finishedAt;
    /** 错误编码。 */
    private String errorCode;
    /** 错误说明。 */
    private String errorMessage;
    /** 乐观锁版本。 */
    @Version
    private Integer version;
}
