package cn.boheng.frame.module.transport.dal.mysql;

import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.module.transport.dal.dataobject.TransportItemDO;
import org.apache.ibatis.annotations.Mapper;

/** Transport 运输明细 Mapper。 */
@Mapper
public interface TransportItemMapper extends BaseMapperX<TransportItemDO> {
}
