package cn.boheng.frame.module.transport.dal.mysql;

import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.module.transport.dal.dataobject.TransportOrderDO;
import org.apache.ibatis.annotations.Mapper;

/** Transport 运输单 Mapper。 */
@Mapper
public interface TransportOrderMapper extends BaseMapperX<TransportOrderDO> {
}
