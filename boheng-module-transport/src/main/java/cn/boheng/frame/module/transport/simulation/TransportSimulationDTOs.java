package cn.boheng.frame.module.transport.simulation;

import cn.boheng.frame.module.transport.api.dto.TransportRequestCreateReqDTO;
import cn.boheng.frame.module.transport.dal.dataobject.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Transport 仿真搬运请求与追踪响应 DTO。
 */
public final class TransportSimulationDTOs {

    private TransportSimulationDTOs() {}

    /** 仿真搬运触发请求（继承标准转运单入参，附带仿真控制开关）。 */
    @Data
    public static class SimulationRunReqVO extends TransportRequestCreateReqDTO {
        /** 仿真车辆编码，默认 AGV-SIM-01。 */
        private String robotCode;
        /** 是否模拟途经自动门触发 waitSignal -> RESUME_TASK 协同，默认 true。 */
        private Boolean doorRequired;
        /** 故障注入点（可空）：REJECT_PICK / PICK / MOVE / PLACE / HANDOVER / COMMIT。 */
        private String failAt;
    }

    /** 单步链路轨迹记录。 */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TraceStep {
        private int stepNo;
        private String phase;
        private String action;
        private String status;
        private String detail;
        private LocalDateTime at;
    }

    /** 仿真运行结果汇总（含关键业务 ID、WMS 流水与每步轨迹）。 */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SimulationRunRespVO {
        private Long requestId;
        private String requestNo;
        private Long orderId;
        private String orderNo;
        private String orderStatus;
        private String robotCode;
        private Long handoverSessionId;
        private List<Long> wmsMovementIds;
        private SimulatedCompoundAgvAdapter.RobotSnapshot robotSnapshot;
        private List<TraceStep> trace;
    }

    /** 11 张表的完整落库视图（供调用后直接分析数据存储）。 */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OrderStorageSnapshotVO {
        private TransportRequestDO request;
        private TransportOrderDO order;
        private List<TransportItemDO> items;
        private List<TransportStopDO> stops;
        private List<TransportOperationDO> operations;
        private List<TransportLocalLockDO> localLocks;
        private List<TransportLockRefDO> lockRefs;
        private List<TransportHandoverSessionDO> handovers;
        private List<TransportHandoverEvidenceDO> evidences;
        private List<TransportEventDO> events;
    }
}
