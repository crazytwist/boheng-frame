package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import cn.boheng.frame.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 运载车辆分页查询入参。 */
@Schema(description = "管理后台 - 运载车辆分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
public class TransportVehiclePageReqVO extends PageParam {

    @Schema(description = "车辆编码")
    private String vehicleCode;

    @Schema(description = "车辆名称")
    private String vehicleName;

    @Schema(description = "运行状态")
    private String runState;

    @Schema(description = "是否启用：1 启用 / 0 停用")
    private Integer enabled;
}
