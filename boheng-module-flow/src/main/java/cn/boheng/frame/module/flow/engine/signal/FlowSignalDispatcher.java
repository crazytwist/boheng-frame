package cn.boheng.frame.module.flow.engine.signal;

import cn.boheng.frame.framework.tenant.core.util.TenantUtils;
import cn.boheng.frame.module.device.api.DeviceCommandApi;
import cn.boheng.frame.module.device.api.dto.DeviceCommandResultDTO;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowExecutionDO;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowStepExecutionDO;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowStepSignalDO;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowExecutionMapper;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowStepExecutionMapper;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowStepSignalMapper;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowDeviceTaskDO;
import cn.boheng.frame.module.flow.engine.execution.FlowExecutionEngine;
import cn.boheng.frame.module.flow.service.task.FlowDeviceTaskService;
import cn.boheng.frame.module.flow.engine.type.StepOutcome;
import cn.boheng.frame.module.flow.engine.completion.CompletionContext;
import cn.boheng.frame.module.flow.engine.completion.CompletionEvaluator;
import cn.boheng.frame.module.flow.engine.completion.CompletionSpec;
import cn.boheng.frame.module.flow.engine.completion.CompletionTrigger;
import cn.boheng.frame.module.flow.engine.completion.CompletionVerdict;
import cn.boheng.frame.module.flow.engine.completion.StepEvent;
import cn.boheng.frame.module.flow.engine.completion.StepEventInbox;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import static cn.boheng.frame.module.device.enums.DeviceEnums.CommandStatusEnum;
import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.ExecutionStatus;
import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.SignalType;
import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.StepStatus;
import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.WaitingReason;

/**
 * 信号分发。人工确认、定时到点、子流程终态都从统一入口进来：
 * 先落收件箱（signal_id 幂等），再定位目标节点行并结算。
 * 引擎与信号之间只靠 signalId / executionId+nodeId+attempt 定位，没有对象引用。
 */
@Component
public class FlowSignalDispatcher {

    private static final Logger log = LoggerFactory.getLogger(FlowSignalDispatcher.class);

    /**
     * 信号收件箱
     */
    @Resource
    private FlowStepSignalMapper signalMapper;

    /**
     * 节点执行表
     */
    @Resource
    private FlowStepExecutionMapper stepExecutionMapper;

    /**
     * 运行表
     */
    @Resource
    private FlowExecutionMapper executionMapper;

    /**
     * 引擎。@Lazy 避免构造期循环依赖（引擎结算会触发推进，推进可能再收信号）
     */
    @Resource
    @Lazy
    private FlowExecutionEngine engine;

    /**
     * 设备异步任务服务
     */
    @Resource
    private FlowDeviceTaskService deviceTaskService;

    /**
     * 设备命令契约。用于查询完全异步下发命令的持久化终态
     */
    @Resource
    private DeviceCommandApi deviceCommandApi;

    /**
     * 节点级外部回调的令牌派生与校验
     */
    @Resource
    private FlowCallbackToken callbackToken;

    /**
     * 事件收件箱。设备回调先落事件，再判完成
     */
    @Resource
    private StepEventInbox stepEventInbox;

    /**
     * 完成判据求值器。信号分发器不自己判「算不算完」
     */
    @Resource
    private CompletionEvaluator completionEvaluator;

    /**
     * 人工确认信号。页面上确认 / 拒绝都走这里
     *
     * @param success true 确认放行，false 拒绝（节点按失败结算）
     * @return 信号是否被接受（节点不在等待人工时拒绝）
     */
    public boolean manualSignal(Long executionId, String nodeId, boolean success, String comment, String operator) {
        // 不能写死 iterationNo=0：循环体里的 manual.task 第 2 轮起就收不到确认了
        FlowStepExecutionDO row = stepExecutionMapper.selectWaitingByNode(executionId, nodeId);
        if (row == null || !StepStatus.WAITING.name().equals(row.getStatus())
                || !WaitingReason.MANUAL.name().equals(row.getWaitingFor())) {
            return false;
        }
        // 信号编号必须带轮次：每轮重来时 attempt 会回到 1，只带 attempt 会让
        // 第 2 轮的人工确认被当成第 1 轮的重复信号直接丢掉
        String signalId = signalKey("manual", executionId, nodeId, row.getIterationNo(), row.getAttempt());
        if (signalMapper.selectBySignalId(signalId) != null) {
            return false; // 重复确认
        }
        save(signalId, executionId, nodeId, row.getAttempt(), row.getIterationNo(),
                SignalType.MANUAL.name(), comment, success);
        FlowExecutionDO execution = executionMapper.selectById(executionId);
        if (execution != null && ExecutionStatus.RUNNING.name().equals(execution.getStatus())) {
            log.info("[flow] 信号结算 type=MANUAL node={} success={}", nodeId, success);
            engine.settle(row, success
                    ? StepOutcome.success("{\"confirmed\":true,\"comment\":\"" + safe(comment) + "\"}")
                    : StepOutcome.failed("人工拒绝: " + StrUtil.nullToEmpty(comment)));
        }
        return true;
    }

    /**
     * 外部业务系统回报入口。
     *
     * <p>回调方不带租户头，先忽略租户定位运行拿到 tenantId，再在租户上下文里结算；
     * 否则租户拦截器会给后续查询全部加上 tenant_id 条件而查不到行。</p>
     *
     * @return 信号是否被接受（运行不存在、令牌不对、节点已不在等待时拒绝）
     */
    public boolean externalCallback(Long executionId, String nodeId, Integer attempt, String token,
                                    boolean success, String resultJson, String errorMessage) {
        if (executionId == null || StrUtil.isBlank(nodeId)) {
            return false;
        }
        FlowExecutionDO execution = TenantUtils.executeIgnore(() -> executionMapper.selectById(executionId));
        if (execution == null || execution.getTenantId() == null) {
            return false;
        }
        return TenantUtils.execute(execution.getTenantId(),
                () -> externalCallbackSignal(executionId, nodeId, attempt, token, success, resultJson, errorMessage));
    }

    /**
     * 结算等待外部回调的节点。令牌绑定「执行 + 节点 + 尝试次数」，
     * 所以旧尝试的迟到回调会被挡下，不会误结算新一轮。
     */
    private boolean externalCallbackSignal(Long executionId, String nodeId, Integer attempt, String token,
                                           boolean success, String resultJson, String errorMessage) {
        FlowStepExecutionDO row = stepExecutionMapper.selectWaitingByNode(executionId, nodeId);
        if (row == null || !StepStatus.WAITING.name().equals(row.getStatus())
                || !WaitingReason.EXTERNAL_CONFIRMATION.name().equals(row.getWaitingFor())) {
            return false;
        }
        // attempt 显式给了就必须对上；不给也得用行上的值校验令牌
        if (attempt != null && !attempt.equals(row.getAttempt())) {
            log.warn("[flow][signal] 外部回调尝试次数不匹配: exe={} node={} expect={} got={}",
                    executionId, nodeId, row.getAttempt(), attempt);
            return false;
        }
        if (!callbackToken.matches(executionId, nodeId, row.getAttempt(), token)) {
            log.warn("[flow][signal] 外部回调令牌不匹配: exe={} node={}", executionId, nodeId);
            return false;
        }
        String signalId = "external_" + executionId + "_" + nodeId + "_" + row.getAttempt();
        if (signalMapper.selectBySignalId(signalId) != null) {
            return false; // 重复回调
        }
        FlowExecutionDO execution = executionMapper.selectById(executionId);
        if (execution == null || !ExecutionStatus.RUNNING.name().equals(execution.getStatus())) {
            return false;
        }
        log.info("[flow] 信号结算 type=EXTERNAL node={} success={}", nodeId, success);
        boolean settled = engine.settle(row, success
                ? StepOutcome.success(StrUtil.blankToDefault(resultJson, "{\"confirmed\":true}"))
                : StepOutcome.failed(StrUtil.blankToDefault(errorMessage, "外部系统回报失败")));
        if (!settled) {
            return false;
        }
        save(signalId, executionId, nodeId, row.getAttempt(), row.getIterationNo(),
                SignalType.EXTERNAL.name(), resultJson, success);
        return true;
    }

    /**
     * 外部回调超时。扫描器发现 EXTERNAL_CONFIRMATION 过期时调用，按失败结算。
     * 外部系统不回报就是没有结果，不能一直挂住整条流程。
     */
    public void externalCallbackTimeout(Long executionId, String nodeId, Integer attempt) {
        FlowStepExecutionDO row = stepExecutionMapper.selectWaitingByNode(executionId, nodeId);
        if (row == null || !StepStatus.WAITING.name().equals(row.getStatus())
                || !WaitingReason.EXTERNAL_CONFIRMATION.name().equals(row.getWaitingFor())) {
            return;
        }
        if (attempt != null && !attempt.equals(row.getAttempt())) {
            return;
        }
        String signalId = "external_timeout_" + executionId + "_" + nodeId + "_" + row.getAttempt();
        if (signalMapper.selectBySignalId(signalId) != null) {
            return;
        }
        FlowExecutionDO execution = executionMapper.selectById(executionId);
        if (execution == null || !ExecutionStatus.RUNNING.name().equals(execution.getStatus())) {
            return;
        }
        log.info("[flow] 信号结算 type=EXTERNAL_TIMEOUT node={}", nodeId);
        if (!engine.settle(row, StepOutcome.failed("等待外部系统回调超时"))) {
            return;
        }
        save(signalId, executionId, nodeId, row.getAttempt(), row.getIterationNo(),
                SignalType.EXTERNAL.name(), null, false);
    }

    /**
     * 子执行终态信号。直接回调引擎的汇合判定
     */
    public void dispatchChildSignal(FlowExecutionDO child, boolean success) {        String signalId = "child_" + child.getId();
        if (signalMapper.selectBySignalId(signalId) != null) {
            return;
        }
        save(signalId, child.getParentExecutionId(), child.getParentNodeId(), child.getParentAttempt(),
                0, SignalType.CHILD.name(), "{\"status\":\"" + child.getStatus() + "\"}", success);
        log.info("[flow] 信号结算 type=CHILD child={} parentNode={} success={}",
                child.getExecutionNo(), child.getParentNodeId(), success);
        engine.onChildFinished(child.getParentExecutionId(), child.getParentNodeId(),
                child.getParentAttempt(), child.getParentGroupIndex(), success);
    }

    /**
     * 定时到点信号。扫描器发现 TIMER 等待到期时调用
     */
    public void timerSignal(Long executionId, String nodeId, Integer attempt) {
        // 同上：循环体的 timer.wait 每轮都会重新等待，不能按固定轮次找行
        FlowStepExecutionDO row = stepExecutionMapper.selectWaitingByNode(executionId, nodeId);
        if (row == null || !StepStatus.WAITING.name().equals(row.getStatus())
                || !WaitingReason.TIMER.name().equals(row.getWaitingFor())) {
            return;
        }
        String signalId = signalKey("timer", executionId, nodeId, row.getIterationNo(), row.getAttempt());
        if (signalMapper.selectBySignalId(signalId) != null) {
            return;
        }
        save(signalId, executionId, nodeId, row.getAttempt(), row.getIterationNo(),
                SignalType.TIMER.name(), null, true);
        FlowExecutionDO execution = executionMapper.selectById(executionId);
        if (execution != null && ExecutionStatus.RUNNING.name().equals(execution.getStatus())) {
            log.info("[flow] 信号结算 type=TIMER node={}", nodeId);
            engine.settle(row, StepOutcome.success("{\"waited\":true}"));
        }
    }

    /**
     * 设备异步任务回报信号。机器端执行完调 complete 接口，这里落信号并结算节点。
     *
     * @param taskNo        机器端回报的任务号
     * @param callbackToken 认领时下发的回报令牌，校验通过才推进
     * @param success       执行成功 / 失败
     * @param resultJson    成功结果 JSON（写进节点输出）
     * @param errorMessage  失败说明
     * @return 信号是否被接受（任务不存在、令牌不匹配或节点已不在等待时拒绝）
     */
    public boolean deviceTaskSignal(String taskNo, String callbackToken, boolean success, String resultJson, String errorMessage) {
        FlowDeviceTaskDO task = deviceTaskService.selectByTaskNo(taskNo);
        if (task == null) {
            return false;
        }
        if (!deviceTaskService.matchesToken(task, callbackToken)) {
            log.warn("[flow][signal] 设备任务回报令牌不匹配: taskNo={}", taskNo);
            return false;
        }
        Long executionId = task.getExecutionId();
        String nodeId = task.getNodeId();
        Integer attempt = task.getAttempt();
        FlowStepExecutionDO row = stepExecutionMapper.selectWaitingByNode(executionId, nodeId);
        if (row == null || !StepStatus.WAITING.name().equals(row.getStatus())
                || !WaitingReason.DEVICE_CALLBACK.name().equals(row.getWaitingFor())
                || !attempt.equals(row.getAttempt())) {
            return false;
        }
        String signalId = signalKey("devicetask", executionId, nodeId, row.getIterationNo(), attempt);
        if (signalMapper.selectBySignalId(signalId) != null) {
            return false; // 重复回报
        }
        FlowExecutionDO execution = executionMapper.selectById(executionId);
        if (execution == null || !ExecutionStatus.RUNNING.name().equals(execution.getStatus())) {
            return false;
        }
        // 先抢任务行。抢不到说明超时或另一次回报已经收口，不能再结算，也不能占住信号号
        if (!deviceTaskService.finish(taskNo, success, resultJson, errorMessage)) {
            return false;
        }
        log.info("[flow] 信号结算 type=DEVICE taskNo={} node={} success={}", taskNo, nodeId, success);
        boolean settled = engine.settle(row, success
                ? StepOutcome.success(StrUtil.blankToDefault(resultJson, "{\"completed\":true}"))
                : StepOutcome.failed(StrUtil.blankToDefault(errorMessage, "设备任务失败")));
        if (!settled) {
            return false;
        }
        save(signalId, executionId, nodeId, attempt, row.getIterationNo(),
                SignalType.EXTERNAL.name(), resultJson, success);
        return true;
    }

    /**
     * 设备任务超时信号。扫描器发现 DEVICE_CALLBACK 到期时调用，按失败结算。
     */
    public void deviceTaskTimeout(Long executionId, String nodeId, Integer attempt) {
        FlowStepExecutionDO row = stepExecutionMapper.selectWaitingByNode(executionId, nodeId);
        if (row == null || !StepStatus.WAITING.name().equals(row.getStatus())
                || !WaitingReason.DEVICE_CALLBACK.name().equals(row.getWaitingFor())) {
            return;
        }
        String signalId = signalKey("devicetask_timeout", executionId, nodeId,
                row.getIterationNo(), row.getAttempt());
        if (signalMapper.selectBySignalId(signalId) != null) {
            return;
        }
        FlowExecutionDO execution = executionMapper.selectById(executionId);
        if (execution == null || !ExecutionStatus.RUNNING.name().equals(execution.getStatus())) {
            return;
        }
        if (!deviceTaskService.timeout(executionId, nodeId, row.getAttempt())) {
            return;
        }
        log.info("[flow] 信号结算 type=TIMEOUT node={}", nodeId);
        if (!engine.settle(row, StepOutcome.failed("设备任务超时"))) {
            return;
        }
        save(signalId, executionId, nodeId, row.getAttempt(), row.getIterationNo(),
                SignalType.EXTERNAL.name(), null, false);
    }

    /**
     * 子流程等待超时。计划中的子执行没有在截止前全部结束时，父节点按失败收口，不再等丢失的信号。
     *
     * @param row 等待子流程的步骤执行行
     */
    public void childTimeout(FlowStepExecutionDO row) {
        if (row == null || row.getId() == null) {
            return;
        }
        FlowStepExecutionDO fresh = stepExecutionMapper.selectById(row.getId());
        if (fresh == null || !StepStatus.WAITING.name().equals(fresh.getStatus())
                || !WaitingReason.CHILD.name().equals(fresh.getWaitingFor())) {
            return;
        }
        int iterationNo = fresh.getIterationNo() == null ? 0 : fresh.getIterationNo();
        int attempt = fresh.getAttempt() == null ? 1 : fresh.getAttempt();
        String signalId = signalKey("child_timeout", fresh.getExecutionId(), fresh.getNodeId(),
                iterationNo, attempt);
        if (signalMapper.selectBySignalId(signalId) != null) {
            return;
        }
        FlowExecutionDO execution = executionMapper.selectById(fresh.getExecutionId());
        if (execution == null || !ExecutionStatus.RUNNING.name().equals(execution.getStatus())) {
            return;
        }
        log.info("[flow] 信号结算 type=CHILD_TIMEOUT node={}", fresh.getNodeId());
        if (!engine.settle(fresh, StepOutcome.failed("子流程等待超时", false))) {
            return;
        }
        save(signalId, fresh.getExecutionId(), fresh.getNodeId(), fresh.getAttempt(), fresh.getIterationNo(),
                SignalType.EXTERNAL.name(), null, false);
    }

    /**
     * 检查异步设备命令是否进入终态，并据此结算等待中的 device.command 节点。
     *
     * <p>两步走，一步都不能省：</p>
     * <ol>
     *   <li><b>先落事实</b>：终态回调写进 {@code flow_step_event}，幂等键与信号编号同源；
     *       改造前这条事实只以 {@code flow_step_signal.payload} 的形式存在，
     *       中间回调则连流水都没有。</li>
     *   <li><b>再判结论</b>：交给 {@link CompletionEvaluator} 按节点声明的判据说「算不算完」。
     *       存量节点判据是 TERMINAL（收到终态即完成），与改造前行为等价。</li>
     * </ol>
     *
     * <p>该入口可重复调用：事件键、信号编号共同保证幂等，节点 CAS 兜住并发。</p>
     *
     * @param row 等待设备命令回调的步骤执行行
     */
    public void deviceCommandSignal(FlowStepExecutionDO row) {
        if (row == null || !StepStatus.WAITING.name().equals(row.getStatus())
                || !WaitingReason.DEVICE_COMMAND_CALLBACK.name().equals(row.getWaitingFor())) {
            return;
        }
        Long commandId;
        try {
            commandId = row.getCommandId() != null ? row.getCommandId() : Long.valueOf(row.getWaitRef());
        } catch (NumberFormatException ex) {
            log.warn("[flow][signal] 设备命令引用不合法: {}", row.getWaitRef());
            return;
        }
        DeviceCommandResultDTO result = deviceCommandApi.getResult(commandId);
        if (result == null || !terminalStatus(result.getStatus())) {
            return;
        }
        String signalId = "devicecommand_" + commandId;
        if (signalMapper.selectBySignalId(signalId) != null) {
            return;
        }
        FlowExecutionDO execution = executionMapper.selectById(row.getExecutionId());
        if (execution == null || !ExecutionStatus.RUNNING.name().equals(execution.getStatus())) {
            return;
        }
        boolean success = CommandStatusEnum.SUCCEEDED.getStatus().equals(result.getStatus());
        String payload = commandPayload(result, success);
        int iterationNo = row.getIterationNo() == null ? 0 : row.getIterationNo();
        int attempt = row.getAttempt() == null ? 1 : row.getAttempt();

        // ① 事实：终态回调落事件表。eventKey 复用信号编号，两条记录一眼能对上
        stepEventInbox.accept(StepEvent.ofDevice(row.getExecutionId(), row.getNodeId(),
                iterationNo, attempt, signalId, true, success, payload));

        // ② 结论：判据说算完才结算。事件表不参与「算不算完」，它只负责证明「收到过什么」
        CompletionSpec spec = specOf(row);
        CompletionVerdict verdict = completionEvaluator.evaluate(new CompletionContext(
                row.getExecutionId(), row.getNodeId(), iterationNo, attempt,
                stepEventInbox.listRound(row.getExecutionId(), row.getNodeId(), iterationNo, attempt),
                spec));
        if (!verdict.settled()) {
            log.info("[flow][signal] 设备命令回调未达判据，继续等待: node={} {}", row.getNodeId(), verdict.reason());
            return;
        }
        boolean settled = engine.settle(row, verdict.success()
                ? StepOutcome.success(payload)
                : StepOutcome.failed(StrUtil.blankToDefault(result.getErrorMessage(),
                        "设备命令结束：" + result.getStatus()), result.getRetryable()));
        if (!settled) {
            return;
        }
        save(signalId, row.getExecutionId(), row.getNodeId(), attempt, iterationNo,
                SignalType.EXTERNAL.name(), payload, verdict.success(), spec, verdict);
    }

    /** 设备命令完成事件入口；找不到流程节点时视为人工/独立设备命令。 */
    public void deviceCommandSignal(Long commandId) {
        if (commandId == null) return;
        deviceCommandSignal(stepExecutionMapper.selectWaitingByCommandId(commandId));
    }

    /**
     * 设备命令回报兜底超时：命令已被受理，但设备一直不回报结果。
     *
     * <p><b>这里只判不重发。</b>命令已经到设备手里了，重发等于让同一个物理动作执行两次
     * ——酶标仪重读一次板、机械臂重抓一次管，代价比「这单判失败」大得多。
     * 所以 {@code retryable=false}，用完尝试次数后走 DEAD / 补偿分支，
     * 让人工决定是补做一次还是接受这次作废。</p>
     *
     * <p>「设备还在跑，流程已经判失败」听起来别扭，但它是可接受的：
     * 迟到的回调仍然会落 {@code flow_step_event}，事实一条不丢、审计查得到，
     * 只是不再推进图。真正不可接受的是反过来——为了不误判而一直等，
     * 结果一条流程挂几天没人知道。</p>
     *
     * <p>收口前会再查一次命令状态：扫描读到超时、真正结算之间隔着几毫秒到几秒，
     * 这段时间里刚到终态的情况必须让位给正常结算，否则会把一次成功记成超时。</p>
     *
     * @param row 等待设备命令回调的步骤执行行；内部会重新读一次最新状态
     */
    public void deviceCommandTimeout(FlowStepExecutionDO row) {
        if (row == null || row.getId() == null) {
            return;
        }
        // 扫描时拿到的行可能已经被回调结算掉了，一律以库里的最新状态为准
        FlowStepExecutionDO fresh = stepExecutionMapper.selectById(row.getId());
        if (fresh == null || !StepStatus.WAITING.name().equals(fresh.getStatus())
                || !WaitingReason.DEVICE_COMMAND_CALLBACK.name().equals(fresh.getWaitingFor())) {
            return;
        }
        int iterationNo = fresh.getIterationNo() == null ? 0 : fresh.getIterationNo();
        int attempt = fresh.getAttempt() == null ? 1 : fresh.getAttempt();
        String signalId = signalKey("devicecommand_timeout", fresh.getExecutionId(), fresh.getNodeId(),
                iterationNo, attempt);
        // 信号编号带轮次和尝试：循环里第 2 轮、重试后第 2 次的超时是不同结论，不能互相顶掉。
        // 这是 deviceTaskTimeout 用 selectLatestAttempt(..., 0) 踩过的坑，这里不重犯。
        if (signalMapper.selectBySignalId(signalId) != null) {
            return;
        }
        FlowExecutionDO execution = executionMapper.selectById(fresh.getExecutionId());
        if (execution == null || !ExecutionStatus.RUNNING.name().equals(execution.getStatus())) {
            return;
        }
        // 命令在扫描之后、结算之前到终态：让正常结算路径处理，别记成超时
        DeviceCommandResultDTO result = fresh.getCommandId() == null
                ? null : deviceCommandApi.getResult(fresh.getCommandId());
        if (result != null && terminalStatus(result.getStatus())) {
            deviceCommandSignal(fresh);
            return;
        }
        String message = "设备命令回报超时：命令 "
                + StrUtil.blankToDefault(fresh.getCommandNo(), String.valueOf(fresh.getCommandId()))
                + " 已下发受理，但未在约定期限内回报结果";
        log.warn("[flow][signal] 设备命令回报超时 node={} iter={} attempt={} command={}",
                fresh.getNodeId(), iterationNo, attempt, fresh.getCommandId());
        // retryable=false：设备已经受理，重发就是重复执行物理动作
        if (!engine.settle(fresh, StepOutcome.failed(message, false))) {
            return;
        }
        save(signalId, fresh.getExecutionId(), fresh.getNodeId(), attempt, iterationNo,
                SignalType.EXTERNAL.name(), null, false);
    }

    /**
     * 非终态回调到达。设备还没干完，但「这一站到过了」这个事实必须留下来。
     *
     * <p>改造前这类回调在设备域就被丢掉了（回 200 让设备别重发，库里一无所有），
     * 所以「一条命令回调 5 次」在流程侧只看得见最后一次，前 4 次的报文、时间全丢。
     * 现在每次回调都是一条事件：进度可见、审计可查。</p>
     *
     * <p><b>这里不结算</b>，也不该结算：非终态事件不能当结论用。
     * 等终态回调到达时，{@link #deviceCommandSignal(FlowStepExecutionDO)} 会把本轮
     * <b>全部</b>事件一起交给判据——那时 COUNT / ALL_OF 这类判据才能数得准，
     * 也只在那时有资格说成功还是失败。</p>
     *
     * @param commandId 命令编号
     * @param body      回调原始报文，用于派生幂等键
     * @return true = 首次落库；false = 重复报文、报文为空，或没有流程节点在等这条命令
     */
    public boolean deviceCommandProgress(Long commandId, String body) {
        if (commandId == null || StrUtil.isBlank(body)) {
            return false;
        }
        FlowStepExecutionDO row = stepExecutionMapper.selectWaitingByCommandId(commandId);
        if (row == null || !StepStatus.WAITING.name().equals(row.getStatus())
                || !WaitingReason.DEVICE_COMMAND_CALLBACK.name().equals(row.getWaitingFor())) {
            // 独立设备命令（没人等）或节点已经结算：事件没有归属，不留
            return false;
        }
        String eventKey = "devicecommand_progress_" + digest(body);
        boolean first = stepEventInbox.accept(StepEvent.ofDevice(row.getExecutionId(), row.getNodeId(),
                row.getIterationNo() == null ? 0 : row.getIterationNo(),
                row.getAttempt() == null ? 1 : row.getAttempt(),
                eventKey, false, null, asJsonPayload(body)));
        if (first) {
            log.info("[flow][signal] 设备命令进度回调: node={} key={}", row.getNodeId(), eventKey);
        }
        return first;
    }

    /**
     * 节点声明的完成契约。
     *
     * <p>本期只有一个取值来源：存量节点统一按 TERMINAL 处理，语义与改造前完全一致。
     * S2 会从 {@code flow_node.type_config.completion} 读，读取点就压在这一个方法里——
     * 换实现只改这里，事件落库与求值链路不动。</p>
     */
    private CompletionSpec specOf(FlowStepExecutionDO row) {
        // row 目前不参与计算，保留入参是为了让 S2 的「按节点读配置」不改签名
        return CompletionSpec.terminal(CompletionTrigger.CALLBACK);
    }

    /**
     * 命令状态是否已到终态。ACQUIRED / SENT / WAITING 都是「还在路上」，其余一律按结束处理
     */
    private boolean terminalStatus(String status) {
        return !(CommandStatusEnum.ACQUIRED.getStatus().equals(status)
                || CommandStatusEnum.SENT.getStatus().equals(status)
                || CommandStatusEnum.WAITING.getStatus().equals(status));
    }

    /**
     * 设备命令的节点输出 JSON。字段顺序与改造前一致，保证既有流程的表达式引用不失效
     */
    private String commandPayload(DeviceCommandResultDTO result, boolean success) {
        Map<String, Object> output = new LinkedHashMap<>();
        // 解析结果先平铺，保持既有流程的字段引用不失效
        String resultJson = StrUtil.blankToDefault(result.getParsedOutputJson(), result.getOutputJson());
        if (StrUtil.isNotBlank(resultJson) && JSONUtil.isTypeJSONObject(resultJson)) {
            JSONObject parsed = JSONUtil.parseObj(resultJson);
            output.putAll(parsed);
            output.put("data", parsed);
        } else {
            output.put("body", resultJson);
            output.put("data", null);
        }
        // 规范字段最后写：流程只看这几个，不需要知道厂商的 ExecuteStatus / ResultCode
        output.put("success", success);
        output.put("errorType", result.getErrorType());
        output.put("retryable", result.getRetryable());
        output.put("raw", result.getOutputJson());
        output.put("commandId", result.getCommandId());
        output.put("commandNo", result.getCommandNo());
        output.put("status", result.getStatus());
        return JSONUtil.toJsonStr(output);
    }

    /**
     * 回调报文转成合法 JSON。{@code flow_step_event.payload} 是 json 列，
     * 直接塞 XML / 表单 / 纯文本会被 MySQL 拒掉（Invalid JSON text），事件就白记了。
     *
     * <p>能解析就原样存（保留顶层字段可查性），不能解析就包一层
     * {@code {"raw": "..."}}——宁可多一层，也不能丢报文。</p>
     */
    private String asJsonPayload(String body) {
        String trimmed = body.trim();
        // 只认对象和数组。不能只靠「解析不抛异常」判断：hutool 对
        // <status>moving</status> 这种纯文本也照吞不误，判出来的结果照样进不了 json 列
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            return JSONUtil.toJsonStr(Map.of("raw", body));
        }
        try {
            JSONUtil.parse(trimmed);
            return trimmed;
        } catch (RuntimeException ex) {
            return JSONUtil.toJsonStr(Map.of("raw", body));
        }
    }

    /**
     * 报文指纹。用于给「没有厂商事件号」的回调派生幂等键：同一报文重发认成同一条事件，
     * 报文一变就是新事件。取 SHA-256 前 16 位十六进制，够用且不撑爆 event_key 列
     */
    private String digest(String body) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(body.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", hash[i]));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            // JDK 一定带 SHA-256，走不到这里；兜底用长度 + 哈希码，至少保证同进程内稳定
            return Integer.toHexString(body.hashCode()) + "_" + body.length();
        }
    }

    /**
     * 信号编号。四段都必要：执行、节点、轮次、尝试。
     *
     * <p>少了轮次会出真问题——循环体每跑一轮，节点行的 attempt 都从 1 重新开始，
     * 只按「执行+节点+尝试」拼出来的编号在第 2 轮会和第 1 轮一模一样，
     * 于是第 2 轮的人工确认被当成重复信号丢掉，页面点十次也不动。</p>
     *
     * <p>编号只用于幂等去重，不做业务解析；格式变化只影响存量行，
     * 不影响任何判定逻辑。</p>
     */
    private static String signalKey(String prefix, Long executionId, String nodeId,
                                    Integer iterationNo, Integer attempt) {
        return prefix + "_" + executionId + "_" + nodeId
                + "_" + (iterationNo == null ? 0 : iterationNo)
                + "_" + (attempt == null ? 1 : attempt);
    }

    /**
     * 落一行收件箱。不带判定明细的老入口（人工、定时、子流程、设备任务用）；
     * 走判据求值的入口用下面那个重载，把「为什么算完」一起写进去
     */
    private void save(String signalId, Long executionId, String nodeId, Integer attempt,
                      Integer iterationNo, String signalType, String payload, Boolean success) {
        save(signalId, executionId, nodeId, attempt, iterationNo, signalType, payload, success, null, null);
    }

    /**
     * 落一行收件箱，并记下判定明细（rule / received / expected / missing / reason）。
     *
     * <p>这五列是「可解释」的载体：事后问「这个节点凭什么成功了」，
     * 答案必须能直接从库里读出来，而不是靠翻日志倒推。</p>
     */
    private void save(String signalId, Long executionId, String nodeId, Integer attempt,
                      Integer iterationNo, String signalType, String payload, Boolean success,
                      CompletionSpec spec, CompletionVerdict verdict) {
        FlowStepSignalDO signal = FlowStepSignalDO.builder()
                .signalId(signalId)
                .executionId(executionId)
                .nodeId(nodeId)
                .attempt(attempt)
                .iterationNo(iterationNo)
                .signalType(signalType)
                .rule(spec == null ? null : spec.rule().name())
                .received(verdict == null ? null : verdict.received())
                .expected(verdict == null ? null : verdict.expected())
                .missing(verdict == null || verdict.missing().isEmpty()
                        ? null : JSONUtil.toJsonStr(verdict.missing()))
                .reason(verdict == null ? null : verdict.reason())
                // payload 列是 json：人工备注、外部系统回的直接是一段文本，
                // 原样塞进去会被 MySQL 拒（Invalid JSON text），而异常被下面的 catch 吞掉，
                // 结果是「结算成功了、信号行没了」——静默丢审计。统一在落库前转一次
                .payload(payload == null ? null : asJsonPayload(payload))
                .success(success)
                .processStatus("APPLIED")
                .receivedAt(LocalDateTime.now())
                .processedAt(LocalDateTime.now())
                .build();
        try {
            signalMapper.insert(signal);
        } catch (DuplicateKeyException ex) {
            // 唯一键冲突 = 重复信号，幂等忽略
            log.info("[flow][signal] 重复信号忽略: {}", signalId);
        } catch (RuntimeException ex) {
            // 其他异常不能当成重复吞掉：以前一律打「重复信号忽略」，
            // 结果 payload 写不进 json 列这种真故障被伪装成了正常幂等
            log.error("[flow][signal] 信号落库失败: {} type={} err={}",
                    signalId, signalType, ex.getMessage(), ex);
        }
    }

    /**
     * 备注里的引号转义，防 JSON 注入
     */
    private String safe(String text) {
        return text == null ? "" : text.replace("\"", "'");
    }

}
