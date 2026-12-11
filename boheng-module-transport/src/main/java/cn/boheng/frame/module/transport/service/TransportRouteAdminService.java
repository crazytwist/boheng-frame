package cn.boheng.frame.module.transport.service;

import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportRoutePageReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportRouteSaveReqVO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportRouteConfigDO;

import java.util.List;

/** 搬运路线配置维护。 */
public interface TransportRouteAdminService {

    /** 新增路线。 */
    Long createRoute(TransportRouteSaveReqVO reqVO);

    /** 修改路线。 */
    void updateRoute(TransportRouteSaveReqVO reqVO);

    /** 删除路线。 */
    void deleteRoute(Long id);

    /** 按主键查询。 */
    TransportRouteConfigDO getRoute(Long id);

    /** 分页查询。 */
    PageResult<TransportRouteConfigDO> getRoutePage(TransportRoutePageReqVO reqVO);

    /** 启用中的路线，供下单选择。 */
    List<TransportRouteConfigDO> listEnabledRoutes();
}
