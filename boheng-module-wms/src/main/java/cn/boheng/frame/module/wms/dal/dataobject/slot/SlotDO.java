package cn.boheng.frame.module.wms.dal.dataobject.slot;

import cn.boheng.frame.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;
import java.time.LocalDateTime;

/**
 * 槽位 DO
 *
 * 对应表 wms_slot_info，继承 TenantBaseDO，由租户拦截器自动隔离
 *
 * @author yinan
 */
@TableName("wms_slot_info")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SlotDO extends TenantBaseDO {

    /**
     * 主键（雪花算法，应用侧生成）
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 槽位编码
     */
    private String slotCode;

    /**
     * 挂载区域编码
     */
    private String zoneCode;

    /**
     * 槽位类型：STORAGE 存储/DEVICE 设备器位/BUFFER 暂存/WASTE 废弃
     */
    private String slotType;

    /**
     * 可用状态
     */
    private Integer status;

    /**
     * 使用状态：FREE 空闲/OCCUPIED 占用/LOCKED 锁定/CHECKING 盘点中
     */
    private String slotStatus;

    /**
     * 容量（标准位）
     */
    private Integer capacity;

    /**
     * 是否一位一批
     */
    private Boolean uniqueBatch;

    /**
     * 扩展数据（JSON，坐标描述 row/col/layer）
     */
    private String extData;

    /**
     * 适用物料（JSON 数组，可绑定试剂/容器）
     *
     * 每项：{ kind: CONTENT|CONTAINER, materialId, materialCode, materialName }
     */
    private String suitableMaterials;

    /**
     * 专属实例编号（原取原放）
     *
     * 非空时只允许该实例占用本槽位，其他实例上架被拒。
     * 与「适用物料」是两个维度：适用物料按规格提示能放什么，本字段按实例锁死归属。
     * 实例下架或报废后不清空（原取原放），因此「已预留但空着」= 本字段非空且 occupiedQty = 0。
     */
    private Long dedicatedInstanceId;

    /**
     * 专属实例编码（冗余）
     *
     * 实例被物理删除后仍可追溯是预留给谁的。
     */
    private String dedicatedInstanceCode;

    /**
     * 所属设备编码
     */
    private String deviceCode;

    /**
     * 设备侧位置标识
     */
    private String devicePositionNo;

    /**
     * 已占标准位数（=0 即 FREE）
     */
    private Integer occupiedQty;

    /**
     * 转为占用态时间
     */
    private LocalDateTime occupiedTime;

    /**
     * 乐观锁版本号
     */
    private Integer version;

    /**
     * 备注
     */
    private String description;

}
