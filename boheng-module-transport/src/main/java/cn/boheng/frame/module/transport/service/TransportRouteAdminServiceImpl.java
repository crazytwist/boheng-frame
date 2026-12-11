package cn.boheng.frame.module.transport.service;

import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.framework.common.util.object.BeanUtils;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportRoutePageReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportRouteSaveReqVO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportRouteConfigDO;
import cn.boheng.frame.module.transport.dal.mysql.TransportRouteConfigMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.util.List;

import static cn.boheng.frame.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_PRESET_FLOW_KEY_REQUIRED;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_ROUTE_CODE_DUPLICATE;
import static cn.boheng.frame.module.transport.enums.ErrorCodeConstants.TRANSPORT_ROUTE_NOT_EXISTS;

/** 搬运路线配置维护实现。 */
@Service
@Validated
public class TransportRouteAdminServiceImpl implements TransportRouteAdminService {

    @Resource
    private TransportRouteConfigMapper routeConfigMapper;

    @Override
    public Long createRoute(TransportRouteSaveReqVO reqVO) {
        validateRouteCodeUnique(null, reqVO.getRouteCode());
        validatePresetFlow(reqVO);
        TransportRouteConfigDO route = BeanUtils.toBean(reqVO, TransportRouteConfigDO.class);
        fillDefaults(route);
        routeConfigMapper.insert(route);
        return route.getId();
    }

    @Override
    public void updateRoute(TransportRouteSaveReqVO reqVO) {
        validateExists(reqVO.getId());
        validateRouteCodeUnique(reqVO.getId(), reqVO.getRouteCode());
        validatePresetFlow(reqVO);
        TransportRouteConfigDO route = BeanUtils.toBean(reqVO, TransportRouteConfigDO.class);
        fillDefaults(route);
        routeConfigMapper.updateById(route);
    }

    @Override
    public void deleteRoute(Long id) {
        validateExists(id);
        routeConfigMapper.deleteById(id);
    }

    @Override
    public TransportRouteConfigDO getRoute(Long id) {
        return routeConfigMapper.selectById(id);
    }

    @Override
    public PageResult<TransportRouteConfigDO> getRoutePage(TransportRoutePageReqVO reqVO) {
        return routeConfigMapper.selectPage(reqVO);
    }

    @Override
    public List<TransportRouteConfigDO> listEnabledRoutes() {
        return routeConfigMapper.selectList(new LambdaQueryWrapper<TransportRouteConfigDO>()
                .eq(TransportRouteConfigDO::getEnabled, 1)
                .orderByDesc(TransportRouteConfigDO::getPriority)
                .orderByAsc(TransportRouteConfigDO::getRouteCode));
    }

    private void validateExists(Long id) {
        if (id == null || routeConfigMapper.selectById(id) == null) {
            throw exception(TRANSPORT_ROUTE_NOT_EXISTS);
        }
    }

    private void validateRouteCodeUnique(Long id, String routeCode) {
        TransportRouteConfigDO exists = routeConfigMapper.selectOne(TransportRouteConfigDO::getRouteCode, routeCode);
        if (exists == null) {
            return;
        }
        if (id == null || !exists.getId().equals(id)) {
            throw exception(TRANSPORT_ROUTE_CODE_DUPLICATE, routeCode);
        }
    }

    private void validatePresetFlow(TransportRouteSaveReqVO reqVO) {
        if ("PRESET_FLOW".equals(reqVO.getDispatchMode())
                && (reqVO.getPresetFlowKey() == null || reqVO.getPresetFlowKey().isBlank())) {
            throw exception(TRANSPORT_PRESET_FLOW_KEY_REQUIRED);
        }
    }

    private void fillDefaults(TransportRouteConfigDO route) {
        if (route.getDoorRequired() == null) {
            route.setDoorRequired(false);
        }
        if (route.getPriority() == null) {
            route.setPriority(0);
        }
        if (route.getAgvLoadCapacity() == null) {
            route.setAgvLoadCapacity(1);
        }
    }
}
