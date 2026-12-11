package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/** 运载车辆列表与详情返回。 */
@Schema(description = "管理后台 - 运载车辆 Response VO")
@Data
public class TransportVehicleRespVO {

    private Long id;
    private String vehicleCode;
    private String vehicleName;
    private String vehicleType;
    private String protocolType;
    private String endpointUrl;
    private String supportedCargoKinds;
    private Integer minDispatchBatteryPct;
    private Integer chargeTriggerBatteryPct;
    private Integer heartbeatTimeoutSec;
    private String runState;
    private Integer batteryPct;
    private String currentStation;
    private Long currentOrderId;
    private LocalDateTime lastHeartbeatAt;
    private Integer enabled;
    private String remark;
    private LocalDateTime createTime;

    /** 启用中的车载库位总数。 */
    private Integer totalSlotCount;
    /** 当前可派单的空闲库位数（FREE 且传感器无货）。 */
    private Integer freeSlotCount;
    /** 逻辑占用库位数（RESERVED / OCCUPIED）。 */
    private Integer occupiedSlotCount;
    /** 传感器报有货的库位数。 */
    private Integer sensorOccupiedCount;
    /** 异常锁定库位数（FAULT）。 */
    private Integer faultSlotCount;
}
