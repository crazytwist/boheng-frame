package cn.boheng.frame.module.transport.controller.admin.transport;

import cn.boheng.frame.framework.common.pojo.CommonResult;
import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.framework.common.util.object.BeanUtils;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportRoutePageReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportRouteRespVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportRouteSaveReqVO;
import cn.boheng.frame.module.transport.dal.dataobject.TransportRouteConfigDO;
import cn.boheng.frame.module.transport.service.TransportRouteAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static cn.boheng.frame.framework.common.pojo.CommonResult.success;

/** 搬运路线配置入口。 */
@Tag(name = "管理后台 - 搬运路线")
@RestController
@RequestMapping("/transport/route")
@Validated
public class TransportRouteController {

    @Resource
    private TransportRouteAdminService routeAdminService;

    @PostMapping("/create")
    @Operation(summary = "创建搬运路线")
    @PreAuthorize("@ss.hasPermission('transport:route:create')")
    public CommonResult<Long> create(@Valid @RequestBody TransportRouteSaveReqVO reqVO) {
        return success(routeAdminService.createRoute(reqVO));
    }

    @PutMapping("/update")
    @Operation(summary = "更新搬运路线")
    @PreAuthorize("@ss.hasPermission('transport:route:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody TransportRouteSaveReqVO reqVO) {
        routeAdminService.updateRoute(reqVO);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除搬运路线")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('transport:route:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) {
        routeAdminService.deleteRoute(id);
        return success(true);
    }

    @GetMapping("/get")
    @Operation(summary = "获得搬运路线")
    @PreAuthorize("@ss.hasPermission('transport:route:query')")
    public CommonResult<TransportRouteRespVO> get(@RequestParam("id") Long id) {
        TransportRouteConfigDO route = routeAdminService.getRoute(id);
        return success(BeanUtils.toBean(route, TransportRouteRespVO.class));
    }

    @GetMapping("/page")
    @Operation(summary = "搬运路线分页")
    @PreAuthorize("@ss.hasPermission('transport:route:query')")
    public CommonResult<PageResult<TransportRouteRespVO>> page(@Valid TransportRoutePageReqVO reqVO) {
        PageResult<TransportRouteConfigDO> page = routeAdminService.getRoutePage(reqVO);
        return success(BeanUtils.toBean(page, TransportRouteRespVO.class));
    }

    @GetMapping("/simple-list")
    @Operation(summary = "启用中的搬运路线")
    @PreAuthorize("@ss.hasPermission('transport:order:create')")
    public CommonResult<List<TransportRouteRespVO>> simpleList() {
        return success(BeanUtils.toBean(routeAdminService.listEnabledRoutes(), TransportRouteRespVO.class));
    }
}
