package cn.boheng.frame.module.transport.service;

import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehiclePageReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehicleRespVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehicleSaveReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehicleSlotRespVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehicleSlotSaveReqVO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportItemDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportOrderDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportRouteConfigDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportVehicleDO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportVehicleSlotDO;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

/** Transport 运载车辆与车载库位管理、遥测快照及派单分配服务。 */
public interface TransportVehicleService {

    /** 车辆分页（含各车库位统计）。 */
    PageResult<TransportVehicleRespVO> getVehiclePage(TransportVehiclePageReqVO reqVO);

    /** 查询单台车辆详情。 */
    TransportVehicleRespVO getVehicle(Long id);

    /** 新增车辆。 */
    Long createVehicle(TransportVehicleSaveReqVO reqVO);

    /** 修改车辆。 */
    void updateVehicle(TransportVehicleSaveReqVO reqVO);

    /** 删除车辆及其车载库位。 */
    void deleteVehicle(Long id);

    /** 主动查询车端三个 GET 接口，同步状态、站点与车载库位快照。 */
    TransportVehicleRespVO syncSnapshot(Long vehicleId);

    /** 查询某台车的全部车载库位。 */
    List<TransportVehicleSlotRespVO> getSlotList(Long vehicleId);

    /** 新增车载库位。 */
    Long createSlot(TransportVehicleSlotSaveReqVO reqVO);

    /** 修改车载库位。 */
    void updateSlot(TransportVehicleSlotSaveReqVO reqVO);

    /** 删除车载库位。 */
    void deleteSlot(Long id);

    /** 人工复位异常或残留占用的车载库位。 */
    void resetSlot(Long id);

    /** 处理车端状态上报（/state）。 */
    void onVehicleState(String vehicleCode, Integer stateCode, Integer batteryPct);

    /** 处理车端位置上报（/station）。 */
    void onVehicleStation(String vehicleCode, String station);

    /** 处理车端车载库位上报（/slot-state，格式如 1:有;2:无）。 */
    void onVehicleSlotState(String vehicleCode, String slotStateText);

    /** 在派单事务内为运输单选车并预占车载库位。 */
    VehicleAllocation allocateForOrder(TransportOrderDO order, TransportRouteConfigDO route, List<TransportItemDO> items);

    /** 运输单结束或失败时释放车辆与车载库位（失败且物理有货时置为 FAULT 防撞料）。 */
    void releaseForOrder(Long orderId, boolean succeeded, String reason);

    /** 计算当前已启用车辆中，适配指定载荷类型的最大单趟车载库位数（至少返回 1）。 */
    int resolveMaxTripCapacity(String cargoKind, String plateType);

    /** 派单分配结果。 */
    @Data
    @AllArgsConstructor
    class VehicleAllocation {
        private TransportVehicleDO vehicle;
        private List<TransportVehicleSlotDO> slots;
    }
}
