package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/** 车载库位返回。 */
@Schema(description = "管理后台 - 车载库位 Response VO")
@Data
public class TransportVehicleSlotRespVO {

    private Long id;
    private Long vehicleId;
    private String vehicleCode;
    private String areaCode;
    private String posCode;
    private String cargoKind;
    private String plateType;
    private Integer sortNo;
    private String allocStatus;
    private Integer sensorOccupied;
    private Long occupiedOrderId;
    private Long occupiedItemId;
    private Long materialInstanceId;
    private LocalDateTime lastSyncAt;
    private Integer enabled;
    private String remark;
}
