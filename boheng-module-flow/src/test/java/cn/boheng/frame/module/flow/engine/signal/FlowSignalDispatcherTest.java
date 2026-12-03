package cn.boheng.frame.module.flow.engine.signal;

import cn.boheng.frame.module.device.api.DeviceCommandApi;
import cn.boheng.frame.module.device.api.dto.DeviceCommandResultDTO;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowDeviceTaskDO;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowExecutionDO;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowStepExecutionDO;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowStepSignalDO;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowExecutionMapper;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowStepExecutionMapper;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowStepSignalMapper;
import cn.boheng.frame.module.flow.engine.completion.CompletionEvaluator;
import cn.boheng.frame.module.flow.engine.completion.StepEvent;
import cn.boheng.frame.module.flow.engine.completion.StepEventInbox;
import cn.boheng.frame.module.flow.engine.completion.rule.TerminalRule;
import cn.boheng.frame.module.flow.engine.execution.FlowExecutionEngine;
import cn.boheng.frame.module.flow.engine.type.StepOutcome;
import cn.boheng.frame.module.flow.service.task.FlowDeviceTaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 设备任务成功回报和超时不能各结一次：没抢到任务、执行已停、步骤没结算成功时，都不能占住信号号。
 *
 * <p>后半部分钉住「设备命令回调事件化」的等价性：改造前是一次终态回调就结算一次，
 * 改造后先落一条事件、再经判据求值，结论与结算次数必须一模一样。</p>
 */
class FlowSignalDispatcherTest {

    private FlowSignalDispatcher dispatcher;
    private TaskDouble taskService;
    private EngineDouble engine;
    private SignalDouble signals;
    private String executionStatus = "RUNNING";

    /**
     * 设备命令链路自己的替身
     */
    private CommandDouble commandApi;
    private InboxDouble inbox;

    /**
     * 超时收口时重读到的行。为空则回放默认的 WAITING 行
     */
    private FlowStepExecutionDO timeoutRow;

    /**
     * selectWaitingByNode 回放的行。为空则回放默认的设备任务等待行
     */
    private FlowStepExecutionDO waitingRow;

    @BeforeEach
    void setUp() {
        dispatcher = new FlowSignalDispatcher();
        taskService = new TaskDouble();
        engine = new EngineDouble();
        signals = new SignalDouble();
        commandApi = new CommandDouble();
        inbox = new InboxDouble();
        ReflectionTestUtils.setField(dispatcher, "deviceTaskService", taskService);
        ReflectionTestUtils.setField(dispatcher, "engine", engine);
        ReflectionTestUtils.setField(dispatcher, "signalMapper", signals.mapper());
        ReflectionTestUtils.setField(dispatcher, "stepExecutionMapper", waitingStepMapper());
        ReflectionTestUtils.setField(dispatcher, "executionMapper", executionMapper());
        ReflectionTestUtils.setField(dispatcher, "deviceCommandApi", commandApi.proxy());
        ReflectionTestUtils.setField(dispatcher, "stepEventInbox", inbox);
        // 真求值器 + 真判据：这里要验的是「判据接进去之后结论对不对」，不是替身对不对
        ReflectionTestUtils.setField(dispatcher, "completionEvaluator",
                new CompletionEvaluator(List.of(new TerminalRule())));
    }

    @Test
    void successCallbackStopsWhenTaskWasAlreadyClosed() {
        taskService.finishResult = false;

        assertFalse(dispatcher.deviceTaskSignal("task_1", "token", true, "{}", null));

        assertEquals(0, engine.settleCalls);
        assertEquals(0, signals.inserts);
    }

    @Test
    void successCallbackDoesNotKeepSignalWhenSettleLoses() {
        taskService.finishResult = true;
        engine.settleResult = false;

        assertFalse(dispatcher.deviceTaskSignal("task_1", "token", true, "{}", null));

        assertEquals(1, engine.settleCalls);
        assertEquals(0, signals.inserts);
    }

    @Test
    void successCallbackSavesSignalOnlyAfterSettle() {
        taskService.finishResult = true;
        engine.settleResult = true;

        assertTrue(dispatcher.deviceTaskSignal("task_1", "token", true, "{}", null));

        assertEquals(1, taskService.finishCalls);
        assertEquals(1, engine.settleCalls);
        assertEquals(1, signals.inserts);
    }

    @Test
    void cancelledExecutionDoesNotFinishTheTask() {
        executionStatus = "CANCELLED";

        assertFalse(dispatcher.deviceTaskSignal("task_1", "token", true, "{}", null));

        assertEquals(0, taskService.finishCalls);
        assertEquals(0, engine.settleCalls);
        assertEquals(0, signals.inserts);
    }

    @Test
    void timeoutStopsWhenTaskWasAlreadyClosed() {
        taskService.timeoutResult = false;

        dispatcher.deviceTaskTimeout(1L, "node_a", 1);

        assertEquals(0, engine.settleCalls);
        assertEquals(0, signals.inserts);
    }

    // ==================== 设备命令回调：事件化改造的等价性 ====================

    /**
     * 终态回调：落一条终态事件 → 判据说完成 → 结算一次。
     * 信号编号必须还是 {@code devicecommand_{commandId}}，否则老库里已有的行去重就断了
     */
    @Test
    void terminalCallbackRecordsEventThenSettles() {
        engine.settleResult = true;
        commandApi.status = "SUCCEEDED";

        dispatcher.deviceCommandSignal(commandRow());

        assertEquals(1, inbox.events.size());
        StepEvent event = inbox.events.get(0);
        assertEquals("devicecommand_7", event.eventKey());
        assertTrue(event.terminal());
        assertEquals(Boolean.TRUE, event.success());
        assertEquals(StepEvent.SOURCE_DEVICE, event.source());

        assertEquals(1, engine.settleCalls);
        assertEquals(StepOutcome.Kind.SUCCESS, engine.lastOutcome.getKind());

        assertEquals(1, signals.inserts);
        FlowStepSignalDO signal = signals.last;
        assertEquals("devicecommand_7", signal.getSignalId());
        assertEquals("TERMINAL", signal.getRule());
        assertEquals(1, signal.getReceived());
        assertEquals(1, signal.getExpected());
        assertEquals(Boolean.TRUE, signal.getSuccess());
    }

    /**
     * 失败终态同样只结算一次，结论落 false
     */
    @Test
    void failedTerminalCallbackSettlesAsFailure() {
        engine.settleResult = true;
        commandApi.status = "TIMED_OUT";
        commandApi.errorMessage = "设备无响应";

        dispatcher.deviceCommandSignal(commandRow());

        assertEquals(1, engine.settleCalls);
        assertEquals(StepOutcome.Kind.FAILED, engine.lastOutcome.getKind());
        assertEquals("设备无响应", engine.lastOutcome.getErrorMessage());
        assertEquals(Boolean.FALSE, signals.last.getSuccess());
    }

    /**
     * 命令还在路上：不落事件、不结算。这条钉住「轮询不能伪造事实」——
     * 扫描器每几秒看一次快照，看到的不是一次回调
     */
    @Test
    void waitingStatusRecordsNothing() {
        commandApi.status = "WAITING";

        dispatcher.deviceCommandSignal(commandRow());

        assertEquals(0, inbox.events.size());
        assertEquals(0, engine.settleCalls);
        assertEquals(0, signals.inserts);
    }

    /**
     * 已经结算过：连事件都不再落。重复通知不能把「收到 1 条」变成「收到 2 条」
     */
    @Test
    void duplicateCallbackRecordsNothing() {
        commandApi.status = "SUCCEEDED";
        signals.existing = true;

        dispatcher.deviceCommandSignal(commandRow());

        assertEquals(0, inbox.events.size());
        assertEquals(0, engine.settleCalls);
        assertEquals(0, signals.inserts);
    }

    /**
     * 非终态回调：落一条 terminal=false 的事件，但绝不结算。
     * 这是「一条命令回调多次」的修复点——改造前这种回调在设备域就被丢了
     */
    @Test
    void progressCallbackRecordsEventWithoutSettling() {
        String body = "{\"method\":\"move\",\"progress\":40}";

        assertTrue(dispatcher.deviceCommandProgress(7L, body));

        assertEquals(1, inbox.events.size());
        StepEvent event = inbox.events.get(0);
        assertFalse(event.terminal());
        assertEquals(null, event.success());
        assertTrue(event.eventKey().startsWith("devicecommand_progress_"));
        assertEquals(0, engine.settleCalls);
        assertEquals(0, signals.inserts);
    }

    /**
     * 报文为空时不留事件：空报文派生不出幂等键，硬留会把所有空回调挤成一条
     */
    @Test
    void blankProgressBodyIsIgnored() {
        assertFalse(dispatcher.deviceCommandProgress(7L, "  "));
        assertEquals(0, inbox.events.size());
    }

    /**
     * 非 JSON 报文（XML / 表单）也要能落库：payload 是 json 列，
     * 原样塞会被 MySQL 拒，事件就白记了
     */
    @Test
    void nonJsonProgressBodyIsWrapped() {
        dispatcher.deviceCommandProgress(7L, "<status>moving</status>");

        assertEquals(1, inbox.events.size());
        assertTrue(inbox.events.get(0).payload().startsWith("{\"raw\""));
    }

    // ==================== 设备命令回报兜底超时 ====================

    /**
     * 回报超时：结算成失败，且明确声明不可重试。
     *
     * <p>这是本域最重要的一条断言。设备已经受理了命令，流程侧再重发一次，
     * 就是让同一个物理动作执行两遍（酶标仪重读一板、机械臂重抓一管），
     * 代价比「这单判失败、人工来看一眼」大得多。</p>
     */
    @Test
    void commandTimeoutSettlesAsNonRetryableFailure() {
        engine.settleResult = true;
        commandApi.status = "WAITING";

        dispatcher.deviceCommandTimeout(commandRow());

        assertEquals(1, engine.settleCalls);
        assertEquals(StepOutcome.Kind.FAILED, engine.lastOutcome.getKind());
        assertFalse(engine.lastOutcome.isRetryable(), "设备已受理，重发就是重复执行物理动作");
        assertEquals(1, signals.inserts);
        assertEquals(Boolean.FALSE, signals.last.getSuccess());
        assertTrue(signals.last.getSignalId().startsWith("devicecommand_timeout_"));
        assertEquals(0, inbox.events.size(), "超时不是「收到过什么」，不能伪造一条事件");
    }

    /**
     * 扫描读到超时、真正结算之间，命令刚到终态：让正常结算路径赢。
     * 少了这一道，「设备按时回报」会被记成超时。
     */
    @Test
    void commandTimeoutYieldsToLateTerminalCallback() {
        engine.settleResult = true;
        commandApi.status = "SUCCEEDED";

        dispatcher.deviceCommandTimeout(commandRow());

        assertEquals(1, engine.settleCalls);
        assertEquals(StepOutcome.Kind.SUCCESS, engine.lastOutcome.getKind(), "迟到的成功不能被记成超时");
        assertEquals("devicecommand_7", signals.last.getSignalId());
    }

    /**
     * 行已经不是 WAITING 了（回调先一步结算）：不再重复收口
     */
    @Test
    void commandTimeoutSkipsRowAlreadySettled() {
        FlowStepExecutionDO done = commandRow();
        done.setStatus("SUCCESS");
        timeoutRow = done;

        dispatcher.deviceCommandTimeout(commandRow());

        assertEquals(0, engine.settleCalls);
        assertEquals(0, signals.inserts);
    }

    /**
     * 信号编号必须带轮次与尝试：循环第 2 轮的超时不能被第 1 轮顶掉
     * （`deviceTaskTimeout` 用 `selectLatestAttempt(..., 0)` 踩过这个坑）
     */
    @Test
    void commandTimeoutSignalIdCarriesIterationAndAttempt() {
        engine.settleResult = true;
        commandApi.status = "WAITING";
        FlowStepExecutionDO second = commandRow();
        second.setIterationNo(2);
        second.setAttempt(3);
        timeoutRow = second;

        dispatcher.deviceCommandTimeout(second);

        assertEquals("devicecommand_timeout_1_node_a_2_3", signals.last.getSignalId());
    }

    /**
     * 运行已经取消：没有推进的意义
     */
    @Test
    void commandTimeoutStopsWhenExecutionNotRunning() {
        executionStatus = "CANCELLED";
        commandApi.status = "WAITING";

        dispatcher.deviceCommandTimeout(commandRow());

        assertEquals(0, engine.settleCalls);
        assertEquals(0, signals.inserts);
    }

    // ==================== 循环内信号定位 ====================

    /**
     * 循环体第 2 轮的人工确认必须生效。
     *
     * <p>两处都得对：找行不能写死 {@code iterationNo=0}（否则第 2 轮的行根本查不到），
     * 信号编号也不能只带到 attempt（每轮重来时 attempt 都回到 1，编号会撞上第 1 轮，
     * 被当成重复信号直接丢掉）。</p>
     */
    @Test
    void manualSignalWorksInSecondIteration() {
        engine.settleResult = true;
        FlowStepExecutionDO loopRow = new FlowStepExecutionDO();
        loopRow.setExecutionId(1L);
        loopRow.setNodeId("node_a");
        loopRow.setStatus("WAITING");
        loopRow.setWaitingFor("MANUAL");
        loopRow.setIterationNo(2);
        loopRow.setAttempt(1);
        waitingRow = loopRow;

        assertTrue(dispatcher.manualSignal(1L, "node_a", true, "已核对", "tester"));

        assertEquals("manual_1_node_a_2_1", signals.last.getSignalId(),
                "信号编号要带轮次，否则第 2 轮会被第 1 轮顶掉");
        assertEquals(1, engine.settleCalls);
        assertEquals(StepOutcome.Kind.SUCCESS, engine.lastOutcome.getKind());
    }

    /**
     * 循环体第 2 轮的定时唤醒同样要生效
     */
    @Test
    void timerSignalWorksInSecondIteration() {
        engine.settleResult = true;
        FlowStepExecutionDO loopRow = new FlowStepExecutionDO();
        loopRow.setExecutionId(1L);
        loopRow.setNodeId("node_a");
        loopRow.setStatus("WAITING");
        loopRow.setWaitingFor("TIMER");
        loopRow.setIterationNo(2);
        loopRow.setAttempt(1);
        waitingRow = loopRow;

        dispatcher.timerSignal(1L, "node_a", 1);

        assertEquals("timer_1_node_a_2_1", signals.last.getSignalId());
        assertEquals(1, engine.settleCalls);
    }

    private static FlowStepExecutionDO commandRow() {
        FlowStepExecutionDO row = new FlowStepExecutionDO();
        row.setId(9L);
        row.setExecutionId(1L);
        row.setNodeId("node_a");
        row.setStatus("WAITING");
        row.setWaitingFor("DEVICE_COMMAND_CALLBACK");
        row.setAttempt(1);
        row.setIterationNo(0);
        row.setCommandId(7L);
        return row;
    }

    private FlowStepExecutionMapper waitingStepMapper() {
        FlowStepExecutionDO row = new FlowStepExecutionDO();
        row.setStatus("WAITING");
        row.setWaitingFor("DEVICE_CALLBACK");
        row.setAttempt(1);
        row.setIterationNo(0);
        row.setNodeId("node_a");
        return proxy(FlowStepExecutionMapper.class, (method, args) -> {
            if ("selectLatestAttempt".equals(method.getName())) {
                return row;
            }
            if ("selectWaitingByCommandId".equals(method.getName())) {
                return commandRow();
            }
            // 人工 / 定时 / 设备任务 / 子流程都改成按「等待状态 + 节点」定位，
            // 不再写死 iterationNo=0；这里回放测试摆好的那一行
            if ("selectWaitingByNode".equals(method.getName())) {
                return waitingRow != null ? waitingRow : row;
            }
            // 超时收口前要重读一次最新状态；这里回放测试自己摆好的那一行
            if ("selectById".equals(method.getName())) {
                return timeoutRow == null ? commandRow() : timeoutRow;
            }
            return defaultValue(method.getReturnType());
        });
    }

    private FlowExecutionMapper executionMapper() {
        return proxy(FlowExecutionMapper.class, (method, args) -> {
            if ("selectById".equals(method.getName())) {
                FlowExecutionDO execution = new FlowExecutionDO();
                execution.setId(1L);
                execution.setStatus(executionStatus);
                return execution;
            }
            return defaultValue(method.getReturnType());
        });
    }

    private static <T> T proxy(Class<T> type, Call call) {
        Object proxy = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (unused, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> type.getSimpleName();
                            case "hashCode" -> System.identityHashCode(unused);
                            case "equals" -> unused == args[0];
                            default -> null;
                        };
                    }
                    return call.invoke(method, args);
                });
        return type.cast(proxy);
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        return null;
    }

    @FunctionalInterface
    private interface Call {
        Object invoke(java.lang.reflect.Method method, Object[] args);
    }

    private static final class TaskDouble extends FlowDeviceTaskService {
        private boolean finishResult;
        private boolean timeoutResult;
        private int finishCalls;

        @Override
        public FlowDeviceTaskDO selectByTaskNo(String taskNo) {
            FlowDeviceTaskDO task = new FlowDeviceTaskDO();
            task.setTaskNo("task_1");
            task.setCallbackToken("token");
            task.setExecutionId(1L);
            task.setNodeId("node_a");
            task.setAttempt(1);
            task.setIterationNo(0);
            return task;
        }

        @Override
        public boolean matchesToken(FlowDeviceTaskDO task, String callbackToken) {
            return "token".equals(callbackToken);
        }

        @Override
        public boolean finish(String taskNo, boolean success, String resultJson, String errorMessage) {
            finishCalls++;
            return finishResult;
        }

        @Override
        public boolean timeout(Long executionId, String nodeId, Integer attempt) {
            return timeoutResult;
        }
    }

    private static final class EngineDouble extends FlowExecutionEngine {
        private boolean settleResult;
        private int settleCalls;
        private StepOutcome lastOutcome;

        @Override
        public boolean settle(FlowStepExecutionDO row, StepOutcome outcome) {
            settleCalls++;
            lastOutcome = outcome;
            return settleResult;
        }
    }

    /**
     * 设备命令契约替身。状态由每个用例指定，其余按真实 DTO 填写
     */
    private static final class CommandDouble {
        private String status = "SUCCEEDED";
        private String errorMessage;

        private DeviceCommandApi proxy() {
            return FlowSignalDispatcherTest.proxy(DeviceCommandApi.class, (method, args) -> {
                if ("getResult".equals(method.getName())) {
                    DeviceCommandResultDTO dto = new DeviceCommandResultDTO();
                    dto.setCommandId(7L);
                    dto.setCommandNo("cmd_7");
                    dto.setStatus(status);
                    dto.setSuccess("SUCCEEDED".equals(status));
                    dto.setOutputJson("{\"weight\":0.97}");
                    dto.setErrorMessage(errorMessage);
                    return dto;
                }
                return defaultValue(method.getReturnType());
            });
        }
    }

    /**
     * 事件收件箱替身。只记内存，方便断言「到底落了哪几条事实」
     */
    private static final class InboxDouble extends StepEventInbox {
        private final List<StepEvent> events = new ArrayList<>();

        @Override
        public boolean accept(StepEvent event) {
            return events.add(event);
        }

        @Override
        public List<StepEvent> listRound(Long executionId, String nodeId, int iterationNo, int attempt) {
            return List.copyOf(events);
        }

        @Override
        public int countRound(Long executionId, String nodeId, int iterationNo, int attempt) {
            return events.size();
        }
    }

    private static final class SignalDouble {
        private int inserts;
        private boolean existing;
        private FlowStepSignalDO last;

        private FlowStepSignalMapper mapper() {
            return proxy(FlowStepSignalMapper.class, (method, args) -> {
                if ("selectBySignalId".equals(method.getName())) {
                    return existing ? FlowStepSignalDO.builder().signalId("x").build() : null;
                }
                if ("insert".equals(method.getName()) && args != null && args[0] instanceof FlowStepSignalDO row) {
                    inserts++;
                    last = row;
                    return 1;
                }
                return defaultValue(method.getReturnType());
            });
        }
    }

}
