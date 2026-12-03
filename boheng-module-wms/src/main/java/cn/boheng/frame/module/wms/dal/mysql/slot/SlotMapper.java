package cn.boheng.frame.module.wms.dal.mysql.slot;

import cn.boheng.frame.framework.common.pojo.PageParam;
import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.boheng.frame.module.wms.controller.admin.slot.vo.SlotPageReqVO;
import cn.boheng.frame.module.wms.dal.dataobject.slot.SlotDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * 槽位 Mapper
 *
 * @author yinan
 */
@Mapper
public interface SlotMapper extends BaseMapperX<SlotDO> {

    /** 锁定槽位，避免删除清空期间又有物料上架。须在事务中调用。 */
    default SlotDO selectByIdForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapperX<SlotDO>()
                .eq(SlotDO::getId, id).last("FOR UPDATE"));
    }

    /**
     * 查询区域内可作为运输中转位的空闲槽位。
     *
     * <p>必须排除「已预留但空着」的专属位：这类槽位 occupiedQty=0、slotStatus 仍是 FREE，
     * 只看这两个条件会把它当成通用空位派给别的实例，正好撞上原取原放的禁忌。</p>
     */
    default List<SlotDO> selectAvailableTransferSlots(String zoneCode, String slotType, Integer limit) {
        int size = (limit == null || limit <= 0) ? 1 : Math.min(limit, 200);
        PageParam pageParam = new PageParam();
        pageParam.setPageNo(1);
        pageParam.setPageSize(size);
        return selectPage(pageParam, new LambdaQueryWrapperX<SlotDO>()
                .eq(SlotDO::getZoneCode, zoneCode)
                .eq(SlotDO::getSlotType, slotType)
                .eq(SlotDO::getSlotStatus, "FREE")
                .eq(SlotDO::getStatus, 0)
                .isNull(SlotDO::getDedicatedInstanceId)
                .orderByAsc(SlotDO::getId)).getList();
    }

    /**
     * 按专属实例反查被预留的槽位。用于保证「一个实例只预留一个位」。
     */
    default SlotDO selectByDedicatedInstanceId(Long dedicatedInstanceId) {
        return selectOne(new LambdaQueryWrapperX<SlotDO>()
                .eq(SlotDO::getDedicatedInstanceId, dedicatedInstanceId)
                .last("LIMIT 1"));
    }

    default PageResult<SlotDO> selectPage(SlotPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<SlotDO>()
                .likeIfPresent(SlotDO::getSlotCode, reqVO.getSlotCode())
                .eqIfPresent(SlotDO::getZoneCode, reqVO.getZoneCode())
                .eqIfPresent(SlotDO::getSlotType, reqVO.getSlotType())
                .eqIfPresent(SlotDO::getStatus, reqVO.getStatus())
                .eqIfPresent(SlotDO::getSlotStatus, reqVO.getSlotStatus())
                .eqIfPresent(SlotDO::getDeviceCode, reqVO.getDeviceCode())
                .betweenIfPresent(SlotDO::getCreateTime, reqVO.getCreateTime())
                .orderByDesc(SlotDO::getId));
    }

    default SlotDO selectBySlotCode(String slotCode) {
        return selectOne(SlotDO::getSlotCode, slotCode);
    }

    /**
     * Flow 槽位只读查询（有界）。
     */
    default List<SlotDO> selectListForMaterialQuery(String zoneCode, String deviceCode, String slotType,
                                                    String slotStatus, Integer status, int limit) {
        return selectListForMaterialQuery(zoneCode, deviceCode, slotType, slotStatus, status, limit, false);
    }

    /**
     * Flow 槽位只读查询（有界），可选择排除专属位。
     *
     * <p>"数一下有多少可用位"这类预检必须传 {@code excludeDedicated = true}：
     * 已预留但空着的专属位 slotStatus 仍是 FREE，算进可用数会让预检通过、
     * 真到落位时被专属校验拒掉。"把槽位列出来给人看"则要传 false，不能藏。</p>
     */
    default List<SlotDO> selectListForMaterialQuery(String zoneCode, String deviceCode, String slotType,
                                                    String slotStatus, Integer status, int limit,
                                                    boolean excludeDedicated) {
        int size = Math.max(1, Math.min(limit, 200));
        return selectList(new LambdaQueryWrapperX<SlotDO>()
                .eqIfPresent(SlotDO::getZoneCode, zoneCode)
                .eqIfPresent(SlotDO::getDeviceCode, deviceCode)
                .eqIfPresent(SlotDO::getSlotType, slotType)
                .eqIfPresent(SlotDO::getSlotStatus, slotStatus)
                .eqIfPresent(SlotDO::getStatus, status)
                .isNull(excludeDedicated, SlotDO::getDedicatedInstanceId)
                .orderByAsc(SlotDO::getId)
                .last("LIMIT " + size));
    }

    default List<SlotDO> selectListByZoneCode(String zoneCode) {
        return selectList(new LambdaQueryWrapperX<SlotDO>()
                .eqIfPresent(SlotDO::getZoneCode, zoneCode)
                .orderByAsc(SlotDO::getId));
    }
}
