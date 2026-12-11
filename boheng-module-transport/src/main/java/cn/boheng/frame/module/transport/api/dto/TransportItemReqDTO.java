package cn.boheng.frame.module.transport.api.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 单个运输对象的起点、终点、载荷规格与业务引用。
 */
@Data
public class TransportItemReqDTO {
    /** WMS 顶层物料实例主键（遵循「一顶层容器占一槽位」）。 */
    private Long materialInstanceId;
    /** 起点槽位主键（可空，为空时从 WMS 实例 root_slot_id 反查）。 */
    private Long sourceSlotId;
    /** 目标槽位主键（可空，为空时从 targetZoneCode 自动预约空闲槽位）。 */
    private Long targetSlotId;
    /** 载荷大类：PLATE / TUBE（可空，继承工艺模板默认）。 */
    private String cargoKind;
    /** 抓取高度基准规格码（如 Plate_5，可空）。 */
    private String cargoSpecCode;
    /** 搬运数量（盘默认 1，管为 1..N）。 */
    private BigDecimal quantity;
    /** 管件源起始孔位（TUBE 模式使用）。 */
    private Integer sourceStartIndex;
    /** 管件目标起始孔位（TUBE 模式使用）。 */
    private Integer targetStartIndex;

    /** 兼容旧骨架字段：物料或载具引用。 */
    private String loadUnitRef;
    /** 兼容旧骨架字段：起始槽位引用。 */
    private String sourceSlotRef;
    /** 兼容旧骨架字段：目标槽位引用。 */
    private String targetSlotRef;
}
