package cn.boheng.frame.module.transport.dal.mysql;

import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehiclePageReqVO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportVehicleDO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/** Transport 运载车辆 Mapper。 */
@Mapper
public interface TransportVehicleMapper extends BaseMapperX<TransportVehicleDO> {

    /** 车辆分页查询。 */
    default PageResult<TransportVehicleDO> selectPage(TransportVehiclePageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<TransportVehicleDO>()
                .likeIfPresent(TransportVehicleDO::getVehicleCode, reqVO.getVehicleCode())
                .likeIfPresent(TransportVehicleDO::getVehicleName, reqVO.getVehicleName())
                .eqIfPresent(TransportVehicleDO::getRunState, reqVO.getRunState())
                .eqIfPresent(TransportVehicleDO::getEnabled, reqVO.getEnabled())
                .orderByDesc(TransportVehicleDO::getId));
    }

    /** 按车辆编码查询。 */
    default TransportVehicleDO selectByCode(String vehicleCode) {
        return selectOne(new LambdaQueryWrapper<TransportVehicleDO>()
                .eq(TransportVehicleDO::getVehicleCode, vehicleCode));
    }

    /** 查询所有已启用车辆，按电量降序、主键升序排列。 */
    default List<TransportVehicleDO> selectEnabledList() {
        return selectList(new LambdaQueryWrapper<TransportVehicleDO>()
                .eq(TransportVehicleDO::getEnabled, 1)
                .orderByDesc(TransportVehicleDO::getBatteryPct)
                .orderByAsc(TransportVehicleDO::getId));
    }
}
