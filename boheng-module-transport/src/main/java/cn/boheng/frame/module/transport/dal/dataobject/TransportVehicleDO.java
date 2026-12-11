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
import lombok.ToString;

import java.time.LocalDateTime;

/** Transport 运载车辆档案与实时快照（AGV/复合机器人）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("transport_vehicle")
public class TransportVehicleDO extends TenantBaseDO {

    /** 主键。 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /** 车辆编码（租户内唯一）。 */
    private String vehicleCode;
    /** 车辆名称。 */
    private String vehicleName;
    /** 车辆类型：COMPOUND_AGV / AMR / CONVEYOR。 */
    private String vehicleType;
    /** 协议适配器类型。 */
    private String protocolType;
    /** 车端接口根地址。 */
    private String endpointUrl;
    /** 支持的载荷大类（逗号分隔，如 PLATE,TUBE）。 */
    private String supportedCargoKinds;
    /** 最低允许派单电量（0-100）。 */
    private Integer minDispatchBatteryPct;
    /** 建议回充电量阈值（0-100）。 */
    private Integer chargeTriggerBatteryPct;
    /** 心跳超时秒数（0 表示不校验）。 */
    private Integer heartbeatTimeoutSec;
    /** 运行状态：IDLE / RUNNING / CHARGING / ERROR / OFFLINE。 */
    private String runState;
    /** 当前电量（0-100）。 */
    private Integer batteryPct;
    /** 当前位置（站点或区间）。 */
    private String currentStation;
    /** 当前正在执行的运输单 ID（为空表示空闲）。 */
    private Long currentOrderId;
    /** 最近一次遥测或查询同步时间。 */
    private LocalDateTime lastHeartbeatAt;
    /** 是否启用：1 启用 / 0 停用。 */
    private Integer enabled;
    /** 备注。 */
    private String remark;
    /** 乐观锁版本号。 */
    @Version
    private Integer version;
}
