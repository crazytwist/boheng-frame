package cn.boheng.frame.module.transport.controller.admin.transport;

import cn.boheng.frame.framework.common.pojo.CommonResult;
import cn.boheng.frame.framework.tenant.core.aop.TenantIgnore;
import cn.boheng.frame.module.transport.service.TransportOrderDispatchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import lombok.Data;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static cn.boheng.frame.framework.common.pojo.CommonResult.success;

/** 仿真车回调。路径需与 labillion-sim 规则里的回调地址一致。 */
@Tag(name = "管理后台 - 仿真车回调")
@RestController
@RequestMapping("/transport/agv")
@Validated
public class TransportAgvCallbackController {

    @Resource
    private TransportOrderDispatchService dispatchService;

    @PostMapping("/task-state")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "仿真车任务状态回调")
    public CommonResult<Map<String, Object>> taskState(@RequestBody AgvTaskStateReq req) {
        dispatchService.onTaskState(req.getTaskId(), req.getRunState());
        return success(Map.of("code", 0, "message", "接口调用成功"));
    }

    @PostMapping("/wait-signal")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "仿真车等待放行回调")
    public CommonResult<Map<String, Object>> waitSignal(@RequestBody AgvWaitSignalReq req) {
        dispatchService.onWaitSignal(req.getTaskId(), req.getAgvStation());
        return success(Map.of("code", 0, "message", "接口调用成功"));
    }

    @PostMapping({"/state", "/station", "/slot-state"})
    @PermitAll
    @TenantIgnore
    @Operation(summary = "仿真车遥测回调")
    public CommonResult<Map<String, Object>> telemetry(@RequestBody(required = false) Map<String, Object> body) {
        return success(Map.of("code", 0, "message", "接口调用成功"));
    }

    /** taskState 回调体。 */
    @Data
    public static class AgvTaskStateReq {
        private String taskId;
        private String runState;
    }

    /** waitSignal 回调体。 */
    @Data
    public static class AgvWaitSignalReq {
        private String taskId;
        private String agvStation;
    }
}
