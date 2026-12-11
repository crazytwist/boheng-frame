package cn.boheng.frame.module.wms.api;

import cn.boheng.frame.module.wms.api.dto.TransportSlotQueryReqDTO;
import cn.boheng.frame.module.wms.api.dto.TransportSlotReservationDTO;
import cn.boheng.frame.module.wms.controller.admin.instance.vo.MaterialInstanceTransferReqVO;
import cn.boheng.frame.module.wms.dal.dataobject.instance.MaterialInstanceDO;
import cn.boheng.frame.module.wms.dal.dataobject.slot.SlotDO;
import cn.boheng.frame.module.wms.dal.mysql.instance.MaterialInstanceMapper;
import cn.boheng.frame.module.wms.dal.mysql.slot.SlotMapper;
import cn.boheng.frame.module.wms.enums.SlotStatusEnum;
import cn.boheng.frame.module.wms.service.instance.MaterialInstanceService;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** WMS 槽位与移库契约实现。 */
@Service
@RequiredArgsConstructor
public class TransportWmsApiImpl implements TransportWmsApi {

    /** WMS 槽位数据访问对象。 */
    private final SlotMapper slotMapper;
    /** WMS 物料实例数据访问对象。 */
    private final MaterialInstanceMapper materialInstanceMapper;
    /** WMS 物料实例核心服务。 */
    private final MaterialInstanceService materialInstanceService;

    /** 查询区域下空闲且未被物料占用的中转槽位。 */
    @Override
    public List<TransportSlotReservationDTO> listAvailableTransferSlots(TransportSlotQueryReqDTO request) {
        return slotMapper.selectAvailableTransferSlots(request.getZoneCode(), request.getSlotType(),
                        request.getLimit() == null ? 1 : request.getLimit())
                .stream().map(this::toDTO).toList();
    }

    /** 使用 FREE -> LOCKED 的条件更新实现原子预约。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public TransportSlotReservationDTO reserveTransferSlot(Long slotId, String reservationKey) {
        int updated = slotMapper.update(null, new LambdaUpdateWrapper<SlotDO>()
                .eq(SlotDO::getId, slotId)
                .eq(SlotDO::getSlotStatus, SlotStatusEnum.FREE.name())
                .set(SlotDO::getSlotStatus, SlotStatusEnum.LOCKED.name()));
        if (updated == 0) {
            return null;
        }
        SlotDO slot = slotMapper.selectById(slotId);
        TransportSlotReservationDTO result = toDTO(slot);
        result.setReservationKey(reservationKey);
        return result;
    }

    /** 仅释放仍处于 LOCKED 的槽位，避免覆盖已被 WMS 占用的槽位。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void releaseTransferSlot(Long slotId, String reservationKey) {
        slotMapper.update(null, new LambdaUpdateWrapper<SlotDO>()
                .eq(SlotDO::getId, slotId)
                .eq(SlotDO::getSlotStatus, SlotStatusEnum.LOCKED.name())
                .set(SlotDO::getSlotStatus, SlotStatusEnum.FREE.name()));
    }

    /** 交接确认暂不改变槽位占用，最终位置由 WMS 移动服务更新。 */
    @Override
    public void confirmTransferSlot(Long slotId, String reservationKey) {
        // 槽位状态由 WMS 物料移动流水统一维护，此处保留幂等契约。
    }

    /** 按槽位主键查询槽位快照。 */
    @Override
    public TransportSlotReservationDTO getSlotById(Long slotId) {
        if (slotId == null) {
            return null;
        }
        SlotDO slot = slotMapper.selectById(slotId);
        return slot == null ? null : toDTO(slot);
    }

    /** 按主键或槽位编码解析槽位。 */
    @Override
    public TransportSlotReservationDTO resolveSlot(String ref) {
        if (ref == null || ref.isBlank()) {
            return null;
        }
        String text = ref.trim();
        if (isIdText(text)) {
            SlotDO byId = slotMapper.selectById(Long.valueOf(text));
            if (byId != null) {
                return toDTO(byId);
            }
        }
        SlotDO byCode = slotMapper.selectBySlotCode(text);
        return byCode == null ? null : toDTO(byCode);
    }

    /** 按主键或实例编码解析物料。 */
    @Override
    public Long resolveMaterialInstanceId(String ref) {
        if (ref == null || ref.isBlank()) {
            return null;
        }
        String text = ref.trim();
        if (isIdText(text)) {
            MaterialInstanceDO byId = materialInstanceMapper.selectById(Long.valueOf(text));
            if (byId != null) {
                return byId.getId();
            }
        }
        MaterialInstanceDO byCode = materialInstanceMapper.selectByInstanceCode(text);
        return byCode == null ? null : byCode.getId();
    }

    /** 19 位以内的纯数字才按雪花主键解析，避免把普通编码误当成 ID。 */
    private static boolean isIdText(String text) {
        if (text.length() > 19) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isDigit(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /** 反查顶层物料实例当前所在根槽位快照。 */
    @Override
    public TransportSlotReservationDTO getMaterialRootSlot(Long materialInstanceId) {
        if (materialInstanceId == null) {
            return null;
        }
        MaterialInstanceDO instance = materialInstanceMapper.selectById(materialInstanceId);
        if (instance == null || instance.getRootSlotId() == null) {
            return null;
        }
        SlotDO slot = slotMapper.selectById(instance.getRootSlotId());
        return slot == null ? null : toDTO(slot);
    }

    /** 调用真实 WMS 移库服务完成落位并写入 MOVE 流水。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long commitMaterialTransfer(Long materialInstanceId, Long targetSlotId, String businessNo, String idempotentKey) {
        MaterialInstanceTransferReqVO reqVO = new MaterialInstanceTransferReqVO();
        reqVO.setInstanceId(materialInstanceId);
        reqVO.setTargetSlotId(targetSlotId);
        reqVO.setBizSource("TASK");
        reqVO.setOperatorType("AUTO");
        reqVO.setRefType("ORDER");
        reqVO.setRefNo(businessNo);
        reqVO.setRemark("Transport 搬运移库: " + businessNo);
        reqVO.setIdempotentKey(idempotentKey);
        return materialInstanceService.transfer(reqVO);
    }

    /** 将 WMS 槽位对象转换为跨模块契约对象。 */
    private TransportSlotReservationDTO toDTO(SlotDO slot) {
        return TransportSlotReservationDTO.builder().slotId(slot.getId()).slotCode(slot.getSlotCode())
                .zoneCode(slot.getZoneCode()).slotType(slot.getSlotType()).slotStatus(slot.getSlotStatus())
                .devicePositionNo(slot.getDevicePositionNo())
                .availableCount(Math.max(0, (slot.getCapacity() == null ? 1 : slot.getCapacity())
                        - (slot.getOccupiedQty() == null ? 0 : slot.getOccupiedQty())))
                .build();
    }
}
