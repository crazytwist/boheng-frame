package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/** 运输单明细。 */
@Schema(description = "管理后台 - 运输明细")
@Data
public class TransportOrderItemRespVO {

    private Long id;
    private String itemNo;
    private Long materialInstanceId;
    private BigDecimal quantity;
    private Long sourceSlotId;
    private String sourceSlotCode;
    private Long targetSlotId;
    private String targetSlotCode;
    private String robotAreaCode;
    private String robotPosCode;
    private String cargoKind;
    private String status;
}
