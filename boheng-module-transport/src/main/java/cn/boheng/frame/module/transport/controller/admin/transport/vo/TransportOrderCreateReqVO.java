package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.math.BigDecimal;

/** 手工创建一笔运输单。基础版只落需求、运单和明细，不下发车辆。 */
@Schema(description = "管理后台 - 创建运输单")
@Data
public class TransportOrderCreateReqVO {

    @Schema(description = "路线编码")
    @NotBlank(message = "路线不能为空")
    private String routeCode;

    @Schema(description = "物料实例编码或主键")
    @NotBlank(message = "物料不能为空")
    private String materialCode;

    @Schema(description = "起点槽位编码或主键，为空时取物料当前槽位")
    private String sourceSlotCode;

    @Schema(description = "目标槽位编码或主键")
    @NotBlank(message = "目标槽位不能为空")
    private String targetSlotCode;

    @Schema(description = "数量，默认 1")
    private BigDecimal quantity;

    @Schema(description = "备注")
    private String remark;
}
