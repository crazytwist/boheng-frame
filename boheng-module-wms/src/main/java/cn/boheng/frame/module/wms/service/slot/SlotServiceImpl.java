package cn.boheng.frame.module.wms.service.slot;

import cn.hutool.core.util.StrUtil;
import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.framework.common.util.json.JsonUtils;
import cn.boheng.frame.framework.common.util.object.BeanUtils;
import cn.boheng.frame.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.boheng.frame.module.wms.controller.admin.slot.vo.SlotPageReqVO;
import cn.boheng.frame.module.wms.controller.admin.slot.vo.SlotSaveReqVO;
import cn.boheng.frame.module.wms.dal.dataobject.slot.SlotDO;
import cn.boheng.frame.module.wms.dal.dataobject.instance.MaterialInstanceDO;
import cn.boheng.frame.module.wms.dal.mysql.instance.MaterialInstanceMapper;
import cn.boheng.frame.module.wms.controller.admin.instance.vo.MaterialInstanceTakeOutReqVO;
import cn.boheng.frame.module.wms.service.instance.MaterialInstanceService;
import cn.boheng.frame.module.wms.dal.dataobject.zone.ZoneDO;
import cn.boheng.frame.module.wms.dal.mysql.slot.SlotMapper;
import cn.boheng.frame.module.wms.dal.mysql.zone.ZoneMapper;
import cn.boheng.frame.module.wms.enums.SlotStatusEnum;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.google.common.annotations.VisibleForTesting;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static cn.boheng.frame.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.boheng.frame.module.wms.enums.ErrorCodeConstants.*;

/**
 * 槽位 Service 实现类
 *
 * @author yinan
 */
@Service
@Validated
public class SlotServiceImpl implements SlotService {

    @Resource
    private SlotMapper slotMapper;

    @Resource
    private ZoneMapper zoneMapper;

    @Resource
    private MaterialInstanceMapper materialInstanceMapper;

    @Resource
    private MaterialInstanceService materialInstanceService;


    @Override
    public Long createSlot(SlotSaveReqVO createReqVO) {
        // 校验槽位编码的唯一性
        validateSlotCodeUnique(createReqVO.getId(), createReqVO.getSlotCode());

        // 插入
        SlotDO slot = BeanUtils.toBean(createReqVO, SlotDO.class);
        slotMapper.insert(slot);
        return slot.getId();
    }


    @Override
    public void updateSlot(SlotSaveReqVO updateReqVO) {
        // 校验存在
        validateSlotExists(updateReqVO.getId());
        // 校验槽位编码的唯一性
        validateSlotCodeUnique(updateReqVO.getId(), updateReqVO.getSlotCode());

        // 更新
        SlotDO updateObj = BeanUtils.toBean(updateReqVO, SlotDO.class);
        slotMapper.updateById(updateObj);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteSlot(Long id) {
        clearAndDeleteSlot(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteSlotList(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        ids.stream().filter(Objects::nonNull).distinct().sorted().forEach(this::clearAndDeleteSlot);
    }

    /** 删除槽位前下架其中的顶层实例；实例和下架流水保留。 */
    private void clearAndDeleteSlot(Long id) {
        SlotDO slot = slotMapper.selectByIdForUpdate(id);
        if (slot == null) {
            throw exception(SLOT_NOT_EXISTS);
        }
        List<MaterialInstanceDO> placed = materialInstanceMapper.selectList(
                new LambdaQueryWrapperX<MaterialInstanceDO>()
                        .eq(MaterialInstanceDO::getRootSlotId, id)
                        .orderByAsc(MaterialInstanceDO::getId));
        for (MaterialInstanceDO instance : placed) {
            MaterialInstanceTakeOutReqVO req = new MaterialInstanceTakeOutReqVO();
            req.setInstanceId(instance.getId());
            req.setRemark("删除槽位前自动下架：" + slot.getSlotCode());
            materialInstanceService.takeOut(req);
        }
        slotMapper.deleteById(id);
    }


    @Override
    public SlotDO getSlot(Long id) {
        return slotMapper.selectById(id);
    }

    @Override
    public PageResult<SlotDO> getSlotPage(SlotPageReqVO pageReqVO) {
        return slotMapper.selectPage(pageReqVO);
    }


    @Override
    public List<SlotDO> getSlotList(String zoneCode) {
        return slotMapper.selectListByZoneCode(zoneCode);
    }

    @Override
    public Integer generateSlotsByZone(String zoneCode) {
        // 1. 校验区域存在且为料架类型
        ZoneDO zone = zoneMapper.selectByZoneCode(zoneCode);
        if (zone == null) {
            throw exception(ZONE_NOT_EXISTS);
        }
        if (!"RACK".equals(zone.getZoneType())) {
            throw exception(SLOT_GENERATE_ZONE_NOT_RACK, zoneCode);
        }

        // 2. 解析货架尺寸（ext_data 的 rackRows/rackCols）
        int rackRows = 0;
        int rackCols = 0;
        if (StrUtil.isNotBlank(zone.getExtData())) {
            Map<String, Object> ext = JsonUtils.parseObject(zone.getExtData(), Map.class);
            rackRows = ext.get("rackRows") == null ? 0 : Integer.parseInt(ext.get("rackRows").toString());
            rackCols = ext.get("rackCols") == null ? 0 : Integer.parseInt(ext.get("rackCols").toString());
        }
        if (rackRows <= 0 || rackCols <= 0) {
            throw exception(SLOT_GENERATE_NO_LAYOUT, zoneCode);
        }

        // 3. 按 rowNo=1..rackRows、colNo=1..rackCols 批量生成槽位
        int count = 0;
        for (int row = 1; row <= rackRows; row++) {
            for (int col = 1; col <= rackCols; col++) {
                SlotDO slot = new SlotDO();
                slot.setSlotCode(zoneCode + "_R" + row + "C" + col);
                slot.setZoneCode(zoneCode);
                slot.setSlotType("STORAGE");
                slot.setStatus(0);
                slot.setSlotStatus(SlotStatusEnum.FREE.name());
                slot.setCapacity(1);
                slot.setUniqueBatch(false);
                slot.setOccupiedQty(0);
                slot.setVersion(0);
                // 坐标写入 ext_data
                Map<String, Object> ext = new HashMap<>();
                ext.put("rowNo", row);
                ext.put("colNo", col);
                slot.setExtData(JsonUtils.toJsonString(ext));
                slotMapper.insert(slot);
                count++;
            }
        }
        return count;
    }

    @Override
    public void updateSlotSuitableMaterials(List<Long> ids, String suitableMaterials) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        // 校验存在
        ids.forEach(this::validateSlotExists);
        // 仅更新适用物料字段（用 LambdaUpdateWrapper 显式 set，空值也可写库清空）
        slotMapper.update(null, new LambdaUpdateWrapper<SlotDO>()
                .in(SlotDO::getId, ids)
                .set(SlotDO::getSuitableMaterials, suitableMaterials));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void bindDedicatedInstance(Long id, Long instanceId) {
        SlotDO slot = slotMapper.selectByIdForUpdate(id);
        if (slot == null) {
            throw exception(SLOT_NOT_EXISTS);
        }
        // 解绑：只清两列。不碰 slot_status / occupied_qty，占用状态由实例侧驱动
        if (instanceId == null) {
            slotMapper.update(null, new LambdaUpdateWrapper<SlotDO>()
                    .eq(SlotDO::getId, id)
                    .set(SlotDO::getDedicatedInstanceId, null)
                    .set(SlotDO::getDedicatedInstanceCode, null));
            return;
        }
        // 容量必须为 1：一个位能放多个实例时，绑其中一个等于把其余位一起锁死，语义不成立
        if (slot.getCapacity() != null && slot.getCapacity() > 1) {
            throw exception(SLOT_DEDICATED_CAPACITY_LIMIT, slot.getSlotCode(), slot.getCapacity());
        }
        MaterialInstanceDO instance = materialInstanceMapper.selectById(instanceId);
        if (instance == null) {
            throw exception(MATERIAL_INSTANCE_NOT_EXISTS);
        }
        // 当前占用者必须是它自己。占着别人时先让管理员把别人移走——
        // 下架是有流水的业务动作，不该藏在绑定接口里顺手做掉
        List<MaterialInstanceDO> placed = materialInstanceMapper.selectList(
                new LambdaQueryWrapperX<MaterialInstanceDO>()
                        .eq(MaterialInstanceDO::getRootSlotId, id)
                        .orderByAsc(MaterialInstanceDO::getId));
        if (!placed.isEmpty() && !placed.get(0).getId().equals(instanceId)) {
            throw exception(SLOT_DEDICATED_OCCUPIED_BY_OTHER, slot.getSlotCode(), placed.get(0).getInstanceCode());
        }
        // 一个实例只预留一个位：否则「原取原放」的「原」会有两个答案
        SlotDO alreadyBound = slotMapper.selectByDedicatedInstanceId(instanceId);
        if (alreadyBound != null && !alreadyBound.getId().equals(id)) {
            throw exception(SLOT_DEDICATED_INSTANCE_DUPLICATE, instance.getInstanceCode(), alreadyBound.getSlotCode());
        }
        slotMapper.update(null, new LambdaUpdateWrapper<SlotDO>()
                .eq(SlotDO::getId, id)
                .set(SlotDO::getDedicatedInstanceId, instance.getId())
                .set(SlotDO::getDedicatedInstanceCode, instance.getInstanceCode()));
    }

    @VisibleForTesting
    void validateSlotExists(Long id) {
        if (slotMapper.selectById(id) == null) {
            throw exception(SLOT_NOT_EXISTS);
        }
    }


    @VisibleForTesting
    void validateSlotCodeUnique(Long id, String slotCode) {
        if (StrUtil.isBlank(slotCode)) {
            return;
        }
        SlotDO slot = slotMapper.selectBySlotCode(slotCode);
        if (slot == null) {
            return;
        }
        // 如果 id 为空，说明不用比较是否为相同 id 的记录
        if (id == null || !slot.getId().equals(id)) {
            throw exception(SLOT_CODE_DUPLICATE, slotCode);
        }
    }
}
