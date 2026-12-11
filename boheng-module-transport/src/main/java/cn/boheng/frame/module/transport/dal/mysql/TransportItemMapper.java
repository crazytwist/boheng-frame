package cn.boheng.frame.module.transport.dal.mysql;

import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.module.transport.dal.dataobject.TransportItemDO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/** Transport 运输明细 Mapper。 */
@Mapper
public interface TransportItemMapper extends BaseMapperX<TransportItemDO> {

    /** 按运输单批量查询明细，按装载顺序排列。 */
    default List<TransportItemDO> selectByOrderIds(Collection<Long> orderIds) {
        return selectList(new LambdaQueryWrapper<TransportItemDO>()
                .in(TransportItemDO::getOrderId, orderIds)
                .orderByAsc(TransportItemDO::getSequenceNo)
                .orderByAsc(TransportItemDO::getId));
    }
}
