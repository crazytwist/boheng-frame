package cn.boheng.frame.module.transport.dal.mysql;

import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.module.transport.dal.dataobject.TransportVehicleSlotDO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/** Transport 车载库位 Mapper。 */
@Mapper
public interface TransportVehicleSlotMapper extends BaseMapperX<TransportVehicleSlotDO> {

    /** 按车辆 ID 查询全部车载库位，按分配顺序排列。 */
    default List<TransportVehicleSlotDO> selectByVehicleId(Long vehicleId) {
        return selectList(new LambdaQueryWrapper<TransportVehicleSlotDO>()
                .eq(TransportVehicleSlotDO::getVehicleId, vehicleId)
                .orderByAsc(TransportVehicleSlotDO::getSortNo)
                .orderByAsc(TransportVehicleSlotDO::getId));
    }

    /** 按车辆 ID 集合批量查询车载库位。 */
    default List<TransportVehicleSlotDO> selectByVehicleIds(Collection<Long> vehicleIds) {
        return selectList(new LambdaQueryWrapper<TransportVehicleSlotDO>()
                .in(TransportVehicleSlotDO::getVehicleId, vehicleIds)
                .orderByAsc(TransportVehicleSlotDO::getSortNo)
                .orderByAsc(TransportVehicleSlotDO::getId));
    }

    /** 按运输单 ID 查询占用中的车载库位。 */
    default List<TransportVehicleSlotDO> selectByOccupiedOrderId(Long orderId) {
        return selectList(new LambdaQueryWrapper<TransportVehicleSlotDO>()
                .eq(TransportVehicleSlotDO::getOccupiedOrderId, orderId));
    }

    /** 校验同车同区同位号是否已存在。 */
    default TransportVehicleSlotDO selectByVehicleAndPos(Long vehicleId, String areaCode, String posCode) {
        return selectOne(new LambdaQueryWrapper<TransportVehicleSlotDO>()
                .eq(TransportVehicleSlotDO::getVehicleId, vehicleId)
                .eq(TransportVehicleSlotDO::getAreaCode, areaCode)
                .eq(TransportVehicleSlotDO::getPosCode, posCode));
    }
}
