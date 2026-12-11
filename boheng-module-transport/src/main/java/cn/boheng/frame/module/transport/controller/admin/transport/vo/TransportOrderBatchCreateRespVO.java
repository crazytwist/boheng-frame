package cn.boheng.frame.module.transport.controller.admin.transport.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 批量下运输单返回：包含总需求单与拆出的各趟运输单。 */
@Schema(description = "管理后台 - 批量创建运输单 Response VO")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TransportOrderBatchCreateRespVO {

    private Long requestId;
    private String requestNo;
    private Integer tripCapacity;
    private Integer totalTrips;
    private List<Long> orderIds;
    private List<String> orderNos;
}
