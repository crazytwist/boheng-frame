package cn.boheng.frame.module.transport.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 * 创建运输需求的跨模块请求参数。
 */
@Data
public class TransportRequestCreateReqDTO {
    /** 来源系统：MANUAL / FLOW / WMS / EXTERNAL。 */
    @NotBlank
    private String sourceType;
    /** 来源业务引用（流程执行号 / 人工单号等）。 */
    @NotBlank
    private String sourceRef;
    /** 防重复提交键。 */
    @NotBlank
    private String idempotencyKey;
    /** 指定工艺模板编码（可空，为空时按起终点库区匹配）。 */
    private String routeCode;
    /** 运输模式：SINGLE / SAME_DESTINATION / MILK_RUN，默认 SINGLE。 */
    private String transportMode;
    /** 目标库区编码（items[].targetSlotId 未指定时用于 WMS 自动分配空闲槽位）。 */
    private String targetZoneCode;
    /** 可选优先级，数值越大越优先，默认 100。 */
    private Integer priority;
    /** 运输对象列表。 */
    @Valid
    @NotEmpty
    private List<TransportItemReqDTO> items;
}
