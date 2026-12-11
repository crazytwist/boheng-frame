package cn.boheng.frame.module.transport.controller.admin.transport;

import cn.boheng.frame.framework.common.pojo.CommonResult;
import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderBatchCreateReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderBatchCreateRespVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderCreateReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderPageReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderRespVO;
import cn.boheng.frame.framework.tenant.core.aop.TenantIgnore;
import cn.boheng.frame.module.transport.service.TransportOrderAdminService;
import cn.boheng.frame.module.transport.service.TransportOrderDispatchService;
import jakarta.annotation.security.PermitAll;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static cn.boheng.frame.framework.common.pojo.CommonResult.success;

/** 运输单下单与状态查询。 */
@Tag(name = "管理后台 - 运输单")
@RestController
@RequestMapping("/transport/order")
@Validated
public class TransportOrderController {

    @Resource
    private TransportOrderAdminService orderAdminService;
    @Resource
    private TransportOrderDispatchService dispatchService;

    @PostMapping("/create")
    @Operation(summary = "创建运输单")
    @PreAuthorize("@ss.hasPermission('transport:order:create')")
    public CommonResult<Long> create(@Valid @RequestBody TransportOrderCreateReqVO reqVO) {
        return success(orderAdminService.createOrder(reqVO));
    }

    @PostMapping("/create-batch")
    @Operation(summary = "批量创建运输单并按承载能力自动拆趟")
    @PreAuthorize("@ss.hasPermission('transport:order:create')")
    public CommonResult<TransportOrderBatchCreateRespVO> createBatch(@Valid @RequestBody TransportOrderBatchCreateReqVO reqVO) {
        return success(orderAdminService.createBatchOrders(reqVO));
    }

    @GetMapping("/page")
    @Operation(summary = "运输单分页")
    @PreAuthorize("@ss.hasPermission('transport:order:query')")
    public CommonResult<PageResult<TransportOrderRespVO>> page(@Valid TransportOrderPageReqVO reqVO) {
        return success(orderAdminService.getOrderPage(reqVO));
    }

    @PostMapping("/execute")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "执行已创建的运输单")
    public CommonResult<Boolean> execute(@RequestParam("id") Long id) {
        dispatchService.execute(id);
        return success(true);
    }

    @GetMapping("/get")
    @Operation(summary = "运输单详情")
    @PreAuthorize("@ss.hasPermission('transport:order:query')")
    public CommonResult<TransportOrderRespVO> get(@RequestParam("id") Long id) {
        return success(orderAdminService.getOrder(id));
    }
}
