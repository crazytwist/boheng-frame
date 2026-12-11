package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/** 搬运路线返回。 */
@Schema(description = "管理后台 - 搬运路线")
@Data
public class TransportRouteRespVO {

    private Long id;
    private String routeCode;
    private String routeName;
    private String routeType;
    private String sourceType;
    private String sourceZoneCode;
    private String sourceStationCode;
    private String targetType;
    private String targetZoneCode;
    private String targetStationCode;
    private String dispatchMode;
    private String presetFlowKey;
    private String cargoKind;
    private String plateType;
    private Integer agvLoadCapacity;
    private Boolean doorRequired;
    private Integer priority;
    private Integer enabled;
    private String remark;
    private LocalDateTime createTime;
}
