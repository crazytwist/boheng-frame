package cn.boheng.frame.module.transport.controller.admin.transport;

import cn.boheng.frame.framework.common.pojo.CommonResult;
import cn.boheng.frame.framework.tenant.core.aop.TenantIgnore;
import cn.boheng.frame.module.transport.service.TransportOrderDispatchService;
import cn.boheng.frame.module.transport.service.TransportVehicleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import lombok.Data;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static cn.boheng.frame.framework.common.pojo.CommonResult.success;

/** AGV 回调入口：任务状态、等待信号以及整机状态/站点/车载库位遥测上报。 */
@Tag(name = "管理后台 - AGV 回调")
@RestController
@RequestMapping("/transport/agv")
@Validated
public class TransportAgvCallbackController {

    private static final String DEFAULT_VEHICLE_CODE = "AGV-SIM-01";

    @Resource
    private TransportOrderDispatchService dispatchService;
    @Resource
    private TransportVehicleService vehicleService;

    @PostMapping("/task-state")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "AGV 任务状态回调")
    public CommonResult<Map<String, Object>> taskState(@RequestBody AgvTaskStateReq req) {
        dispatchService.onTaskState(req.getTaskId(), req.getRunState());
        return success(Map.of("code", 0, "message", "接口调用成功"));
    }

    @PostMapping("/wait-signal")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "AGV 等待放行回调")
    public CommonResult<Map<String, Object>> waitSignal(@RequestBody AgvWaitSignalReq req) {
        dispatchService.onWaitSignal(req.getTaskId(), req.getAgvStation());
        return success(Map.of("code", 0, "message", "接口调用成功"));
    }

    @PostMapping("/state")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "AGV 整机状态与电量上报（默认车辆）")
    public CommonResult<Map<String, Object>> state(@RequestBody(required = false) Map<String, Object> body) {
        return handleState(null, body);
    }

    @PostMapping("/{vehicleCode}/state")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "AGV 整机状态与电量上报（按车辆编码）")
    public CommonResult<Map<String, Object>> stateByVehicle(@PathVariable("vehicleCode") String vehicleCode,
                                                            @RequestBody(required = false) Map<String, Object> body) {
        return handleState(vehicleCode, body);
    }

    @PostMapping("/station")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "AGV 实时位置上报（默认车辆）")
    public CommonResult<Map<String, Object>> station(@RequestBody(required = false) Map<String, Object> body) {
        return handleStation(null, body);
    }

    @PostMapping("/{vehicleCode}/station")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "AGV 实时位置上报（按车辆编码）")
    public CommonResult<Map<String, Object>> stationByVehicle(@PathVariable("vehicleCode") String vehicleCode,
                                                              @RequestBody(required = false) Map<String, Object> body) {
        return handleStation(vehicleCode, body);
    }

    @PostMapping("/slot-state")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "AGV 车载库位状态上报（默认车辆）")
    public CommonResult<Map<String, Object>> slotState(@RequestBody(required = false) Map<String, Object> body) {
        return handleSlotState(null, body);
    }

    @PostMapping("/{vehicleCode}/slot-state")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "AGV 车载库位状态上报（按车辆编码）")
    public CommonResult<Map<String, Object>> slotStateByVehicle(@PathVariable("vehicleCode") String vehicleCode,
                                                                @RequestBody(required = false) Map<String, Object> body) {
        return handleSlotState(vehicleCode, body);
    }

    private CommonResult<Map<String, Object>> handleState(String pathVehicleCode, Map<String, Object> body) {
        String vehicleCode = resolveVehicleCode(pathVehicleCode, body);
        Integer stateCode = toInt(body, "state");
        Integer battery = firstInt(body, "battery", "batteryPct", "power", "soc", "electric");
        vehicleService.onVehicleState(vehicleCode, stateCode, battery);
        return success(Map.of("code", 0, "message", "接口调用成功"));
    }

    private CommonResult<Map<String, Object>> handleStation(String pathVehicleCode, Map<String, Object> body) {
        String vehicleCode = resolveVehicleCode(pathVehicleCode, body);
        String station = toStr(body, "station");
        vehicleService.onVehicleStation(vehicleCode, station);
        return success(Map.of("code", 0, "message", "接口调用成功"));
    }

    private CommonResult<Map<String, Object>> handleSlotState(String pathVehicleCode, Map<String, Object> body) {
        String vehicleCode = resolveVehicleCode(pathVehicleCode, body);
        String slotState = toStr(body, "slotState");
        vehicleService.onVehicleSlotState(vehicleCode, slotState);
        return success(Map.of("code", 0, "message", "接口调用成功"));
    }

    private static String resolveVehicleCode(String pathVehicleCode, Map<String, Object> body) {
        if (pathVehicleCode != null && !pathVehicleCode.isBlank()) {
            return pathVehicleCode.trim();
        }
        String fromBody = toStr(body, "vehicleCode");
        if (fromBody != null && !fromBody.isBlank()) {
            return fromBody.trim();
        }
        String deviceId = toStr(body, "deviceId");
        if (deviceId != null && !deviceId.isBlank()) {
            return deviceId.trim();
        }
        return DEFAULT_VEHICLE_CODE;
    }

    private static String toStr(Map<String, Object> body, String key) {
        if (body == null || !body.containsKey(key) || body.get(key) == null) {
            return null;
        }
        return String.valueOf(body.get(key));
    }

    private static Integer toInt(Map<String, Object> body, String key) {
        String text = toStr(body, key);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(text.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Integer firstInt(Map<String, Object> body, String... keys) {
        for (String key : keys) {
            Integer val = toInt(body, key);
            if (val != null) {
                return val;
            }
        }
        return null;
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
