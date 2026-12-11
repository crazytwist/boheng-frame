package cn.boheng.frame.module.transport.dal.mysql;

import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.module.transport.dal.dataobject.TransportOperationDO;
import org.apache.ibatis.annotations.Mapper;

/** Transport 动作台账 Mapper。 */
@Mapper
public interface TransportOperationMapper extends BaseMapperX<TransportOperationDO> {
}
