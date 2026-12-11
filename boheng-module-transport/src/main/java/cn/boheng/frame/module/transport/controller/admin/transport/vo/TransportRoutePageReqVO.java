package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import cn.boheng.frame.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 路线配置分页条件。 */
@Schema(description = "管理后台 - 搬运路线分页")
@Data
@EqualsAndHashCode(callSuper = true)
public class TransportRoutePageReqVO extends PageParam {

    @Schema(description = "路线编码")
    private String routeCode;

    @Schema(description = "路线名称")
    private String routeName;

    @Schema(description = "下发粒度")
    private String dispatchMode;

    @Schema(description = "是否启用：1 启用 / 0 停用")
    private Integer enabled;
}
