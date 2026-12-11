package cn.boheng.frame.module.transport.dal.mysql;

import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.module.transport.dal.dataobject.TransportLockRefDO;
import org.apache.ibatis.annotations.Mapper;

/** Transport 持锁清单 Mapper。 */
@Mapper
public interface TransportLockRefMapper extends BaseMapperX<TransportLockRefDO> {
}
