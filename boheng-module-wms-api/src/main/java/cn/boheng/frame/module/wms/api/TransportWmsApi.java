package cn.boheng.frame.module.wms.api;

import cn.boheng.frame.module.wms.api.dto.TransportSlotQueryReqDTO;
import cn.boheng.frame.module.wms.api.dto.TransportSlotReservationDTO;

import java.util.List;

/**
 * WMS 为 Transport 提供的槽位契约。
 *
 * <p>Transport 只通过区域查询位置，不直接访问 WMS 表；实际槽位和占用状态始终以 WMS 为准。</p>
 */
public interface TransportWmsApi {

    /**
     * 查询区域下当前可用于运输的槽位。
     *
     * @param request 区域、槽位类型和数量限制
     * @return 可用槽位快照
     */
    List<TransportSlotReservationDTO> listAvailableTransferSlots(TransportSlotQueryReqDTO request);

    /**
     * 原子锁定一个槽位。返回 null 表示槽位已被其他任务占用。
     *
     * @param slotId 槽位主键
     * @param reservationKey Transport 运行时预约标识
     * @return 锁定后的槽位快照
     */
    TransportSlotReservationDTO reserveTransferSlot(Long slotId, String reservationKey);

    /**
     * 释放运输预占的槽位。
     *
     * @param slotId 槽位主键
     * @param reservationKey Transport 运行时预约标识
     */
    void releaseTransferSlot(Long slotId, String reservationKey);

    /**
     * 交接成功后确认槽位状态，具体物料位置由后续 WMS 移动流水维护。
     *
     * @param slotId 槽位主键
     * @param reservationKey Transport 运行时预约标识
     */
    void confirmTransferSlot(Long slotId, String reservationKey);

    /**
     * 按槽位主键查询槽位快照。
     *
     * @param slotId 槽位主键
     * @return 槽位快照，不存在返回 null
     */
    TransportSlotReservationDTO getSlotById(Long slotId);

    /**
     * 按主键或槽位编码解析槽位。纯数字先按主键查，查不到再按编码查。
     *
     * @param ref 槽位主键或槽位编码
     * @return 槽位快照，不存在返回 null
     */
    TransportSlotReservationDTO resolveSlot(String ref);

    /**
     * 按主键或实例编码解析物料。纯数字先按主键查，查不到再按实例编码查。
     *
     * @param ref 物料实例主键或实例编码
     * @return 物料实例主键，不存在返回 null
     */
    Long resolveMaterialInstanceId(String ref);

    /**
     * 反查顶层物料实例当前所在的根槽位快照。
     *
     * @param materialInstanceId 物料实例主键
     * @return 所在根槽位快照，未上架或不存在返回 null
     */
    TransportSlotReservationDTO getMaterialRootSlot(Long materialInstanceId);

    /**
     * 提交物料移库落位（遵循「一顶层容器占一槽位」），生成 WMS MOVE 流水并刷新起终点槽位占用。
     *
     * @param materialInstanceId 顶层物料实例主键
     * @param targetSlotId       目标槽位主键
     * @param businessNo         业务单号（如运输单号）
     * @param idempotentKey      幂等键（防重放重复记账）
     * @return 生成的 WMS 移动流水主键
     */
    Long commitMaterialTransfer(Long materialInstanceId, Long targetSlotId, String businessNo, String idempotentKey);
}
