package cn.boheng.frame.module.transport.dal.mysql;

import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.module.transport.dal.dataobject.TransportEventDO;
import org.apache.ibatis.annotations.Mapper;

/** Transport 事件流水 Mapper。 */
@Mapper
public interface TransportEventMapper extends BaseMapperX<TransportEventDO> {
}
