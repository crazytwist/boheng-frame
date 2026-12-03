package cn.boheng.frame.module.flow.engine.type.device;

import cn.boheng.frame.module.device.api.DeviceCommandApi;
import cn.boheng.frame.module.device.api.dto.DeviceCommandResultDTO;
import cn.boheng.frame.module.device.api.dto.DeviceCommandSendReqDTO;
import cn.boheng.frame.module.flow.enums.CompletionMode;
import cn.boheng.frame.module.flow.enums.FlowConstants;
import cn.boheng.frame.module.flow.enums.FlowTraceKeys;
import cn.boheng.frame.module.flow.enums.StepRole;
import cn.boheng.frame.module.flow.engine.type.StepExecutionContext;
import cn.boheng.frame.module.flow.engine.type.StepExecutor;
import cn.boheng.frame.module.flow.engine.type.StepOutcome;
import cn.boheng.frame.module.flow.engine.type.StepTypeDescriptor;
import cn.boheng.frame.module.flow.engine.type.config.DeviceCommandConfig;
import cn.boheng.frame.module.flow.service.definition.model.FlowIssue;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

import static cn.boheng.frame.module.device.enums.DeviceEnums.CommandStatusEnum;
import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.WaitingReason;

/**
 * device.command 调一次设备动作。只依赖设备契约 {@link DeviceCommandApi}，
 * 不反向依赖设备实现模块。回调动作下发并被设备受理后进入持久化等待，
 * 后台扫描命令终态后再由信号分发器结算流程节点。
 */
@Component
public class DeviceCommandStepType implements StepTypeDescriptor, StepExecutor {

    /**
     * 设备命令契约
     */
    private final DeviceCommandApi deviceCommandApi;

    public DeviceCommandStepType(DeviceCommandApi deviceCommandApi) {
        this.deviceCommandApi = deviceCommandApi;
    }

    @Override
    public String type() {
        return FlowConstants.STEP_DEVICE_COMMAND;
    }

    @Override
    public StepRole role() {
        return StepRole.ACTION;
    }

    @Override
    public CompletionMode completionMode() {
        return CompletionMode.CALLBACK;
    }

    @Override
    public Class<?> configType() {
        return DeviceCommandConfig.class;
    }

    /**
     * 回报兜底超时。节点没配就用类型默认值。
     *
     * <p>下发是同步的：{@code send} 里已经完成了 HTTP 往返，所以执行器返回 WAITING 时
     * 设备一定已经受理。从这里开始等的就是「设备把活干完」，量级和受理超时完全不同，
     * 必须单独取值（见 {@link StepTypeDescriptor#awaitTimeoutMs(Object)}）。</p>
     */
    @Override
    public long awaitTimeoutMs(Object config) {
        Long sec = config instanceof DeviceCommandConfig device ? device.getAwaitTimeoutSec() : null;
        if (sec == null) {
            return FlowConstants.DEFAULT_AWAIT_TIMEOUT_MS;
        }
        if (sec <= 0) {
            // 显式配 0 或负数：这条命令愿意一直等（如过夜孵育，人工隔天来收）
            return FlowConstants.NO_TIMEOUT_MS;
        }
        return Math.min(sec * 1000L, FlowConstants.MAX_AWAIT_TIMEOUT_MS);
    }

    @Override
    public void validate(Object config, String nodeId, List<FlowIssue> issues) {
        if (!(config instanceof DeviceCommandConfig device)) {
            issues.add(new FlowIssue(nodeId, "设备步骤缺少配置"));
            return;
        }
        if (StrUtil.isBlank(device.getDeviceCode())) {
            issues.add(new FlowIssue(nodeId, "设备步骤要选择设备"));
        }
        if (StrUtil.isBlank(device.getActionCode())) {
            issues.add(new FlowIssue(nodeId, "设备步骤要选择动作"));
        }
        // 设备在台账且动作启用需要查库，由 FlowGraphChecker 的 DeviceLookup 补齐
    }

    /**
     * 执行：下发命令。参数映射由 ParamResolver 解析进 params，
     * 这里按设备域要求序列化成 JSON 传过去
     */
    @Override
    public StepOutcome execute(StepExecutionContext ctx) {
        DeviceCommandConfig config = ctx.config();
        DeviceCommandSendReqDTO req = new DeviceCommandSendReqDTO();
        req.setDeviceCode(config.getDeviceCode());
        req.setActionCode(config.getActionCode());
        req.setParamsJson(ctx.getParams().isEmpty() ? null : JSONUtil.toJsonStr(ctx.getParams()));
        req.setTimeoutMs(ctx.getTimeoutMs());
        req.setSourceType(FlowConstants.SOURCE_TYPE_FLOW);
        req.setSourceRef(FlowTraceKeys.sourceRef(ctx.getExecutionId(), ctx.getNodeId(),
                ctx.getIterationNo(), ctx.getAttempt()));
        req.setAttempt(ctx.getAttempt());
        DeviceCommandResultDTO result = deviceCommandApi.send(req);
        if (result == null || !Boolean.TRUE.equals(result.getSuccess())) {
            String error = result == null ? "设备无响应" : result.getErrorMessage();
            // 设备域已按协议判定这次失败值不值得重试；没有结论时交给流程按默认处理
            return StepOutcome.failed(StrUtil.blankToDefault(error, "设备命令失败"),
                    result == null ? null : result.getRetryable());
        }
        if (CommandStatusEnum.WAITING.getStatus().equals(result.getStatus())) {
            return StepOutcome.waiting(WaitingReason.DEVICE_COMMAND_CALLBACK.name(), String.valueOf(result.getCommandId()),
                    result.getCommandId(), result.getCommandNo());
        }
        Map<String, Object> output = new java.util.LinkedHashMap<>();
        // 解析结果先平铺，保持既有流程的字段引用不失效；同时挂在 data 上供新流程取
        String resultJson = StrUtil.blankToDefault(result.getParsedOutputJson(), result.getOutputJson());
        if (StrUtil.isNotBlank(resultJson) && JSONUtil.isTypeJSONObject(resultJson)) {
            JSONObject parsed = JSONUtil.parseObj(resultJson);
            output.putAll(parsed);
            output.put("data", parsed);
        } else {
            output.put("body", resultJson);
            output.put("data", null);
        }
        // 规范字段最后写：流程只看这几个，不必解释厂商的 ExecuteStatus / ResultCode
        output.put("success", true);
        output.put("errorType", result.getErrorType());
        output.put("retryable", result.getRetryable());
        output.put("raw", result.getOutputJson());
        output.put("commandId", result.getCommandId());
        output.put("commandNo", result.getCommandNo());
        output.put("status", result.getStatus());
        return StepOutcome.success(JSONUtil.toJsonStr(output));
    }

}
