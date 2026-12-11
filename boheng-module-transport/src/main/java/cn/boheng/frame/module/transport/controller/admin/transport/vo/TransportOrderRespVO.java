package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 运输单及当前状态。 */
@Schema(description = "管理后台 - 运输单")
@Data
public class TransportOrderRespVO {

    private Long id;
    private String orderNo;
    private Long requestId;
    private String requestNo;
    private Integer sequenceNo;
    private Integer totalTrips;
    private String routeCode;
    private String routeName;
    private String status;
    private Integer targetItemCount;
    private Integer loadedItemCount;
    private String plateType;
    private String primaryExecutorType;
    private String primaryExecutorCode;
    private String failureCode;
    private String failureMessage;
    private LocalDateTime dispatchAt;
    private LocalDateTime startAt;
    private LocalDateTime finishAt;
    private LocalDateTime createTime;
    private String remark;

    private Long materialInstanceId;
    private String sourceSlotCode;
    private String targetSlotCode;

    private List<TransportOrderItemRespVO> items;
}
