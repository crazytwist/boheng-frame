package cn.boheng.frame.module.transport.dal.mysql;

import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.module.transport.dal.dataobject.TransportStopDO;
import org.apache.ibatis.annotations.Mapper;

/** Transport 停靠点 Mapper。 */
@Mapper
public interface TransportStopMapper extends BaseMapperX<TransportStopDO> {
}
