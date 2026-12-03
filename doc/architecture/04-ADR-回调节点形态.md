# ADR-04 · 回调节点形态：单节点两阶段，还是拆成两个节点

> 状态：**已采纳**
> 日期：2026-12-01
> 决策范围：`device.command` / `device.task` 这类「发出去 → 等结果回来」的节点，在流程图与数据模型上长什么样
> 收口的文档：`doc/15-异步回调节点设计.md`（推荐单节点两阶段）、`doc/17-节点完成语义与扇出架构.md`（推荐拆两个节点）——两份互相矛盾且都没有失效标注，本文给出结论
> 相关条目：`doc/architecture/03` 的 **X1（超时主权双无）**、**F4（device.command 无流程侧超时）**、**F05（配置可触发重复下发物理命令）**

---

## 一、问题陈述

一个回调节点要完成两件事：**把命令发出去**，**等结果回来**。这两件事的超时性质完全不同：

| 阶段 | 等多久 | 超时归谁 | 改造前的字段 |
|---|---|---|---|
| 受理（下发请求走通、设备接受） | 秒级 | 设备域 | `ctx.getTimeoutMs()` |
| 执行（物理动作本身跑多久） | 分钟级 | 设备协议 | `callback_timeout_sec` |
| **回报（等不到回调）** | **分钟～小时级** | **流程兜底** | **无** ← 这就是 X1 |

三种量级，只有一个字段。结果必然是「要么太短误杀，要么太长挂死」，两端都以为对方会兜底。

问题不在「节点该拆几个」，而在于：**流程侧根本没有一个属于「回报」的超时字段**。拆节点也好、加阶段也好，首先要补的是这个字段的归属。

---

## 二、三个候选形态

| 形态 | 图 | 数据 | 一句话 |
|---|---|---|---|
| **ATOMIC** | 1 个节点 | 1 行 `flow_step_execution` | 现状。同步调一次，成败立判 |
| **TWO_PHASE** | 1 个节点 | 1 行，用 `phase` 区分「已下发 / 在等待」 | 节点不拆，阶段在行内显式化 |
| **SPLIT** | 2 个节点：`send` + `await` | 2 行 | 责任边界最清楚，图最复杂 |

---

## 三、决策

**回调节点保持单节点（不拆）。阶段语义用「回报兜底超时」落地，不新增 `phase` 列。**

具体三条：

1. **`device.command` / `device.task` 都是单节点**，`CompletionMode.CALLBACK`，图上不出现 `await` 节点。
2. **超时归属唯一**：设备侧拥有「执行超时」主权（它懂协议），流程侧拥有「回报兜底」主权，且取值**比设备侧大一个量级**——这正是 03 里 X1 的修法原文。
3. **超时后绝不重发**。设备已受理，重发等于让同一物理动作执行两次（酶标仪重读一板、机械臂重抓一管）。判失败、走 DEAD 或补偿分支，由人决定补做还是作废。

新增机制只有一个接口钩子：

```java
// StepTypeDescriptor
default long awaitTimeoutMs(Object config) { return 0; }   // 0=未声明 / <0=显式不设兜底
```

引擎在落 WAITING 时调用它取回报兜底；类型没声明（返回 0）则退回节点执行超时，**保持改造前的历史行为不变**。`device.command` 覆写它，默认 30 分钟，可由节点配置 `awaitTimeoutSec` 覆盖（流式跑管 5 分钟、液相梯度 2 小时、过夜孵育配 0 表示一直等）。

---

## 四、为什么最终没有加 `phase` / `dispatched_at` / `dispatch_count` / `await_count`

这是本文最重要的一节。**决策前我以为要加这五列，核实实现后撤回了**，理由是三条代码事实。

### 4.1 核实到的事实：流程侧不存在「已下发但未受理」的停留态

`DeviceHttpService.invoke()`（`boheng-module-device`）的执行顺序是：

```
① deviceCommandService.open(...)            建命令行
② if (callback) markWaitingCallback(...)    先转 WAITING + 发回调令牌
③ deviceHttpGateway.invoke(...)             ← HTTP 往返，同步阻塞在这一行
④ if (callback) acceptCallback(...)         受理成功 → status=WAITING, success=true
⑤ catch (RuntimeException) → fail(...) → rethrow   HTTP 失败 → 命令置失败并抛出
```

也就是说：

- 走到 ④ → `send()` 返回 `status=WAITING, success=true` → 流程落 WAITING。**此刻设备一定已经收到请求了**
- 走到 ⑤ → `send()` 抛异常 → `DeviceCommandApiImpl` 收口成 `success=false` → 流程走 `StepOutcome.failed`，**这是同步失败路径，不是等待路径**

结论：**流程侧一旦落下 `waiting_for=DEVICE_COMMAND_CALLBACK`，下发就已经确认成功。** `phase` 列落地后永远只会被写成 `AWAITING`，`DISPATCHED` 永远不出现，`dispatch_count` 恒为 1。

### 4.2 加了会违反本仓库自己定的规矩

`sql/mysql/flow-completion-v1.sql:10` 写着：

> 每列都有明确写入方，不留「DDL 有列、代码不写」的死列

`doc/architecture/README.md` 判据 **P5** 也写着：

> DDL 有列而 DO 无字段 = 该列永远写不进、读不出。新增预留列时，必须在 DO 注释里标"无读取方，预留"

五列里有四列没有真实写入方（`phase` 写不出 `DISPATCHED`、`dispatched_at` 恒等于 `started_at`、`dispatch_count` 恒为 1、`await_count` 无消费方），加进去就是自己立的规矩自己破。

### 4.3 唯一真需要的那一列，已经有地方放了

`await_deadline` 想表达的是「回报兜底截止」，而 `flow_step_execution.deadline_at` 的现行语义就是「等待截止时刻」（TIMER / DEVICE_CALLBACK / EXTERNAL_CONFIRMATION 都在用它）。同一个语义不需要两列。

真正缺的不是列，是**取值来源**——这正是 `awaitTimeoutMs()` 钩子解决的问题。

> 附一条：`doc/15 §4.5` 第 4 项「`FlowExecutionEngine.deadlineOf` 补 `DEVICE_COMMAND_CALLBACK` 分支（当前缺失，X1）」是本 ADR 直接落地的那一条。它和五列是两件事，前者是缺口，后者是实现方式的一种猜测。

---

## 五、为什么 `SPLIT` 只给扇出，不做默认

`doc/17` 推荐默认 `SPLIT` 的理由是「send 与 await 责任边界唯一，避免重复下发入口」。逐条对一下：

| doc/17 的论据 | 单节点是否满足 | 说明 |
|---|---|---|
| 责任边界唯一 | ✅ | 下发入口只有一个：`DeviceCommandStepType.execute`。它内部走 `DeviceCommandApi.send`，`uk_source(tenant_id, source_type, source_ref)` 幂等，重复提交只会回放原命令 |
| 避免超时后误重发 | ✅ | 由「超时结算 `retryable=false`」保证，与拆不拆节点无关 |
| 失败可重试 | ✅ | 同步失败时设备尚未受理，`StepOutcome.failed(msg, retryable)` 照常可重试；重试 attempt+1 → `sourceRef` 变化 → 生成新命令，不会撞幂等 |
| 图更好读 | ❌ | 单节点更短。一个「发一条等一个结果」的动作拆成两跳，`await` 上没有业务含义 |

反过来，`SPLIT` 有两个实打实的代价：

1. **存量图全要动**。现在所有 `device.command` 节点都是单节点，改默认形态等于给每条已发布流程插一跳，`flow_node` / `flow_edge` 都要迁移。
2. **`await` 节点没有自己的配置**。它的 `deviceCode` / `actionCode` / 超时都来自上一个节点，等于把一份配置复制两个节点、再靠 `nodeId` 约定关联——这是比「隐式阶段」更难维护的隐式契约。

**`SPLIT` 真正的用武之地是扇出**：一台仪器一次下发、回来 4 个样本的结果（`doc/16`），或者一次下发后要收多条独立结论（`doc/17` 的 `COMPLETION_RULE=COUNT/ALL_OF`）。那种节点需要「等 N 条、可提前收口、可部分失败」，才值得在图上单独画一个 `await`。

---

## 六、后果

### 正面

- **X1 与 F4 同时关闭**：`DEVICE_COMMAND_CALLBACK` 首次拥有流程侧兜底，设备不回也不会挂死。
- **超时语义分层**：受理（秒）/ 执行（分钟，设备侧）/ 回报（分钟～小时，流程侧），三者不再挤一个字段。
- **零 DDL、零图表迁移**：只加一个接口默认方法和一个配置字段，存量节点行为不变（未声明 → 退回节点超时）。
- **`DEVICE_CALLBACK`（`device.task`）顺带受益**：`deadlineOf` 统一走 `awaitTimeoutOf`，将来给 `device.task` 声明回报兜底不需要再改引擎。

### 负面（明确接受）

- **「设备还在跑，流程已判失败」会真实发生**。迟到的回调仍会落 `flow_step_event` 留下事实、审计查得到，但不再推进图。这是刻意选的：另一头是「一条流程挂几天没人知道」，更贵。
- **重发只能人工**。回报超时后没有自动重发，只能人看页面决定补做。对无人值守产线这是个真成本，等「设备侧能回答『我还在跑吗』」之后再谈自动重发（见下）。
- **默认 30 分钟是拍的**。没有设备侧的 `callback_timeout_sec` 数据支撑，第一批设备接上后应按实测分布校准。

---

## 七、什么情况下重启这个决策

以下任一成立，本 ADR 需要重新评估：

1. **设备域支持异步派发**——`send` 立即返回、HTTP 由派发线程稍后执行。那时流程侧才会真的出现 `DISPATCHED` 停留态，`phase` / `dispatch_count` 才有写入方。
2. **设备侧能回答「我还在跑吗」**——有可靠的进度查询（POLL 模式落地），回报超时后可以「先查一次再决定」，自动重发才安全。
3. **扇出需求出现**——一机多结果，`SPLIT` 从「可选」变成「必须」。

第 1 条如果发生，`phase` 列的语义在本 ADR 已经定义好（`DISPATCHED` 可重发 / `AWAITING` 不可重发），届时直接加列，不需要重新讨论。

---

## 八、落地清单（已完成）

| # | 文件 | 改动 |
|---|---|---|
| 1 | `StepTypeDescriptor` | 新增 `awaitTimeoutMs(Object config)`：`0`=未声明、`<0`=显式不设兜底 |
| 2 | `DeviceCommandConfig` | 新增 `awaitTimeoutSec`（秒，可空） |
| 3 | `DeviceCommandStepType` | 覆写 `awaitTimeoutMs`：默认 30 分钟，配置可覆盖，上限 24 小时 |
| 4 | `FlowExecutionEngine.deadlineOf` | 补 `DEVICE_COMMAND_CALLBACK` 分支；三类等待统一走 `awaitTimeoutOf`，未声明则退回节点超时 |
| 5 | `FlowExecutionSweeper` | 设备命令分支：先查终态，再判回报兜底，到点调 `deviceCommandTimeout` |
| 6 | `FlowSignalDispatcher.deviceCommandTimeout` | 新增。重新读行状态 → 再查一次命令终态 → `settle(failed, retryable=false)`；信号编号带 `iterationNo + attempt`，不在循环/重试里互相顶掉 |
| 7 | `FlowConstants` | 新增 `DEFAULT_AWAIT_TIMEOUT_MS`（30 分钟）、`MAX_AWAIT_TIMEOUT_MS`（24 小时） |
| 8 | `FlowExecutionSweeper` 类注释 | 补第 ③ 条职责「只查不发」 |

**不做**：`flow_step_execution` 不加任何列（理由见第四节）。

---

## 九、与既有文档的关系

| 文档 | 处理 |
|---|---|
| `doc/15-异步回调节点设计.md` | **保留，不删**。它的两难分析、三问判据、§5「一条命令回调多次」仍然有效，且是本文的推理起点。仅在其顶部加指向本文的横幅——它的 §4.1 数据模型（五列）**未采纳**。 |
| `doc/17-节点完成语义与扇出架构.md` | §五「推荐默认 SPLIT」改为「推荐默认单节点；SPLIT 仅用于扇出」。其余（事件/信号分离、`CompletionSpec`×`FanoutSpec` 正交）不受影响，是本文的前提。 |
| `doc/19-flow模块修改蓝图.md` | F1.3 的 `SPLIT` 范围从「默认形态」降级为「扇出专用」，不再是所有回调节点的前置改造。 |
| `doc/architecture/03` | X1 / F4 标记完成；F05 的处置说明改为「超时结算 `retryable=false`」，而不是「覆写 `StepTypeDescriptor.retryable()`」——后者是**类型级**开关，会连同步失败后的正常重试一起禁掉，粒度太粗。 |

---

## 十、一条被否决的替代方案（记录以免重走）

**用 `StepTypeDescriptor.retryable()` 覆写为 `false` 来封 F05。**

看起来干净：`device.command` 永远不重试，物理动作绝不会重复执行。但这是**类型级**开关，`FlowExecutionEngine:544` 的判断是：

```java
if (row.getAttempt() < maxAttempts && isRetryable(node) && outcome.isRetryable())
```

`isRetryable(node)` 为 `false` 时短路，**连「HTTP 没连上、设备根本没收到」这种安全重试也一起禁掉**。设备网络抖一下就永久失败，比重复执行更常见也更伤。

正确粒度是**结果级**：单次失败的 `StepOutcome.failed(msg, retryable)` 里带可重试性，由设备和本域分别声明。所以本 ADR 只让「回报超时」这一种失败带 `retryable=false`，其余保持设备给的结论。
