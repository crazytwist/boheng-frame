package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import cn.boheng.frame.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 运输单分页条件。 */
@Schema(description = "管理后台 - 运输单分页")
@Data
@EqualsAndHashCode(callSuper = true)
public class TransportOrderPageReqVO extends PageParam {

    @Schema(description = "运输单号")
    private String orderNo;

    @Schema(description = "路线编码")
    private String routeCode;

    @Schema(description = "状态")
    private String status;
}
