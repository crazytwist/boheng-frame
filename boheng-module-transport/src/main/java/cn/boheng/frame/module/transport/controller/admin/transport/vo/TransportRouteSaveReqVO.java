package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 新增或修改搬运路线。 */
@Schema(description = "管理后台 - 搬运路线保存")
@Data
public class TransportRouteSaveReqVO {

    @Schema(description = "主键，新增时为空")
    private Long id;

    @Schema(description = "路线编码")
    @NotBlank(message = "路线编码不能为空")
    private String routeCode;

    @Schema(description = "路线名称")
    @NotBlank(message = "路线名称不能为空")
    private String routeName;

    @Schema(description = "执行载体：AGV / CONVEYOR / ROBOT_ARM / MANUAL")
    @NotBlank(message = "执行载体不能为空")
    private String routeType;

    @Schema(description = "起点类型：STORAGE / MACHINE / BUFFER / DOOR")
    @NotBlank(message = "起点类型不能为空")
    private String sourceType;

    @Schema(description = "起点区域编码")
    private String sourceZoneCode;

    @Schema(description = "起点站点编码")
    private String sourceStationCode;

    @Schema(description = "终点类型：STORAGE / MACHINE / BUFFER / DOOR")
    @NotBlank(message = "终点类型不能为空")
    private String targetType;

    @Schema(description = "终点区域编码")
    private String targetZoneCode;

    @Schema(description = "终点站点编码")
    private String targetStationCode;

    @Schema(description = "下发粒度：STEP_BY_STEP / COMPOSITE / PRESET_FLOW")
    @NotBlank(message = "下发粒度不能为空")
    private String dispatchMode;

    @Schema(description = "车端预置工作流键")
    private String presetFlowKey;

    @Schema(description = "载荷大类：PLATE / TUBE")
    @NotBlank(message = "载荷大类不能为空")
    private String cargoKind;

    @Schema(description = "托板类型")
    private String plateType;

    @Schema(description = "单趟最大装载件数")
    @NotNull(message = "装载件数不能为空")
    private Integer agvLoadCapacity;

    @Schema(description = "是否需要门禁")
    private Boolean doorRequired;

    @Schema(description = "优选级，数值越大越优先")
    private Integer priority;

    @Schema(description = "是否启用：1 启用 / 0 停用")
    @NotNull(message = "启用状态不能为空")
    private Integer enabled;

    @Schema(description = "备注")
    private String remark;
}
