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

/** Transport 车载库位（逻辑占用与传感器物理感应分离）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("transport_vehicle_slot")
public class TransportVehicleSlotDO extends TenantBaseDO {

    /** 主键。 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /** 所属车辆 ID。 */
    private Long vehicleId;
    /** 所属车辆编码冗余。 */
    private String vehicleCode;
    /** 车载区域编码（对应协议 agvArea，如 HC_1）。 */
    private String areaCode;
    /** 车载位号（对应协议 agvPos，如 1/2）。 */
    private String posCode;
    /** 可承载大类：PLATE / TUBE / ANY。 */
    private String cargoKind;
    /** 适配托板/工装类型（为空表示不限）。 */
    private String plateType;
    /** 优先分配顺序，越小越优先。 */
    private Integer sortNo;
    /** 逻辑占用态：FREE / RESERVED / OCCUPIED / FAULT。 */
    private String allocStatus;
    /** 传感器物理有无：0 无 / 1 有。 */
    private Integer sensorOccupied;
    /** 当前占用运输单 ID。 */
    private Long occupiedOrderId;
    /** 当前占用运输明细 ID。 */
    private Long occupiedItemId;
    /** 当前承载物料实例 ID。 */
    private Long materialInstanceId;
    /** 传感器最近同步时间。 */
    private LocalDateTime lastSyncAt;
    /** 是否启用：1 启用 / 0 停用。 */
    private Integer enabled;
    /** 备注。 */
    private String remark;
    /** 乐观锁版本号。 */
    @Version
    private Integer version;
}
