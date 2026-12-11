package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 运载车辆新增/修改入参。 */
@Schema(description = "管理后台 - 运载车辆保存 Request VO")
@Data
public class TransportVehicleSaveReqVO {

    @Schema(description = "主键，修改时必填")
    private Long id;

    @Schema(description = "车辆编码", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "车辆编码不能为空")
    private String vehicleCode;

    @Schema(description = "车辆名称", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "车辆名称不能为空")
    private String vehicleName;

    @Schema(description = "车辆类型")
    private String vehicleType;

    @Schema(description = "协议类型")
    private String protocolType;

    @Schema(description = "车端接口根地址", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "接口地址不能为空")
    private String endpointUrl;

    @Schema(description = "支持的载荷大类（逗号分隔）")
    private String supportedCargoKinds;

    @Schema(description = "最低允许派单电量")
    @Min(value = 0, message = "最低派单电量不能小于 0")
    @Max(value = 100, message = "最低派单电量不能大于 100")
    private Integer minDispatchBatteryPct;

    @Schema(description = "建议回充电量阈值")
    @Min(value = 0, message = "回充电量阈值不能小于 0")
    @Max(value = 100, message = "回充电量阈值不能大于 100")
    private Integer chargeTriggerBatteryPct;

    @Schema(description = "心跳超时秒数（0 表示不校验）")
    @Min(value = 0, message = "心跳超时不能小于 0")
    private Integer heartbeatTimeoutSec;

    @Schema(description = "是否启用：1 启用 / 0 停用")
    private Integer enabled;

    @Schema(description = "备注")
    private String remark;
}
