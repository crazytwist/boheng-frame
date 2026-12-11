package cn.boheng.frame.module.transport.dal.mysql;

import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.module.transport.dal.dataobject.TransportHandoverSessionDO;
import org.apache.ibatis.annotations.Mapper;

/** Transport 双边交接会话 Mapper。 */
@Mapper
public interface TransportHandoverSessionMapper extends BaseMapperX<TransportHandoverSessionDO> {
}
