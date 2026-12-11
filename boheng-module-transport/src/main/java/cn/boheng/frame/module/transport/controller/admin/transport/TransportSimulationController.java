package cn.boheng.frame.module.transport.controller.admin.transport;

import cn.boheng.frame.framework.common.pojo.CommonResult;
import cn.boheng.frame.framework.tenant.core.aop.TenantIgnore;
import cn.boheng.frame.module.transport.simulation.SimulatedCompoundAgvAdapter;
import cn.boheng.frame.module.transport.simulation.TransportSimulationDTOs.*;
import cn.boheng.frame.module.transport.simulation.TransportSimulationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static cn.boheng.frame.framework.common.pojo.CommonResult.success;

/**
 * Transport 仿真搬运调试入口（仅本地联调与链路/存储分析使用）。
 */
@Tag(name = "管理后台 - Transport 仿真搬运")
@RestController
@RequestMapping("/transport/simulation")
@Validated
public class TransportSimulationController {

    @Resource
    private TransportSimulationService simulationService;

    @Resource
    private SimulatedCompoundAgvAdapter agvAdapter;

    /** 下发一单仿真转运单：真实写 Transport 11 表 + 真实 WMS 槽位锁定与移库流水。 */
    @PostMapping("/run")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "执行仿真搬运（真实 WMS 槽位 + 仿真复合机器人）")
    public CommonResult<SimulationRunRespVO> runSimulation(@Valid @RequestBody SimulationRunReqVO req) {
        return success(simulationService.runSimulation(req));
    }

    /** 查看指定运输单在 11 张表中的完整落库明细。 */
    @GetMapping("/order/{orderId}")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "查询仿真运输单的 11 表完整落库明细")
    public CommonResult<OrderStorageSnapshotVO> getOrderStorage(@PathVariable("orderId") Long orderId) {
        return success(simulationService.getOrderStorageSnapshot(orderId));
    }

    /** 查看仿真复合机器人当前四维遥测快照（状态/电量/位置/车载库位）。 */
    @GetMapping("/robot/{robotCode}")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "查询仿真复合机器人当前四维快照")
    public CommonResult<SimulatedCompoundAgvAdapter.RobotSnapshot> getRobotSnapshot(
            @PathVariable("robotCode") String robotCode) {
        return success(agvAdapter.getOrInitSnapshot(robotCode));
    }
}
