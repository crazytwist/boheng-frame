package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** 批量下运输单入参：一次提交多件物料，按路线与车辆承载能力自动拆趟。 */
@Schema(description = "管理后台 - 批量创建运输单 Request VO")
@Data
public class TransportOrderBatchCreateReqVO {

    @Schema(description = "路线编码", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "请选择路线")
    private String routeCode;

    @Schema(description = "待搬运物料明细列表", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = "至少填写一条物料明细")
    @Valid
    private List<Item> items;

    @Schema(description = "备注")
    private String remark;

    @Data
    public static class Item {
        @Schema(description = "物料实例编码或主键", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "物料实例不能为空")
        private String materialCode;

        @Schema(description = "起点槽位编码或主键（可空，默认取物料当前槽位）")
        private String sourceSlotCode;

        @Schema(description = "目标槽位编码或主键", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "目标槽位不能为空")
        private String targetSlotCode;

        @Schema(description = "数量")
        private BigDecimal quantity;
    }
}
