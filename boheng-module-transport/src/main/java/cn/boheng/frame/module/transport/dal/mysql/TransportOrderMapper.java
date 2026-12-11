package cn.boheng.frame.module.transport.dal.mysql;

import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderPageReqVO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportOrderDO;
import org.apache.ibatis.annotations.Mapper;

/** Transport 运输单 Mapper。 */
@Mapper
public interface TransportOrderMapper extends BaseMapperX<TransportOrderDO> {

    /** 运输单分页，按创建时间倒序。 */
    default PageResult<TransportOrderDO> selectPage(TransportOrderPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<TransportOrderDO>()
                .likeIfPresent(TransportOrderDO::getOrderNo, reqVO.getOrderNo())
                .eqIfPresent(TransportOrderDO::getRouteCode, reqVO.getRouteCode())
                .eqIfPresent(TransportOrderDO::getStatus, reqVO.getStatus())
                .orderByDesc(TransportOrderDO::getId));
    }
}
