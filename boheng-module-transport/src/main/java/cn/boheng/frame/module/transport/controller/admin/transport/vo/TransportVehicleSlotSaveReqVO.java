package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 车载库位新增/修改入参。 */
@Schema(description = "管理后台 - 车载库位保存 Request VO")
@Data
public class TransportVehicleSlotSaveReqVO {

    @Schema(description = "主键，修改时必填")
    private Long id;

    @Schema(description = "所属车辆 ID", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "所属车辆不能为空")
    private Long vehicleId;

    @Schema(description = "车载区域编码", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "区域编码不能为空")
    private String areaCode;

    @Schema(description = "车载位号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "位号不能为空")
    private String posCode;

    @Schema(description = "可承载大类：PLATE / TUBE / ANY")
    private String cargoKind;

    @Schema(description = "适配托板类型（为空不限）")
    private String plateType;

    @Schema(description = "分配优先级，越小越优先")
    private Integer sortNo;

    @Schema(description = "是否启用：1 启用 / 0 停用")
    private Integer enabled;

    @Schema(description = "备注")
    private String remark;
}
