package cn.boheng.frame.module.flow.engine.execution;

import cn.boheng.frame.module.flow.service.error.FlowErrorRecordService;
import cn.boheng.frame.module.wms.api.SampleApi;
import cn.boheng.frame.module.flow.dal.dataobject.definition.FlowDefinitionDO;
import cn.boheng.frame.module.flow.dal.dataobject.definition.FlowNodeDO;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowBranchDecisionDO;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowExecutionDO;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowExecutionSampleDO;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowStepExecutionDO;
import cn.boheng.frame.module.flow.dal.dataobject.step.FlowStepDO;
import cn.boheng.frame.module.flow.dal.mysql.definition.FlowDefinitionMapper;
import cn.boheng.frame.module.flow.dal.mysql.definition.FlowNodeMapper;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowBranchDecisionMapper;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowExecutionMapper;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowExecutionSampleMapper;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowStepExecutionMapper;
import cn.boheng.frame.module.flow.dal.mysql.step.FlowStepMapper;
import cn.boheng.frame.module.flow.engine.execution.scheduler.BranchResolver;
import cn.boheng.frame.module.flow.engine.execution.scheduler.DagScheduler;
import cn.boheng.frame.module.flow.engine.expression.ExpressionEvaluator;
import cn.boheng.frame.module.flow.engine.signal.FlowSignalDispatcher;
import cn.boheng.frame.module.flow.engine.type.StepExecutionContext;
import cn.boheng.frame.module.flow.engine.type.StepExecutor;
import cn.boheng.frame.module.flow.engine.type.StepOutcome;
import cn.boheng.frame.module.flow.engine.type.StepTypeDescriptor;
import cn.boheng.frame.module.flow.engine.type.StepTypeRegistry;
import cn.boheng.frame.module.flow.enums.FlowConstants;
import cn.boheng.frame.module.flow.framework.log.FlowLogContextHolder;
import cn.boheng.frame.module.device.api.DeviceApi;
import cn.boheng.frame.module.device.api.dto.DeviceParamSetDTO;
import cn.boheng.frame.module.flow.engine.type.config.DeviceCommandConfig;
import cn.boheng.frame.module.flow.engine.type.config.DeviceTaskConfig;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.ExecutionStatus;
import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.StepStatus;
import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.SubflowDispatchMode;
import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.SubflowCompletionPolicy;
import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.TriggerType;
import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.WaitingReason;

/**
 * 流程执行引擎。一次运行的生命周期都在这里推进：
 * 启动（冻结图 + 初始化节点行）→ 就绪判定 → CAS 认领 → 分发执行 → 结算 → 再推进，
 * 直到全部节点终态后收尾。并行是就绪判定的天然结果，不需要 fork 节点；
 * 循环由引擎按迭代展开子图；子流程由引擎创建子执行并等 CHILD 信号汇合。
 *
 * <p>并发安全：节点认领用条件更新（PENDING → RUNNING），
 * 多线程同时推进同一运行时，只有一个能认领成功，其余空转返回。
 */
@Component
public class FlowExecutionEngine {

    private static final Logger log = LoggerFactory.getLogger(FlowExecutionEngine.class);

    /**
     * 运行表
     */
    @Resource
    private FlowExecutionMapper executionMapper;

    /**
     * 节点执行表
     */
    @Resource
    private FlowStepExecutionMapper stepExecutionMapper;

    /**
     * 流程版本表
     */
    @Resource
    private FlowDefinitionMapper definitionMapper;

    /**
     * 节点表
     */
    @Resource
    private FlowNodeMapper nodeMapper;

    /**
     * 步骤表
     */
    @Resource
    private FlowStepMapper stepMapper;

    /**
     * 分支决策表
     */
    @Resource
    private FlowBranchDecisionMapper branchDecisionMapper;

    /**
     * 类型注册表
     */
    @Resource
    private StepTypeRegistry typeRegistry;

    /**
     * 执行-样本关联表。启动时落 INPUT 绑定
     */
    @Resource
    private FlowExecutionSampleMapper executionSampleMapper;

    /**
     * 样本契约。有实现时先确认业务编号存在再绑定；单测未装该 Bean 时只按字符串落库
     */
    @Autowired(required = false)
    private SampleApi sampleApi;

    /**
     * 上下文
     */
    @Resource
    private ExecutionContextHolder contextHolder;

    /**
     * 表达式求值器
     */
    @Resource
    private ExpressionEvaluator evaluator;

    /**
     * 分支激活与裁剪
     */
    @Resource
    private BranchResolver branchResolver;

    /**
     * 异步执行器（设备等阻塞步骤）
     */
    @Resource
    private FlowExecutionWorker worker;

    /**
     * 信号服务（CHILD 信号的发送方）
     */
    @Resource
    private FlowSignalDispatcher signalDispatcher;

    /**
     * 设备域契约。用于在运行期解析设备节点选择的参数集
     */
    @Resource
    private DeviceApi deviceApi;

    /**
     * 统一错误记录（E-3）：FAILED/DEAD 结算后落库；可选以免单测未装该 Bean 时炸掉
     */
    @Resource
    private FlowErrorRecordService errorRecordService;


    // ==================== 启动 ====================

    /**
     * 启动一次运行：冻结定义、初始化全部节点行（迭代 0、尝试 1）、写启动入参，随即推进。
     *
     * @return 运行编号
     */
    public Long start(FlowDefinitionDO definition, String inputParamsJson,
                      String triggerType, String triggeredBy, String businessKey,
                      Long parentExecutionId, String parentNodeId, Integer parentAttempt, Integer parentGroupIndex) {
        PipelineGraph graph = freeze(definition);
        FlowExecutionDO execution = FlowExecutionDO.builder()
                .executionNo(FlowConstants.EXECUTION_NO_PREFIX + "_" + IdUtil.getSnowflakeNextIdStr())
                .pipelineKey(definition.getPipelineKey())
                .version(definition.getVersion())
                .definitionId(definition.getId())
                .checksum(definition.getChecksum())
                .status(ExecutionStatus.RUNNING.name())
                .triggerType(triggerType)
                .triggeredBy(triggeredBy)
                .businessKey(businessKey)
                .parentExecutionId(parentExecutionId)
                .parentNodeId(parentNodeId)
                .parentAttempt(parentAttempt)
                .parentGroupIndex(parentGroupIndex)
                .inputParams(inputParamsJson)
                .startedAt(LocalDateTime.now())
                .rowVersion(0)
                .build();
        executionMapper.insert(execution);
        // 执行维度进日志上下文：本次运行的所有日志都带 exe=executionNo 前缀
        FlowLogContextHolder.setExecutionNo(execution.getExecutionNo());
        log.info("[flow] 启动运行 pipeline={} v={} trigger={} exeId={}",
                definition.getPipelineKey(), definition.getVersion(), triggerType, execution.getId());
        try {
            // 启动入参进上下文：流程声明的默认入参打底，实际启动入参同名覆盖
            Map<String, Object> input = new LinkedHashMap<>();
            if (StrUtil.isNotBlank(definition.getInputParams())) {
                try {
                    JSONObject declared = JSONUtil.parseObj(definition.getInputParams());
                    // 参数注释（__comments__）只是给人看的说明，不进执行入参
                    declared.remove(FlowConstants.PARAM_COMMENTS_KEY);
                    declared.forEach(input::put);
                } catch (RuntimeException ex) {
                    log.debug("[flow] 流程入参声明非法，忽略: definition={}", definition.getId());
                }
            }
            if (StrUtil.isNotBlank(inputParamsJson)) {
                deepMerge(input, JSONUtil.parseObj(inputParamsJson));
            }
            contextHolder.saveInput(execution.getId(), input);
            contextHolder.saveSystem(execution.getId(), "executionNo", execution.getExecutionNo());
            contextHolder.saveSystem(execution.getId(), "executionId", execution.getId());
            contextHolder.saveSystem(execution.getId(), "businessKey", StrUtil.nullToEmpty(businessKey));
            // 入参带样本就绑一条 INPUT，让「样本 → 流程」可反查。绑定失败不阻断启动
            bindInputSample(execution.getId(), input);
            // 顶层节点（不在任何 loop body 内）建初始行；loop body 的行由 loop 驱动时展开
            Set<String> bodyNodes = collectLoopBodyNodes(graph);
            for (RuntimeNode node : graph.getNodes().values()) {
                if (bodyNodes.contains(node.getNodeId())) {
                    continue;
                }
                insertStepRow(execution.getId(), node, 0, 1, StepStatus.PENDING.name());
            }
            advance(execution.getId());
            return execution.getId();
        } finally {
            FlowLogContextHolder.clear();
        }
    }

    /**
     * 运行绑输入样本（role=INPUT）。
     *
     * <p>为什么非要有张表：{@code flow_execution.input_params} 是一段 JSON 文本，
     * 按样本反查「这个样本跑过哪些实验」只能全表 {@code LIKE}，既不能建索引也不能 join；
     * 权限按样本过滤更是无从下手。一行关联就是这些能力的地基。</p>
     *
     * <p>本期只做最小闭环：入参里有 {@code sampleId} 就记一条业务编号，没有就什么都不做。
     * 编号与 {@code SampleApi} 一致，是字符串条码，不是样本表主键。
     * 多输入、产出样本（role=OUTPUT）、以及「机器出一部分样本就先往下跑」的流式绑定
     * 都在扇出落地时补——那时 seq 才有排序意义。</p>
     *
     * <p>任何异常都只记日志：绑定是附加信息，不能因为它失败了让整条流程起不来。</p>
     */
    private void bindInputSample(Long executionId, Map<String, Object> input) {
        String sampleId = sampleCode(input.get(FlowConstants.PARAM_SAMPLE_ID));
        if (sampleId == null) {
            return;
        }
        try {
            if (sampleApi != null && sampleApi.getSample(sampleId) == null) {
                log.warn("[flow] 输入样本不存在，跳过绑定: exe={} sample={}", executionId, sampleId);
                return;
            }
            if (executionSampleMapper.selectByTriple(executionId, sampleId,
                    FlowExecutionSampleDO.ROLE_INPUT) != null) {
                return; // 重启/重放时已经绑过
            }
            executionSampleMapper.insert(FlowExecutionSampleDO.builder()
                    .executionId(executionId)
                    .sampleId(sampleId)
                    .role(FlowExecutionSampleDO.ROLE_INPUT)
                    // 单一投入不留顺序号：seq 是给「流式扇出的第 N 个产出」排序用的，
                    // 只有一个的时候写 0 会让「有没有顺序」这件事变得不可分辨
                    .boundAt(LocalDateTime.now())
                    .build());
        } catch (RuntimeException ex) {
            log.warn("[flow] 输入样本绑定失败，不阻断运行: exe={} sample={} err={}",
                    executionId, sampleId, ex.getMessage());
        }
    }

    /**
     * 入参里的样本业务编号。条码是字符串，不能转成 Long，否则 S001 这类编码会被静默丢掉。
     */
    static String sampleCode(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    /** 合并流程声明默认值与启动入参；嵌套对象递归合并，数组和标量按启动入参覆盖。 */    @SuppressWarnings("unchecked")
    private static void deepMerge(Map<String, Object> target, Map<String, Object> override) {
        override.forEach((key, value) -> {
            Object current = target.get(key);
            if (current instanceof Map<?, ?> currentMap && value instanceof Map<?, ?> valueMap) {
                Map<String, Object> merged = new LinkedHashMap<>();
                currentMap.forEach((k, v) -> merged.put(String.valueOf(k), v));
                Map<String, Object> incoming = new LinkedHashMap<>();
                valueMap.forEach((k, v) -> incoming.put(String.valueOf(k), v));
                deepMerge(merged, incoming);
                target.put(key, merged);
            } else {
                target.put(key, value);
            }
        });
    }

    /**
     * 取消：未开始的节点全部 CANCELLED，运行标 CANCELLED。
     * 正在执行的设备命令由设备域收口，节点行等它返回后按终态落库。
     */
    public void cancel(Long executionId) {
        FlowExecutionDO execution = executionMapper.selectById(executionId);
        if (execution == null || !ExecutionStatus.RUNNING.name().equals(execution.getStatus())) {
            return;
        }
        List<FlowStepExecutionDO> rows = stepExecutionMapper.selectByExecutionId(executionId);
        for (FlowStepExecutionDO row : rows) {
            if (StepStatus.PENDING.name().equals(row.getStatus())) {
                row.setStatus(StepStatus.CANCELLED.name());
                row.setFinishedAt(LocalDateTime.now());
                stepExecutionMapper.updateById(row);
            }
        }
        finalizeExecution(executionId, ExecutionStatus.CANCELLED.name(), null, null);
    }

    // ==================== 推进 ====================

    /**
     * 推进一轮：就绪判定 → 认领 → 分发 → 循环收口检查 → 终态检查。
     * 幂等，可被任何事件（节点完成 / 信号 / 启动）反复触发。
     */
    public void advance(Long executionId) {
        FlowExecutionDO execution = executionMapper.selectById(executionId);
        if (execution == null || !ExecutionStatus.RUNNING.name().equals(execution.getStatus())) {
            return;
        }
        // 重绑执行维度：advance 会被信号/工作线程反复触发，确保日志始终指向本条运行
        FlowLogContextHolder.setExecutionNo(execution.getExecutionNo());
        if (stopIfChecksumDrifted(execution)) {
            return;
        }
        PipelineGraph graph = loadGraph(execution);
        List<FlowStepExecutionDO> rows = stepExecutionMapper.selectByExecutionId(executionId);
        Map<String, FlowStepExecutionDO> latest = latestByNode(rows);
        DagScheduler.Decision decision = DagScheduler.decide(graph, latest);
        // 前置判失败：按 join_failure_policy 裁剪或置 DEAD
        decision.skipByFailure().forEach((nodeId, reason) -> {
            FlowStepExecutionDO row = latest.get(nodeId);
            if (row == null) {
                return;
            }
            RuntimeNode node = graph.node(nodeId);
            boolean skip = node != null && DagScheduler.shouldSkip(StrUtil.blankToDefault(
                    node.getJoinFailurePolicy(), FlowConstants.DEFAULT_JOIN_FAILURE_POLICY));
            row.setStatus((skip ? StepStatus.SKIPPED : StepStatus.DEAD).name());
            row.setSkipReason(skip ? reason : null);
            row.setErrorCode(skip ? null : "FLOW_JOIN_FAILED");
            row.setErrorMessage(skip ? null : "前置未按汇合策略满足");
            row.setFinishedAt(LocalDateTime.now());
            stepExecutionMapper.updateById(row);
        });
        // 认领并分发就绪节点
        for (String nodeId : decision.readyNodeIds()) {
            FlowStepExecutionDO row = stepExecutionMapper.selectLatestAttempt(executionId, nodeId,
                    latest.get(nodeId).getIterationNo());
            if (row == null || !claim(row)) {
                continue;
            }
            dispatch(graph, execution, row);
        }
        // 循环收口：body 全部终态的 loop 求值是否再来一轮
        driveLoops(graph, execution, latest);
        // 循环驱动可能刚创建了下一轮 PENDING 行；立即再认领一次并分发
        List<FlowStepExecutionDO> refreshed = stepExecutionMapper.selectByExecutionId(executionId);
        Map<String, FlowStepExecutionDO> latestAfterLoop = latestByNode(refreshed);
        DagScheduler.Decision loopDecision = DagScheduler.decide(graph, latestAfterLoop);
        for (String nodeId : loopDecision.readyNodeIds()) {
            FlowStepExecutionDO latestRow = latestAfterLoop.get(nodeId);
            if (latestRow == null) {
                continue;
            }
            FlowStepExecutionDO claimRow = stepExecutionMapper.selectLatestAttempt(executionId, nodeId,
                    latestRow.getIterationNo());
            if (claimRow == null || !claim(claimRow)) {
                continue;
            }
            dispatch(graph, execution, claimRow);
        }
        // 终态检查
        checkFinish(executionId, graph);
    }

    /**
     * CAS 认领：PENDING → RUNNING，只有一个线程能成功
     */
    private boolean claim(FlowStepExecutionDO row) {
        LocalDateTime startedAt = LocalDateTime.now();
        FlowStepExecutionDO patch = new FlowStepExecutionDO();
        patch.setStatus(StepStatus.RUNNING.name());
        patch.setStartedAt(startedAt);
        boolean won = stepExecutionMapper.update(patch,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<FlowStepExecutionDO>()
                        .eq(FlowStepExecutionDO::getId, row.getId())
                        .eq(FlowStepExecutionDO::getStatus, StepStatus.PENDING.name())) == 1;
        if (won) {
            // 内存状态要和库一致，后面的 settle 靠它做 WHERE status=RUNNING
            row.setStatus(StepStatus.RUNNING.name());
            row.setStartedAt(startedAt);
        }
        return won;
    }

    /**
     * 分发一个已认领的节点。设备等阻塞类型交给 Worker；轻量类型当场执行
     */
    private void dispatch(PipelineGraph graph, FlowExecutionDO execution, FlowStepExecutionDO row) {
        RuntimeNode node = graph.node(row.getNodeId());
        // 节点维度进日志上下文：本节点执行期间的日志都带 node=nodeId
        FlowLogContextHolder.setNodeId(row.getNodeId());
        if (node == null) {
            settle(row, StepOutcome.failed("节点不在图里"));
            return;
        }
        log.info("[flow] 节点开始 node={} type={} iter={} attempt={}",
                row.getNodeId(), node.getStepType(), row.getIterationNo(), row.getAttempt());
        if (FlowConstants.STEP_LOOP.equals(node.getStepType())) {
            driveLoopBegin(graph, execution, node, row);
            return;
        }
        if (FlowConstants.STEP_SUBFLOW.equals(node.getStepType())) {
            driveSubflow(graph, execution, node, row);
            return;
        }
        if (FlowConstants.STEP_DEVICE_COMMAND.equals(node.getStepType())) {
            worker.submitDeviceStep(graph, execution, row, node);
            return;
        }
        // 轻量类型（route/script/bean/manual/timer/notification）当场执行
        StepOutcome outcome = executeStep(graph, execution, row, node);
        settle(row, outcome);
    }

    /**
     * 执行一个轻量节点：解析参数 → 取执行器 → 执行
     */
    public StepOutcome executeStep(PipelineGraph graph, FlowExecutionDO execution,
                                   FlowStepExecutionDO row, RuntimeNode node) {
        Map<String, Object> env = contextHolder.loadEnv(execution.getId());
        StepExecutor executor = typeRegistry.getExecutor(node.getStepType());
        if (executor == null) {
            return StepOutcome.failed("类型没有执行器: " + node.getStepType());
        }
        Object config = typeRegistry.parseConfig(node.getStepType(), node.getTypeConfig());
        Map<String, Object> paramSetParams;
        try {
            paramSetParams = resolveParamSetParams(config);
        } catch (IllegalArgumentException ex) {
            return StepOutcome.failed(ex.getMessage());
        }
        Map<String, Object> params = contextHolder.resolveParams(node, env, paramSetParams);
        long timeoutMs = effectiveTimeout(graph, node);
        row.setInputSnapshot(params.isEmpty() ? null : JSONUtil.toJsonStr(params));
        return executor.execute(new StepExecutionContext(execution.getId(), row.getNodeId(),
                row.getAttempt(), row.getIterationNo(), params, config, timeoutMs));
    }

    /**
     * 读取设备节点绑定的参数集。未选择参数集时返回空；选择后必须通过设备域的可执行校验。
     */
    private Map<String, Object> resolveParamSetParams(Object config) {
        String deviceCode;
        String actionCode;
        Long paramSetId;
        if (config instanceof DeviceCommandConfig device) {
            deviceCode = device.getDeviceCode();
            actionCode = device.getActionCode();
            paramSetId = device.getParamSetId();
        } else if (config instanceof DeviceTaskConfig device) {
            deviceCode = device.getDeviceCode();
            actionCode = device.getActionCode();
            paramSetId = device.getParamSetId();
        } else {
            return Map.of();
        }
        if (paramSetId == null) {
            return Map.of();
        }
        DeviceParamSetDTO paramSet = deviceApi.getUsableParamSet(paramSetId, deviceCode, actionCode);
        if (paramSet == null) {
            throw new IllegalArgumentException("绑定的参数集不可用：请确认参数集已启用、已验证且与设备动作匹配");
        }
        if (StrUtil.isBlank(paramSet.getParamsJson()) || !JSONUtil.isTypeJSONObject(paramSet.getParamsJson())) {
            throw new IllegalArgumentException("绑定的参数集内容不是合法 JSON 对象: " + paramSet.getParamSetCode());
        }
        return new LinkedHashMap<>(JSONUtil.parseObj(paramSet.getParamsJson()));
    }

    // ==================== 结算 ====================

    /**
     * 结算一个节点：SUCCESS 写输出进上下文；FAILED 判重试；WAITING 落等待信息；
     * BRANCH 落分支决策并激活/裁剪。结算完触发下一轮推进。
     */
    public boolean settle(FlowStepExecutionDO row, StepOutcome outcome) {
        FlowExecutionDO execution = executionMapper.selectById(row.getExecutionId());
        if (execution == null) {
            return false;
        }
        // 只从 RUNNING / WAITING 收口。成功回报和超时同时进来时，后到的一方改不到行
        String fromStatus = row.getStatus();
        if (!StepStatus.RUNNING.name().equals(fromStatus) && !StepStatus.WAITING.name().equals(fromStatus)) {
            log.info("[flow] 结算跳过，步骤不在可结算状态 node={} status={}", row.getNodeId(), fromStatus);
            return false;
        }
        // 信号驱动的 settle 可能不在 dispatch 调用栈里，这里补绑节点维度
        FlowLogContextHolder.setNodeId(row.getNodeId());
        PipelineGraph graph = loadGraph(execution);
        RuntimeNode node = graph.node(row.getNodeId());
        // 完成断言：判定统一收在流程侧。执行器只报「命令发生了什么」，
        // 「这一次算不算完成」由节点上的 completeWhen 决定，不成立按失败结算，复用重试与失败策略。
        if (outcome.getKind() == StepOutcome.Kind.SUCCESS) {
            String rejected = evaluateCompleteWhen(node, row, outcome);
            if (rejected != null) {
                // 断言不成立时保留产出，事后能回答「当时到底返回了什么」
                row.setOutputData(outcome.getOutputJson());
                outcome = StepOutcome.failed(rejected);
            }
        }
        switch (outcome.getKind()) {
            case SUCCESS -> {
                row.setStatus(StepStatus.SUCCESS.name());
                row.setOutputData(outcome.getOutputJson());
                row.setFinishedAt(LocalDateTime.now());
                if (!casStep(row, fromStatus)) {
                    return false;
                }
                contextHolder.saveNodeOutput(row.getExecutionId(), row.getNodeId(),
                        row.getIterationNo(), outcome.getOutputJson(),
                        node == null ? null : node.getOutputMapping());
                log.info("[flow] 节点完成 node={} iter={} attempt={}",
                        row.getNodeId(), row.getIterationNo(), row.getAttempt());
            }
            case FAILED -> {
                int maxAttempts = effectiveMaxAttempts(graph, node, row);
                // 三重条件：还有次数、节点类型允许重试、这次失败确实值得重试（设备域给的事实）
                if (row.getAttempt() < maxAttempts && isRetryable(node) && outcome.isRetryable()) {
                    row.setStatus(StepStatus.FAILED.name());
                    row.setErrorMessage(outcome.getErrorMessage());
                    row.setFinishedAt(LocalDateTime.now());
                    if (!casStep(row, fromStatus)) {
                        return false;
                    }
                    recordStepError(row, outcome.getErrorMessage(), true);
                    insertStepRow(row.getExecutionId(), node, row.getIterationNo(), row.getAttempt() + 1,
                            StepStatus.PENDING.name());
                    log.info("[flow] 节点失败将重试 node={} iter={} attempt={} err={}",
                            row.getNodeId(), row.getIterationNo(), row.getAttempt(),
                            StrUtil.nullToEmpty(outcome.getErrorMessage()));
                } else {
                    row.setStatus(StepStatus.DEAD.name());
                    row.setErrorMessage(outcome.getErrorMessage());
                    row.setFinishedAt(LocalDateTime.now());
                    if (!casStep(row, fromStatus)) {
                        return false;
                    }
                    recordStepError(row, outcome.getErrorMessage(), false);
                    if (node == null || !FlowConstants.FAIL_SKIP.equals(StrUtil.nullToEmpty(node.runFailureStrategy()))) {
                        // FAIL_FAST：整条运行失败，未开始的节点全部取消
                        failExecution(row.getExecutionId(), "FLOW_STEP_DEAD",
                                "节点【" + row.getNodeId() + "】失败且次数用尽: "
                                        + StrUtil.nullToEmpty(outcome.getErrorMessage()));
                        return true;
                    }
                    log.error("[flow] 节点失败 node={} iter={} attempt={} err={}",
                            row.getNodeId(), row.getIterationNo(), row.getAttempt(),
                            StrUtil.nullToEmpty(outcome.getErrorMessage()));
                }
            }
            case WAITING -> {
                row.setStatus(StepStatus.WAITING.name());
                row.setWaitingFor(outcome.getWaitingFor());
                row.setWaitRef(outcome.getWaitRef());
                row.setCommandId(outcome.getCommandId());
                row.setCommandNo(outcome.getCommandNo());
                row.setDeadlineAt(deadlineOf(outcome, graph, node));
                // 等待类节点也可能有要交出去的东西（如外部回调地址），落在 output_data 上
                if (StrUtil.isNotBlank(outcome.getOutputJson())) {
                    row.setOutputData(outcome.getOutputJson());
                }
                if (!casStep(row, fromStatus)) {
                    return false;
                }
                // 进入等待就写上下文：上游可能已经在跑、需要在等待期间就把地址转发给对方
                if (StrUtil.isNotBlank(outcome.getOutputJson())) {
                    contextHolder.saveNodeOutput(row.getExecutionId(), row.getNodeId(),
                            row.getIterationNo(), outcome.getOutputJson(),
                            node == null ? null : node.getOutputMapping());
                }
                log.info("[flow] 节点等待 node={} waitingFor={}",
                        row.getNodeId(), outcome.getWaitingFor());
            }
            case BRANCH -> {
                row.setStatus(StepStatus.SUCCESS.name());
                row.setSelectedBranch(outcome.getBranchKey());
                row.setOutputData(outcome.getOutputJson());
                row.setFinishedAt(LocalDateTime.now());
                if (!casStep(row, fromStatus)) {
                    return false;
                }
                recordDecision(graph, node, row, outcome.getBranchKey());
                branchResolver.apply(graph, node, outcome.getBranchKey(), row.getIterationNo(), row);
                // 分支带产出时（如校验不通过原因），写进上下文供该出口下游读取
                if (StrUtil.isNotBlank(outcome.getOutputJson())) {
                    contextHolder.saveNodeOutput(row.getExecutionId(), row.getNodeId(),
                            row.getIterationNo(), outcome.getOutputJson(),
                            node == null ? null : node.getOutputMapping());
                }
                log.info("[flow] 节点分支 node={} branch={}",
                        row.getNodeId(), outcome.getBranchKey());
            }
            default -> {
            }
        }
        advance(row.getExecutionId());
        return true;
    }

    /**
     * 求值节点的完成断言。返回 null 表示通过（或没配断言），否则返回失败原因。
     *
     * <p>作用域是本节点：{@code output.*} 是本次产出，{@code params.*} 是本次入参，
     * 上游用 {@code node.<nodeId>.*}，启动入参用 {@code input.*}。
     * 求值异常按不通过处理——变量名写错不该被当成成功放行。</p>
     */
    private String evaluateCompleteWhen(RuntimeNode node, FlowStepExecutionDO row, StepOutcome outcome) {
        if (node == null) {
            return null;
        }
        String expression = node.runCompleteWhen();
        if (StrUtil.isBlank(expression)) {
            return null;
        }
        Map<String, Object> env = new HashMap<>(contextHolder.loadEnv(row.getExecutionId()));
        env.put("output", parseOutput(outcome.getOutputJson()));
        if (StrUtil.isNotBlank(row.getInputSnapshot())) {
            try {
                env.put("params", JSONUtil.parseObj(row.getInputSnapshot()));
            } catch (RuntimeException ex) {
                log.debug("[flow] 入参快照不是合法 JSON，断言不带 params: node={}", row.getNodeId());
            }
        }
        try {
            if (evaluator.evalBool(expression, env)) {
                return null;
            }
            return StrUtil.maxLength("完成断言不成立：" + expression, 480);
        } catch (RuntimeException ex) {
            return StrUtil.maxLength("完成断言求值失败：" + expression + "，原因：" + ex.getMessage(), 480);
        }
    }

    /**
     * 断言作用域里的 output。坏数据原样返回，让求值阶段报出可读错误
     */
    private Object parseOutput(String outputJson) {
        if (StrUtil.isBlank(outputJson)) {
            return new JSONObject();
        }
        try {
            return JSONUtil.parse(outputJson);
        } catch (RuntimeException ex) {
            return outputJson;
        }
    }

    /**
     * 只在步骤还停在 {@code fromStatus} 时写入。返回 false 表示被另一条结算抢先。
     */
    private boolean casStep(FlowStepExecutionDO row, String fromStatus) {
        int updated = stepExecutionMapper.update(row,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<FlowStepExecutionDO>()
                        .eq(FlowStepExecutionDO::getId, row.getId())
                        .eq(FlowStepExecutionDO::getStatus, fromStatus));
        if (updated != 1) {
            log.info("[flow] 结算未抢到 node={} from={}", row.getNodeId(), fromStatus);
            return false;
        }
        return true;
    }

    /**
     * 等待截止时刻。TIMER 的 waitRef 本身就是到期时刻文本；
     * 其余等待类节点按「回报兜底」算一个截止，交给扫描器判超时
     */
    private LocalDateTime deadlineOf(StepOutcome outcome, PipelineGraph graph, RuntimeNode node) {
        if (WaitingReason.TIMER.name().equals(outcome.getWaitingFor()) && StrUtil.isNotBlank(outcome.getWaitRef())) {
            return LocalDateTime.parse(outcome.getWaitRef());
        }
        String waitingFor = outcome.getWaitingFor();
        if (!WaitingReason.DEVICE_CALLBACK.name().equals(waitingFor)
                && !WaitingReason.DEVICE_COMMAND_CALLBACK.name().equals(waitingFor)
                && !WaitingReason.EXTERNAL_CONFIRMATION.name().equals(waitingFor)) {
            return null;
        }
        // 等结果回来的时限：类型声明的回报兜底优先，没声明才退回节点执行超时（改造前的行为）。
        // 这两个值差一个量级——执行超时管「一次 HTTP 往返」，回报超时管「设备把活干完」。
        // 拿执行超时去等液相梯度或过夜孵育，会在设备正常干活时把流程判死；
        // 反过来拿回报超时当执行超时，下发失败要等半小时才发现。
        long timeoutMs = awaitTimeoutOf(graph, node);
        if (timeoutMs == 0) {
            timeoutMs = effectiveTimeout(graph, node);
        }
        if (timeoutMs < 0) {
            // 显式不设兜底：不落 deadline，扫描器跳过，由人工或取消收口
            return null;
        }
        return LocalDateTime.now().plus(timeoutMs, java.time.temporal.ChronoUnit.MILLIS);
    }

    /**
     * 类型声明的回报兜底超时。返回 0 表示该类型没声明，由调用方退回节点超时。
     *
     * <p>解析失败按「没声明」处理而不是抛异常：这里在结算路径上，
     * 一个配置手误不该把一次正常的节点推进整个打断。</p>
     */
    private long awaitTimeoutOf(PipelineGraph graph, RuntimeNode node) {
        if (node == null || StrUtil.isBlank(node.getStepType())) {
            return 0;
        }
        try {
            StepTypeDescriptor descriptor = typeRegistry.getDescriptor(node.getStepType());
            if (descriptor == null) {
                return 0;
            }
            return descriptor.awaitTimeoutMs(
                    typeRegistry.parseConfig(node.getStepType(), node.getTypeConfig()));
        } catch (RuntimeException ex) {
            log.warn("[flow] 回报兜底超时取值失败，按节点超时处理: node={} err={}",
                    node.getNodeId(), ex.getMessage());
            return 0;
        }
    }

    /**
     * 落一条分支决策。决策快照带上当时的上下文，事后能回答「为什么走了这条路」
     */
    private void recordDecision(PipelineGraph graph, RuntimeNode node, FlowStepExecutionDO row, String branchKey) {
        Map<String, Object> env = contextHolder.loadEnv(row.getExecutionId());
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("selected", branchKey);
        snapshot.put("context", env);
        FlowBranchDecisionDO decision = FlowBranchDecisionDO.builder()
                .executionId(row.getExecutionId())
                .routeNodeId(row.getNodeId())
                .attempt(row.getAttempt())
                .iterationNo(row.getIterationNo())
                .selectedBranch(branchKey)
                .matchMode("EXCLUSIVE")
                .activatedTargets(JSONUtil.toJsonStr(node.getBranches() == null
                        ? List.of() : node.getBranches().getOrDefault(branchKey, List.of())))
                .decisionData(JSONUtil.toJsonStr(snapshot))
                .build();
        branchDecisionMapper.insert(decision);
    }

    // ==================== 循环驱动 ====================

    /**
     * loop 节点开始：展开 body 节点的第 0 轮行
     */
    private void driveLoopBegin(PipelineGraph graph, FlowExecutionDO execution, RuntimeNode loopNode,
                                FlowStepExecutionDO loopRow) {
        List<RuntimeNode> body = loopBody(graph, loopNode);
        if (body.isEmpty()) {
            loopRow.setStatus(StepStatus.SUCCESS.name());
            loopRow.setFinishedAt(LocalDateTime.now());
            stepExecutionMapper.updateById(loopRow);
            advance(execution.getId());
            return;
        }
        for (RuntimeNode bodyNode : body) {
            insertStepRow(execution.getId(), bodyNode, 0, 1, StepStatus.PENDING.name());
        }
        advance(execution.getId());
    }

    /**
     * 循环收口：RUNNING 的 loop 节点，body 当前轮全部终态时求值是否再来一轮
     */
    private void driveLoops(PipelineGraph graph, FlowExecutionDO execution, Map<String, FlowStepExecutionDO> latest) {
        for (RuntimeNode node : graph.getNodes().values()) {
            if (!FlowConstants.STEP_LOOP.equals(node.getStepType())) {
                continue;
            }
            FlowStepExecutionDO loopRow = latest.get(node.getNodeId());
            if (loopRow == null || !StepStatus.RUNNING.name().equals(loopRow.getStatus())) {
                continue;
            }
            List<RuntimeNode> body = loopBody(graph, node);
            if (body.isEmpty()) {
                loopRow.setStatus(StepStatus.SUCCESS.name());
                loopRow.setFinishedAt(LocalDateTime.now());
                stepExecutionMapper.updateById(loopRow);
                continue;
            }
            // body 当前轮（各行最大迭代）是否全部终态
            int currentIteration = body.stream()
                    .map(bn -> latest.get(bn.getNodeId()))
                    .filter(r -> r != null)
                    .mapToInt(FlowStepExecutionDO::getIterationNo)
                    .max().orElse(0);
            boolean allTerminal = body.stream()
                    .map(bn -> stepExecutionMapper.selectLatestAttempt(execution.getId(), bn.getNodeId(), currentIteration))
                    .allMatch(r -> r != null && DagScheduler.isTerminal(r));
            if (!allTerminal) {
                continue;
            }
            // 一轮跑完：求值是否再来一轮
            cn.boheng.frame.module.flow.engine.type.config.LoopConfig config =
                    (cn.boheng.frame.module.flow.engine.type.config.LoopConfig) typeRegistry.parseConfig(FlowConstants.STEP_LOOP, node.getTypeConfig());
            boolean again = false;
            if (config != null && config.getMaxIterations() != null
                    && currentIteration + 1 < config.getMaxIterations()) {
                if (StrUtil.isNotBlank(config.getWhileExpression())) {
                    Map<String, Object> env = contextHolder.loadEnv(execution.getId());
                    try {
                        again = evaluator.evalBool(config.getWhileExpression(), env);
                    } catch (RuntimeException ex) {
                        log.warn("[flow][loop] 循环条件求值失败，按退出处理: {}", ex.getMessage());
                    }
                }
            }
            if (again) {
                for (RuntimeNode bodyNode : body) {
                    insertStepRow(execution.getId(), bodyNode, currentIteration + 1, 1,
                            StepStatus.PENDING.name());
                }
            } else {
                String outputJson = JSONUtil.toJsonStr(Map.of("iterations", currentIteration + 1));
                loopRow.setStatus(StepStatus.SUCCESS.name());
                loopRow.setOutputData(outputJson);
                loopRow.setFinishedAt(LocalDateTime.now());
                stepExecutionMapper.updateById(loopRow);
                // 循环轮数进上下文，下游节点按参数映射取 node.{loop}.iterations
                contextHolder.saveNodeOutput(execution.getId(), node.getNodeId(), 0,
                        outputJson, "{\"iterations\":\"iterations\"}");
            }
        }
    }

    /**
     * loop body 节点：bodyEntry 到 bodyExit 按 sortNo 的闭区间
     */
    private List<RuntimeNode> loopBody(PipelineGraph graph, RuntimeNode loopNode) {
        cn.boheng.frame.module.flow.engine.type.config.LoopConfig config =
                (cn.boheng.frame.module.flow.engine.type.config.LoopConfig) typeRegistry.parseConfig(FlowConstants.STEP_LOOP, loopNode.getTypeConfig());
        if (config == null || StrUtil.isBlank(config.getBodyEntryNodeId())
                || StrUtil.isBlank(config.getBodyExitNodeId())) {
            return List.of();
        }
        List<RuntimeNode> sorted = graph.getNodes().values().stream()
                .filter(n -> n.getSortNo() != null)
                .sorted(java.util.Comparator.comparingInt(RuntimeNode::getSortNo))
                .toList();
        List<RuntimeNode> body = new ArrayList<>();
        boolean inBody = false;
        for (RuntimeNode n : sorted) {
            if (config.getBodyEntryNodeId().equals(n.getNodeId())) {
                inBody = true;
            }
            if (inBody) {
                body.add(n);
            }
            if (inBody && config.getBodyExitNodeId().equals(n.getNodeId())) {
                break;
            }
        }
        return body;
    }

    // ==================== 子流程驱动 ====================

    /**
     * subflow 节点分发：SINGLE 建一个子执行；FANOUT 算计划后幂等建 N 个子执行。
     * 父节点进 WAITING/CHILD，子执行终态时发信号汇合。
     */
    private void driveSubflow(PipelineGraph graph, FlowExecutionDO execution, RuntimeNode node,
                              FlowStepExecutionDO row) {
        cn.boheng.frame.module.flow.engine.type.config.SubflowConfig config =
                (cn.boheng.frame.module.flow.engine.type.config.SubflowConfig) typeRegistry.parseConfig(FlowConstants.STEP_SUBFLOW, node.getTypeConfig());
        if (config == null) {
            settle(row, StepOutcome.failed("子流程节点缺少配置"));
            return;
        }
        boolean fanout = SubflowDispatchMode.FANOUT.name().equals(
                StrUtil.blankToDefault(config.getDispatchMode(), SubflowDispatchMode.SINGLE.name()));
        List<cn.boheng.frame.module.flow.engine.type.config.DispatchPlanEntry> plan;
        if (fanout) {
            plan = dispatchPlan(graph, execution, node, row, config);
        } else {
            plan = List.of(entryOf(config.getPipelineKey(), config.getVersion(), config.getInputJson()));
        }
        if (plan == null) {
            return; // 分发 Bean 失败已结算
        }
        if (plan.isEmpty()) {
            // 空计划：无组可拆，节点直接成功
            String outputJson = JSONUtil.toJsonStr(Map.of("children", 0));
            row.setStatus(StepStatus.SUCCESS.name());
            row.setOutputData(outputJson);
            row.setFinishedAt(LocalDateTime.now());
            stepExecutionMapper.updateById(row);
            contextHolder.saveNodeOutput(execution.getId(), node.getNodeId(), 0,
                    outputJson, "{\"children\":\"children\"}");
            advance(execution.getId());
            return;
        }
        // 先落等待和计划组数，再启动子执行。反过来会有两个坑：
        // 子执行瞬间完成时父行还是 RUNNING，信号被丢掉；
        // 只改顺序的话，第 1 个孩子结束时其余还没建，按「已建出来的都终态」会提前收口。
        row.setStatus(StepStatus.WAITING.name());
        row.setWaitingFor(WaitingReason.CHILD.name());
        row.setWaitRef(execution.getId() + ":" + node.getNodeId() + ":" + row.getAttempt());
        row.setOutputData(JSONUtil.toJsonStr(Map.of("children", plan.size())));
        row.setDeadlineAt(childDeadline(node));
        stepExecutionMapper.updateById(row);
        for (int i = 0; i < plan.size(); i++) {
            cn.boheng.frame.module.flow.engine.type.config.DispatchPlanEntry entry = plan.get(i);
            FlowDefinitionDO child = resolveChildDefinition(entry.getPipelineKey(), entry.getVersion());
            if (child == null) {
                settle(row, StepOutcome.failed("子流程不存在或未发布: " + entry.getPipelineKey()));
                return;
            }
            // 幂等：同一父节点同一组只建一次。business_key = 运行:节点:尝试:组号
            String businessKey = fanoutBusinessKey(execution.getId(), node.getNodeId(), row.getAttempt(), i);
            FlowExecutionDO existing = findByBusinessKey(businessKey);
            if (existing == null) {
                start(child, entry.getInputJson(), TriggerType.CHILD.name(), StrUtil.nullToEmpty(execution.getTriggeredBy()),
                        businessKey, execution.getId(), node.getNodeId(), row.getAttempt(),
                        fanout ? i : null);
            }
        }
        // 子执行可能在 start 里已经收口；这里再看一眼，覆盖「启动前就已全部终态」的重放
        convergeChildren(execution.getId(), node.getNodeId(), row.getAttempt());
    }

    /**
     * 按库里的最新等待行再判一次子流程是否收齐。
     */
    private void convergeChildren(Long parentExecutionId, String parentNodeId, Integer parentAttempt) {
        onChildFinished(parentExecutionId, parentNodeId, parentAttempt, null, true);
    }

    /**
     * 子流程等待的兜底截止。节点显式配了正数超时就用它，显式不超时则不设；
     * 没配时用 24 小时，避免子执行丢失信号后父节点永远挂着。
     */
    private LocalDateTime childDeadline(RuntimeNode node) {
        Long override = node == null ? null : node.runTimeoutMs();
        if (override != null && override < 0) {
            return null;
        }
        long timeoutMs = override != null && override > 0
                ? Math.min(override, FlowConstants.MAX_AWAIT_TIMEOUT_MS)
                : FlowConstants.MAX_AWAIT_TIMEOUT_MS;
        return LocalDateTime.now().plusSeconds(Math.max(1, timeoutMs / 1000));
    }

    /**
     * FANOUT：调分发 Bean 算计划。Bean 失败时结算父节点为失败
     */
    private List<cn.boheng.frame.module.flow.engine.type.config.DispatchPlanEntry> dispatchPlan(
            PipelineGraph graph, FlowExecutionDO execution, RuntimeNode node, FlowStepExecutionDO row,
            cn.boheng.frame.module.flow.engine.type.config.SubflowConfig config) {
        if (config.getDispatch() == null || StrUtil.isBlank(config.getDispatch().getBeanName())) {
            settle(row, StepOutcome.failed("扇出节点缺少分发 Bean"));
            return null;
        }
        cn.boheng.frame.module.flow.engine.dispatch.FlowDispatchAction action =
                dispatchRegistry().get(config.getDispatch().getBeanName());
        if (action == null) {
            settle(row, StepOutcome.failed("分发 Bean 未注册: " + config.getDispatch().getBeanName()));
            return null;
        }
        Map<String, Object> env = contextHolder.loadEnv(execution.getId());
        try {
            List<cn.boheng.frame.module.flow.engine.type.config.DispatchPlanEntry> plan = action.dispatch(env);
            if (plan != null && plan.size() > FlowConstants.MAX_FANOUT_GROUPS) {
                settle(row, StepOutcome.failed("扇出组数超过上限 " + FlowConstants.MAX_FANOUT_GROUPS));
                return null;
            }
            return plan == null ? List.of() : plan;
        } catch (RuntimeException ex) {
            settle(row, StepOutcome.failed("分发 Bean 执行失败: " + ex.getMessage()));
            return null;
        }
    }

    /**
     * 子执行终态发来的 CHILD 信号。SINGLE 直接结算；FANOUT 收齐后按完成策略结算
     */
    public void onChildFinished(Long parentExecutionId, String parentNodeId, Integer parentAttempt,
                                Integer groupIndex, boolean childSuccess) {
        // 按等待状态定位，不写死 iterationNo：子流程节点在循环体内时轮次不是 0
        FlowStepExecutionDO row = stepExecutionMapper.selectWaitingByNode(parentExecutionId, parentNodeId);
        if (row == null || !StepStatus.WAITING.name().equals(row.getStatus()) || !row.getAttempt().equals(parentAttempt)) {
            return;
        }
        FlowExecutionDO parent = executionMapper.selectById(parentExecutionId);
        if (parent == null) {
            return;
        }
        List<FlowExecutionDO> children = executionMapper.selectByParent(parentExecutionId, parentNodeId, parentAttempt);
        boolean allTerminal = children.stream().allMatch(c -> ExecutionStatus.isTerminal(c.getStatus()));
        int expected = declaredChildCount(row.getOutputData());
        if (expected < 0) {
            expected = children.size();
        }
        if (!childGroupReady(children.size(), expected, allTerminal)) {
            return;
        }
        boolean anySuccess = children.stream().anyMatch(c -> ExecutionStatus.SUCCESS.name().equals(c.getStatus()));
        boolean allSuccess = children.stream().allMatch(c -> ExecutionStatus.SUCCESS.name().equals(c.getStatus()));
        FlowDefinitionDO definition = definitionMapper.selectById(parent.getDefinitionId());
        PipelineGraph graph = definition == null ? null : freeze(definition);
        RuntimeNode node = graph == null ? null : graph.node(parentNodeId);
        String policy = SubflowCompletionPolicy.ANY_SUCCESS.name();
        if (node != null) {
            cn.boheng.frame.module.flow.engine.type.config.SubflowConfig config =
                    (cn.boheng.frame.module.flow.engine.type.config.SubflowConfig) typeRegistry.parseConfig(FlowConstants.STEP_SUBFLOW, node.getTypeConfig());
            policy = config == null ? SubflowCompletionPolicy.ALL_SUCCESS.name()
                    : StrUtil.blankToDefault(config.getCompletionPolicy(), SubflowCompletionPolicy.ALL_SUCCESS.name());
        }
        boolean ok = SubflowCompletionPolicy.ANY_SUCCESS.name().equals(policy) ? anySuccess : allSuccess;
        List<Map<String, Object>> summary = new ArrayList<>();
        children.forEach(c -> summary.add(Map.of(
                "executionId", c.getId(),
                "executionNo", c.getExecutionNo(),
                "groupIndex", c.getParentGroupIndex() == null ? -1 : c.getParentGroupIndex(),
                "status", c.getStatus())));
        String outputJson = JSONUtil.toJsonStr(Map.of("children", children.size(), "detail", summary));
        row.setStatus((ok ? StepStatus.SUCCESS : StepStatus.DEAD).name());
        row.setOutputData(outputJson);
        if (!ok) {
            row.setErrorCode("FLOW_CHILD_FAILED");
            row.setErrorMessage("子流程未按完成策略全部成功");
        }
        row.setFinishedAt(LocalDateTime.now());
        stepExecutionMapper.updateById(row);
        // 扇出汇合结果进上下文，下游节点按参数映射取 node.{subflow}.children
        if (ok) {
            contextHolder.saveNodeOutput(parentExecutionId, parentNodeId,
                    row.getIterationNo() == null ? 0 : row.getIterationNo(),
                    outputJson, "{\"children\":\"children\"}");
        }
        advance(parentExecutionId);
    }

    // ==================== 收尾 ====================

    /**
     * 终态检查：全部节点行终态 → 收尾运行。子执行收尾时给父发 CHILD 信号
     */

    /**
     * E-3：节点 FAILED/DEAD 后写入错误记录；失败不影响主结算路径。
     */
    private void recordStepError(FlowStepExecutionDO row, String errorMessage, boolean willRetry) {
        if (errorRecordService == null) {
            return;
        }
        try {
            errorRecordService.recordStepFailure(row, errorMessage, willRetry);
        } catch (Exception ex) {
            log.warn("[flow] 写入错误记录失败 node={} attempt={}: {}",
                    row.getNodeId(), row.getAttempt(), ex.getMessage());
        }
    }

    private void checkFinish(Long executionId, PipelineGraph graph) {
        FlowExecutionDO execution = executionMapper.selectById(executionId);
        if (execution == null || !ExecutionStatus.RUNNING.name().equals(execution.getStatus())) {
            return;
        }
        List<FlowStepExecutionDO> rows = stepExecutionMapper.selectByExecutionId(executionId);
        // 「全部终态」必须扫全表：还在重试中的旧行、还在跑的当前行，任一行没落定都不能收尾
        boolean allTerminal = rows.stream().allMatch(DagScheduler::isTerminal);
        if (!allTerminal) {
            return;
        }
        // 「成败」只看每个节点的最新一次尝试。重试是「旧行置 FAILED + 新行重跑」，
        // 旧 FAILED 行不会被删，所以拿全表 any(DEAD||FAILED) 判，重试救回来的流程
        // 也会被旧行拖成 FAILED——这正是改造前 F1 的表现。
        Map<String, FlowStepExecutionDO> latest = latestByNode(rows);
        if (hasFailedNode(rows)) {
            finalizeExecution(executionId, ExecutionStatus.FAILED.name(), "FLOW_STEP_DEAD", "存在失败节点");
            return;
        }
        // 汇总各顶层节点输出。同样只看最新行：循环跑过多轮、或某轮被裁剪过，
        // 拿历史行汇总会把「上一轮的输出」当成这次的结果
        Map<String, Object> output = new LinkedHashMap<>();
        for (FlowStepExecutionDO row : latest.values()) {
            if (StepStatus.SUCCESS.name().equals(row.getStatus()) && StrUtil.isNotBlank(row.getOutputData())) {
                output.put(row.getNodeId(), JSONUtil.parseObj(row.getOutputData()));
            }
        }
        execution.setOutputData(JSONUtil.toJsonStr(output));
        executionMapper.updateById(execution);
        finalizeExecution(executionId, ExecutionStatus.SUCCESS.name(), null, null);
    }

    /**
     * 整条运行失败：未开始的节点取消，运行标 FAILED
     */
    private void failExecution(Long executionId, String errorCode, String errorMessage) {
        List<FlowStepExecutionDO> rows = stepExecutionMapper.selectByExecutionId(executionId);
        for (FlowStepExecutionDO row : rows) {
            if (StepStatus.PENDING.name().equals(row.getStatus())) {
                row.setStatus(StepStatus.CANCELLED.name());
                row.setFinishedAt(LocalDateTime.now());
                stepExecutionMapper.updateById(row);
            }
        }
        finalizeExecution(executionId, ExecutionStatus.FAILED.name(), errorCode, errorMessage);
    }

    /**
     * 运行收尾：写终态。是子执行时给父节点发 CHILD 信号
     */
    private void finalizeExecution(Long executionId, String status, String errorCode, String errorMessage) {
        FlowExecutionDO execution = executionMapper.selectById(executionId);
        if (execution == null) {
            return;
        }
        execution.setStatus(status);
        execution.setErrorCode(errorCode);
        execution.setErrorMessage(errorMessage);
        execution.setFinishedAt(LocalDateTime.now());
        executionMapper.updateById(execution);
        // 运行收尾：清除节点维度，终态日志只留执行维度
        FlowLogContextHolder.setNodeId(null);
        log.info("[flow] 运行结束 {} -> {}", execution.getExecutionNo(), status);
        // 子执行：通知父节点
        if (execution.getParentExecutionId() != null && execution.getParentNodeId() != null
                && execution.getParentAttempt() != null) {
            signalDispatcher.dispatchChildSignal(execution, ExecutionStatus.SUCCESS.name().equals(status));
        }
    }

    // ==================== 工具 ====================

    /**
     * 冻结定义：加载节点行 + 能力行构建图
     */
    public PipelineGraph freeze(FlowDefinitionDO definition) {
        List<FlowNodeDO> nodeRows = nodeMapper.selectByDefinitionId(definition.getId());
        Map<Long, FlowStepDO> steps = new HashMap<>();
        for (FlowNodeDO nodeRow : nodeRows) {
            if (nodeRow.getStepId() != null && !steps.containsKey(nodeRow.getStepId())) {
                FlowStepDO step = stepMapper.selectById(nodeRow.getStepId());
                if (step != null) {
                    steps.put(step.getId(), step);
                }
            }
        }
        return PipelineGraph.of(definition.getPipelineKey(), definition.getVersion(),
                definition.getId(), definition.getChecksum(), nodeRows, steps);
    }

    /**
     * 按运行加载冻结图
     */
    private PipelineGraph loadGraph(FlowExecutionDO execution) {
        FlowDefinitionDO definition = definitionMapper.selectById(execution.getDefinitionId());
        return definition == null ? new PipelineGraph() : freeze(definition);
    }

    /**
     * 启动时记下的定义指纹和当前定义不一致时，停止推进并判失败。
     * 指纹为空的历史运行不拦截。
     */
    private boolean stopIfChecksumDrifted(FlowExecutionDO execution) {
        FlowDefinitionDO definition = definitionMapper.selectById(execution.getDefinitionId());
        if (definition == null || !checksumDrifted(execution.getChecksum(), definition.getChecksum())) {
            return false;
        }
        log.warn("[flow] 定义指纹已变化，停止推进: exe={} frozen={} current={}",
                execution.getId(), execution.getChecksum(), definition.getChecksum());
        failExecution(execution.getId(), "FLOW_EXECUTION_CHECKSUM_DRIFT", "流程定义已变化，停止推进");
        return true;
    }

    /**
     * 两边都有指纹且不相等，才算漂移。
     */
    static boolean checksumDrifted(String frozen, String current) {
        if (frozen == null || frozen.isBlank() || current == null || current.isBlank()) {
            return false;
        }
        return !frozen.equals(current);
    }

    /**
     * 从等待行的 output_data 读计划子执行组数。没有这个字段时返回 -1，调用方按已建出的组数处理。
     */
    static int declaredChildCount(String outputData) {
        if (outputData == null || outputData.isBlank()) {
            return -1;
        }
        try {
            Integer count = JSONUtil.parseObj(outputData).getInt("children");
            return count == null ? -1 : count;
        } catch (RuntimeException ex) {
            return -1;
        }
    }

    /**
     * 计划组数都已建出，且全部进入终态，父节点才能收口。
     */
    static boolean childGroupReady(int created, int expected, boolean allTerminal) {
        return allTerminal && expected >= 0 && created >= expected;
    }

    /**
     * 每节点当前迭代的最新尝试行
     */
    /**
     * 每个节点取最新一次尝试（轮次优先，其次尝试序号）。
     *
     * <p>「最新」不等于「最后插入」：循环会把轮次抬高，重试会把尝试抬高，
     * 两个维度都要比，只比 id 在乱序写入时会取错。</p>
     */
    static Map<String, FlowStepExecutionDO> latestByNode(List<FlowStepExecutionDO> rows) {
        Map<String, FlowStepExecutionDO> latest = new HashMap<>();
        for (FlowStepExecutionDO row : rows) {
            FlowStepExecutionDO current = latest.get(row.getNodeId());
            if (current == null || row.getIterationNo() > current.getIterationNo()
                    || (row.getIterationNo().equals(current.getIterationNo())
                        && row.getAttempt() > current.getAttempt())) {
                latest.put(row.getNodeId(), row);
            }
        }
        return latest;
    }

    /**
     * 最新尝试里还有没有失败节点。收尾判成败用。
     *
     * <p>不能拿全表 {@code any(DEAD || FAILED)}：重试不会删旧行，旧行永远留着 FAILED，
     * 于是「第 1 次失败、第 2 次成功」的节点会被旧行拖累，整条运行判失败。
     * 这个判据是 F1 的修复点，改动前它直接扫 rows。</p>
     *
     * <p>注意 {@code SKIPPED} 不算失败：被分支裁掉的节点本来就不该参与成败判定。</p>
     */
    static boolean hasFailedNode(List<FlowStepExecutionDO> rows) {
        return latestByNode(rows).values().stream()
                .anyMatch(r -> StepStatus.DEAD.name().equals(r.getStatus())
                        || StepStatus.FAILED.name().equals(r.getStatus()));
    }

    /**
     * 建一行节点执行
     */
    private void insertStepRow(Long executionId, RuntimeNode node, int iterationNo, int attempt, String status) {
        FlowStepExecutionDO row = FlowStepExecutionDO.builder()
                .executionId(executionId)
                .nodeId(node.getNodeId())
                .stepType(node.getStepType())
                .iterationNo(iterationNo)
                .attempt(attempt)
                .status(status)
                .queuedAt(LocalDateTime.now())
                .rowVersion(0)
                .build();
        try {
            stepExecutionMapper.insert(row);
        } catch (org.springframework.dao.DuplicateKeyException ex) {
            // row_key 唯一索引上的幂等保护：并发 advance 看到同一轮 body 已结束时会重复插入；
            // 静默忽略，让先到的线程完成插入，后到的发现已存在则跳过
            log.debug("[flow][engine] 节点行已存在，跳过: exec={} node={} iter={} attempt={}",
                    executionId, node.getNodeId(), iterationNo, attempt);
        }
    }

    /**
     * 收集全部 loop body 内的节点编码（启动时这些行不建，由 loop 驱动展开）
     */
    private Set<String> collectLoopBodyNodes(PipelineGraph graph) {
        Set<String> bodyNodes = new java.util.HashSet<>();
        for (RuntimeNode node : graph.getNodes().values()) {
            if (FlowConstants.STEP_LOOP.equals(node.getStepType())) {
                bodyNodes.addAll(loopBody(graph, node).stream().map(RuntimeNode::getNodeId).toList());
            }
        }
        return bodyNodes;
    }

    /**
     * 生效超时：节点覆盖 &gt; 能力默认 &gt; 全局默认。
     * 显式配成负数（-1）表示永不超时，返回 {@link FlowConstants#NO_TIMEOUT_MS}。
     */
    private long effectiveTimeout(PipelineGraph graph, RuntimeNode node) {
        Long override = node.runTimeoutMs();
        if (override != null) {
            return override > 0 ? override : FlowConstants.NO_TIMEOUT_MS;
        }
        FlowStepDO step = graph.stepOf(node);
        if (step != null && step.getTimeoutMs() != null) {
            return step.getTimeoutMs() > 0 ? step.getTimeoutMs() : FlowConstants.NO_TIMEOUT_MS;
        }
        return FlowConstants.DEFAULT_TIMEOUT_MS;
    }

    /**
     * 生效尝试上限：节点覆盖 &gt; 能力默认 &gt; 1
     */
    private int effectiveMaxAttempts(PipelineGraph graph, RuntimeNode node, FlowStepExecutionDO row) {
        Integer override = node == null ? null : node.runMaxAttempts();
        if (override != null) {
            return override;
        }
        FlowStepDO step = graph.stepOf(node);
        return step != null && step.getMaxAttempts() != null
                ? step.getMaxAttempts() : FlowConstants.DEFAULT_MAX_ATTEMPTS;
    }

    /**
     * 类型是否可重试
     */
    private boolean isRetryable(RuntimeNode node) {
        if (node == null) {
            return false;
        }
        cn.boheng.frame.module.flow.engine.type.StepTypeDescriptor descriptor =
                typeRegistry.getDescriptor(node.getStepType());
        return descriptor == null || descriptor.retryable();
    }

    /**
     * 按编码 + 版本取已发布的子流程定义。版本空取最新发布版
     */
    private FlowDefinitionDO resolveChildDefinition(String pipelineKey, Integer version) {
        FlowDefinitionDO child;
        if (version == null) {
            child = definitionMapper.selectPublishedLatest(pipelineKey);
        } else {
            child = definitionMapper.selectByKeyAndVersion(pipelineKey, version);
        }
        return child != null && FlowConstants.STATUS_PUBLISHED.equals(child.getStatus()) ? child : null;
    }

    /**
     * 按业务键找子执行（FANOUT 幂等）
     */
    private FlowExecutionDO findByBusinessKey(String businessKey) {
        return executionMapper.selectOne(FlowExecutionDO::getBusinessKey, businessKey);
    }

    /**
     * FANOUT 子运行的业务键。格式固定为 {@code 父运行:父节点:尝试:组号}，
     * 是 Java 侧幂等建行的判据——同一父节点同一尝试下，组号不同键不同；
     * 数据库侧再由 flow_execution.business_key_guard 生成列 + uk_flow_execution_fanout
     * 唯一索引兜底，双保险防并发扇出建重行。
     */
    static String fanoutBusinessKey(long executionId, String nodeId, int attempt, int groupIndex) {
        return executionId + ":" + nodeId + ":" + attempt + ":" + groupIndex;
    }

    /**
     * SINGLE 计划条目
     */
    private cn.boheng.frame.module.flow.engine.type.config.DispatchPlanEntry entryOf(
            String pipelineKey, Integer version, String inputJson) {
        cn.boheng.frame.module.flow.engine.type.config.DispatchPlanEntry entry =
                new cn.boheng.frame.module.flow.engine.type.config.DispatchPlanEntry();
        entry.setPipelineKey(pipelineKey);
        entry.setVersion(version);
        entry.setInputJson(inputJson);
        return entry;
    }

    /**
     * 分发注册表（延迟注入避免循环依赖）
     */
    @Resource
    private cn.boheng.frame.module.flow.engine.dispatch.FlowDispatchRegistry dispatchRegistryBean;

    private cn.boheng.frame.module.flow.engine.dispatch.FlowDispatchRegistry dispatchRegistry() {
        return dispatchRegistryBean;
    }

}
