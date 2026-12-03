# 19 · Flow 模块修改蓝图

> 基线 `8f53a5e` + 本轮已落地（见 `doc/17` 第〇节）
> 定位：**只谈 flow 模块及其对内对外契约**。平台级（五域、横向能力）规划见 `doc/14`。
> 现状证据均为本文写作时（2026-12-01）实际 grep 结果，不是回忆。

---

## 〇、一页结论

**家底**：173 个类 / 12 张表 / 13 种步骤能力 / 前端 7 个页面目录。
引擎骨架是完整的——定义冻结 → DAG 调度 → CAS 结算 → 信号收件 → 超时扫描，这条链路能跑通。

**缺的不是功能，是三件事**：

| 缺什么 | 一句话 | 后果 |
| --- | --- | --- |
| **可靠性** | 11 个 P0 一个没修 | 真机现场跑不通，跟架构好坏无关 |
| **可声明性** | 「怎么算完」「派几个下游」藏在代码里 | 加一种场景就得改引擎，配置表达不出来 |
| **可拦截性** | 谁能调 flow 没有答案（无 `flow-api`） | transport 直连 6 处实现类，改 flow 就崩 transport |

**五条线，只有一条硬依赖**：F1（完成语义）必须等 F0 的 G-05（循环内信号定位）修完，
否则「循环 + 等回调」这个组合永远测不通——而这正是「一个机器出 4 个样本」的基础场景。

**工期**：单人串行约 6 周，两人并行约 3.5 周（F2 与 F3 互不依赖，可并行）。

---

## 一、现状盘点

### 1.1 按层看（有什么 / 缺什么）

| 层 | 已有资产 | 状态 |
| --- | --- | --- |
| **定义层** | `flow_definition` / `flow_node` / `flow_step`（能力目录） | 完整。v3 起「能力 × 编排」正交，控制类节点不入能力目录 |
| **冻结层** | `PipelineGraph` + `FlowDraftAssembler` + checksum | ⚠ G-11：每轮重新查库、checksum 从不校验 |
| **运行层** | `flow_execution` / `flow_step_execution` / `flow_step_signal` / `flow_step_event`（本轮新增）/ `flow_branch_decision` / `flow_execution_context` | 骨架完整，事件表刚接上 |
| **能力层** | 13 种：`device.command` / `device.task` / `bean.invoke` / `script` / `route` / `loop` / `subflow` / `timer.wait` / `manual.task` / `notification` / `validate` / `external.callback`（+ `FlowDispatchAction`/`FlowRouteAction` SPI） | 覆盖够用，缺 `ALL_OF` 汇聚与流式扇出 |
| **信号层** | `FlowSignalDispatcher`（609 行）/ `StepEventInbox` / `CompletionEvaluator` / `FlowExecutionSweeper` | 事件与结论已分离；判据只实现 `TERMINAL` |
| **契约层** | `wms-api` / `device-api` 已依赖；**无 `flow-api`** | ⚠ A-01：外部无法「按契约」调 flow |
| **前端** | `definition` / `design` / `designer` / `execution` / `preview` / `relation` / `step` | 运行详情页缺「收到 3/5」这类事件视图 |

### 1.2 三个「声明了但没人读」的钩子（最重要的机会）

| 钩子 | 声明位置 | 消费点 | 含义 |
| --- | --- | --- | --- |
| `StepTypeDescriptor.role()` | `engine/type/StepTypeDescriptor.java:25` | **0 处** | 调度器靠硬编码字符串判控制类 |
| `StepTypeDescriptor.completionMode()` | 同上 `:31` | **0 处** | 完成方式全靠执行器自己返回 `StepOutcome` |
| `CompletionMode` 枚举 | `enums/CompletionMode.java` | **0 处** | `SYNC/CALLBACK/SIGNAL/TIMER/CHILD` 五值闲置 |

这三处是**最便宜的改造入口**：钩子已经画好了，把线接上就行，不用新增表、不用改前端。
下面 F1 的第一步就压在这里。

---

## 二、五条主线

### F0 · 止血（P0 11 项）—— 不做完，后面全是空转

**目标**：真机现场能跑通「下发 → 回调 → 结算 → 推进」的最小闭环，且不丢数据。

| 编号 | 缺陷 | 位置（实测） | 修法 |
| --- | --- | --- | --- |
| G-01 | 默认回调地址 `/api/callback/{commandNo}` 无路由 | `DeviceCallbackController.java` **整文件 132 行注释** | 恢复路由；与 `VendorOnResponseController` 并存（前者带令牌、后者厂商写死） |
| G-02 | 4000 字截断发生在判定与解析**之前** | `DeviceHttpGateway:42 BODY_LIMIT=4000`、`:188 substring` | 截断只用于**日志**；判定/解析/落库走全文。正文上限交给 `max_allowed_packet` + 显式超限报错 |
| G-03 | 收尾扫整表 `any(FAILED)` | `FlowExecutionEngine.checkFinish:1013` | 按「节点是否还有非终态行」判，不看历史 attempt |
| G-04 | `DEVICE_COMMAND_CALLBACK` 无 deadline | `FlowExecutionSweeper:121` 只调 `deviceCommandSignal`，不查 `deadline_at` | 进等待时算 deadline（三个时间窗分开：受理秒级/执行分钟级/回报小时级）；超时按 `FAILED` 结算并写 `signal.missing` |
| G-05 | 循环第 2 轮起收不到信号 | `selectLatestAttempt(...,0)` **5 处**：`FlowSignalDispatcher:119,250,290,324`、`FlowExecutionEngine:943` | 统一改成「按 waiting 状态 + 最大 iteration」定位；`0` 这个魔法值全部消灭 |
| G-06 | 子流程汇合竞态 | `FlowExecutionEngine.driveSubflow`：`start(child)` 在 `row.setStatus(WAITING)` **之前** | 先置 WAITING 提交，再逐个 start。子流程秒完也不会丢信号 |
| G-07 | `result_mode=POLL` 当同步 | `DeviceHttpService` | 按 `result_mode` 分派；POLL 必须进等待，不能拿「已受理」当「已完成」 |
| G-08 | `errorType` 恒 `TRANSPORT` | `DeviceCommandApiImpl` catch 分支 | 按异常类型分类，`retryable` 才有意义（关系到 F2 的重发策略） |
| G-09 | 中断命令批量改 FAILED 且不发事件 | `DeviceCommandSweeper:96 failStaleAcquired` | 逐条改并发 `DeviceCommandCompletedEvent`，流程侧才能推进 |
| G-10 | `validate` 节点分支 NPE | `BranchResolver` + `StepTypeRegistry.isControlType` | `validate` 纳入控制类判定；`isControlType` 改为读 `role()`（顺手接上 1.2 的钩子） |
| G-11 | 冻结图不冻结 | `PipelineGraph` / `FlowDefinitionServiceImpl.rollbackDraft` | 冻结图按 `definitionId+version+checksum` 缓存；启动与推进各校验一次 checksum；运行中版本禁止回滚 |

**出口判据**（5 个可自动化用例，缺一不算完）：
1. 回 8KB 测量报文 → `device_measurement` 有值（不是空）
2. 第 1 次失败、第 2 次成功 → 运行 `SUCCESS`（不再 `FAILED`）
3. 循环第 2 轮的人工确认能推进
4. 子流程 1 秒内完成 → 父节点不挂起
5. 命令永不到终态 → 按 deadline 超时结算，`signal.missing` 有值

**工期**：5 天（单人）。**这是唯一一条「不修就没法验证后面所有东西」的线。**

---

### F1 · 完成语义闭环（进行中，本轮已起地基）

**目标**：让「算不算完」从代码隐式约定变成可声明、可验证、可解释的契约。

#### 已落地（本轮，见 `doc/18`）

事件表 + `CompletionSpec`/`Rule`/`Verdict`/`Evaluator` + `StepEventInbox` + 非终态回调广播 + 样本 INPUT 绑定。

#### F1.1 · 接上闲置钩子（0.5 天，性价比最高）

`specOf(row)` 现在恒返回 `terminal(CALLBACK)`。改成：

```
spec 默认值 = 该节点 stepType 的 StepTypeDescriptor.completionMode()
             → 映射到 CompletionTrigger
```

`CALLBACK → CALLBACK`、`SIGNAL → MANUAL`、`TIMER → TIMER`、`CHILD → CHILD`、`SYNC → SYNC`。
**不用新增表、不用改前端、不改判据逻辑**，只是把「每种步骤类型天然怎么算完」这件事从执行器行为里提取成声明。

出口：`completionMode()` 从 0 处消费变成 1 处消费；`TerminalRule` 的 trigger 与节点类型一致（库里可查）。

#### F1.2 · 五种判据实现（2 天）

按 `CompletionRule` 接口各写一个 `@Component`，注册即生效（`CompletionEvaluator` 已按枚举建索引，重复注册抛异常）：

| 判据 | 用途 | 关键点 |
| --- | --- | --- |
| `COUNT(n)` | 收满 n 条 | 只数条数，成功与否看终态事件的 `success` |
| `ALL_OF(keys)` | 指定键全部到齐 | `missing` 必须能算出「缺哪几条」 |
| `ANY_OF` | 多设备竞速 | 任一到达即完成，其余迟到事件落了也不结算 |
| `THRESHOLD(n)` | 收满 n 条即放行，允许后续继续到 | 与 `COUNT` 的差别只在「结算后是否还收事件」 |
| `CUSTOM(bean)` | 声明式表达不了 | `CompletionContext` 已物理隔离 Mapper/Bean，天然强制纯函数 |

配套：**发布期校验 6 条**（`FlowGraphChecker` 里加），如「`COUNT` 必须有 `expectedCount`」「物理动作类节点禁止配自动重发」。

出口：一条命令 5 次回调——声明 `COUNT(4)` 能等齐，声明 `TERMINAL` 不会被中间回调误放行。

#### F1.3 · `SPLIT` 形态（3 天）

> ⚠️ **降级说明（2026-12-01）**：`SPLIT` 原计划作为回调节点的默认形态，现已定为**扇出专用**，
> 不再是所有回调节点的前置改造。默认形态取「单节点 + 回报兜底超时」，见
> [architecture/04-ADR-回调节点形态.md](architecture/04-ADR-回调节点形态.md)。
> `flow_step_execution.phase` / `dispatched_at` **确认不加**：下发是同步的，流程侧不存在
> 「已下发未受理」停留态，这两列没有写入方。本节其余内容（`send` 不等待、`await` 不发送、
> `await` 进等待前先查事件表）在扇出场景下仍然成立。

`ATOMIC`（现在这样，一个节点一次调度）/ `TWO_PHASE`（下发与等待分离）/ `SPLIT`（拆成 send+await 两个节点行）。

配套三条：`send` 只下发不等待；`await` 只结算不发送（**不重发**）；`await` 进等待前先查事件表（早到竞态消失）。

出口：建表响应慢（30 秒才回）时，`await` 节点能看到 `send` 早就落了事件，不会重新下发。

#### F1.4 · 判据配置落库（2 天）

读 `flow_node.type_config.completion`（JSON），`specOf()` 是唯一读取点——换实现只改一个方法。
前端在节点表单加一个「完成条件」区块，默认值取 `completionMode()`，高级选项展开六种判据。

**F1 合计**：约 7.5 天。出口：`flow_step_signal` 的 `rule/received/expected/missing/reason` 五列全部有真值（现在 `missing` 恒 NULL）。

---

### F2 · 扇出与样本——「一机出 4 个样本，一个个出来」

**目标**：机器不是「一次性给 4 个样本」，而是「一个个出来、一个个进下一设备」，流程要能跟着走。

**现状证据**：`driveSubflow` 一次性 `for (i < plan.size())` 把子流程全建完，然后整批等 `ALL_SUCCESS`/`ANY_SUCCESS`；
`flow_execution_sample` 刚建，只写 `INPUT` 一行。

| 步骤 | 内容 | 为何这个顺序 |
| --- | --- | --- |
| **F2.1** | `DETACHED` 模式：`business_key = sampleId`，每个样本独立跑一条子运行，父节点不等齐 | **先做这个**。它不需要流式，不需要改扇出引擎，只用现成的 `start()` + `business_key` 幂等 |
| **F2.2** | 样本产出回写：`role=OUTPUT` + `seq`，建立「母样本 → 4 个子样本」的谱系连接 | WMS 侧 `SampleApi` 已有派生能力，只是 flow 没回写 |
| **F2.3** | `STREAMING` 模式：每到一个事件派生一个子运行，幂等键用 `eventKey` | 依赖 F1.2 的 `COUNT`/`THRESHOLD`——不然「来一个派一个」没有终止条件 |
| **F2.4** | 汇聚判据接到 `ALL_OF`：父节点等「4 个子运行全终态」，`missing` 说明差哪个 | 依赖 F2.2 的谱系，否则不知道「应该有几个」 |

**出口**：一机出 4 个样本，第 1 个出来后 10 秒内进入下一设备节点（不等后 3 个）；
4 个全出完后父节点收口，`flow_execution_sample` 里有 1 条 INPUT + 4 条 OUTPUT。

**工期**：5 天（F2.1+F2.2 是 2 天，F2.3+F2.4 是 3 天）。

---

### F3 · 契约边界——谁能调 flow

**目标**：让「外部系统 / 其他模块调 flow」有明确答案。

| 步骤 | 内容 | 出口 |
| --- | --- | --- |
| F3.1 | 新建 `boheng-module-flow-api`：只放 `FlowApi`（启动运行 / 查状态 / 取消）+ DTO，**零 Spring** | 模块能被 `delivery-api`/`transport` 依赖而不带实现 |
| F3.2 | `transport` 6 处直连实现类改走 `flow-api` | `grep -rE "import cn\.boheng\.frame\.module\.flow\." transport \| grep -v "\.api\."` 返回 0 |
| F3.3 | ArchUnit 边界测试 + `script/arch-score.sh` | 故意 import 实现类，CI 必红 |

**工期**：3 天。**可与 F2 并行**（改的是不同文件，冲突面很小）。

---

### F4 · 运维与证据

**目标**：出事能查、能重放、能对外说清。

| 项 | 内容 | 依赖 |
| --- | --- | --- |
| F4.1 | 运行详情页加「事件时间线」：每节点收到几条、`terminal` 与否、`reason` 一句话 | F1 |
| F4.2 | 重放：`CompletionContext` 只吃事件+配置（C3），天然支持「拿历史事件重跑判据」验结论 | F1.2 |
| F4.3 | 错误人工处置：`RESOLVED/IGNORED/WAITING_*` 现在零写入（E-05） | 无 |
| F4.4 | 对外 OpenAPI：`/open-api/v1/executions` + `Idempotency-Key` | F3 |

**工期**：4 天。**放在最后**——前面没稳，证据层只是给错误结论做归档。

---

## 三、顺序与依赖

```
F0 止血（5d）───▶ F1 完成语义（7.5d）───▶ F2 扇出样本（5d）───▶ F4 运维证据（4d）
                        │
                        └── 可与 F3 契约边界（3d）并行
```

**唯一硬依赖**：F1 → 需要 F0 的 G-05（循环内信号定位）。
理由：F1 的判据要按 `iteration_no + attempt` 定位本轮事件，而 G-05 不修，第 2 轮的事件会被记到第 1 轮的行上，
判据数出来的数就是错的——**先修定位，再谈判据**。

**其余全是软的**：F2 可以只做 F2.1（不碰判据）；F3 与谁都无关；F4 放最后。

---

## 四、每阶段验收（都能被第三方独立验证）

| 阶段 | 验证动作 | 期望 |
| --- | --- | --- |
| F0 | 造 5 个用例（见 F0 出口判据） | 5 绿 |
| F1.1 | `grep -rn "completionMode()" --include=*.java` | 消费点从 0 变 ≥1；库里 `signal.rule` 与节点类型对应 |
| F1.2 | 一条命令 5 次回调，节点声明 `COUNT(4)` | 第 4 条到达即结算，第 5 条作为事件留下但不再结算 |
| F1.3 | 建表响应 30 秒 | `await` 不重发，事件在 `send` 之后到达也能结算 |
| F2.1 | 一机 4 样本 | 第 1 个 10 秒内进下一节点 |
| F2.4 | 同上，等 4 个全完 | 父节点收口，`missing` 为空 |
| F3.2 | `grep` 命令 | 返回 0 |
| F4.1 | 打开运行详情 | 每节点「收到 3/5」可见，点开有 `reason` |

---

## 五、明确不做（避免范围失控）

| 不做 | 理由 |
| --- | --- |
| 拆微服务 | 单进程是对的，问题不在部署形态 |
| 引 MQ | 事件表 + 轮询够用；MQ 是规模问题不是架构问题 |
| 调度求解器 | 先 FIFO + 优先级，没有真实争用数据的求解器都是猜 |
| 可视化流程调试器 | 前端成本远高于收益，事件表 + SQL 已经够排障 |
| 把 `FlowExecutionEngine` 拆成 N 个小类 | 1254 行确实该拆，但**等 F1/F2 打完再拆**——现在拆，等于在动的地基上装修 |

> 最后一条要展开一句：引擎 1254 行、信号分发 609 行，都是该拆的。
> 但 F1/F2 会大幅改动这两处的调用关系，**先拆后改等于返工两遍**。顺序是：F1 → F2 → 拆。
> 拆分方案可以先出（不动代码），大约能拆出 `NodeDispatcher` / `BranchMerger` / `SubflowDriver` / `StepSettler` 四个。

---

## 六、三条风险与对策

| 风险 | 表现 | 对策 |
| --- | --- | --- |
| **F0 的 G-05 是行为改动** | 改「按 iteration 定位」会动到 5 处调用点，测试覆盖薄 | 先补 `FlowSignalDispatcherTest` 的「循环第 2 轮」用例（红），再改（绿）。本轮已有 12 个用例打底 |
| **F1.3 的 SPLIT 会双写节点行** | 老数据没有 `phase`，新旧混跑会错判 | 加列时给默认值 `ATOMIC`，存量全部按 `ATOMIC` 走；只有新配置的节点才进 `SPLIT` |
| **F2 的流式扇出会放大事件量** | 一个批次 96 孔 → 96 条事件 × N 次回调 | `eventKey` 幂等已挡住重复；再加「同节点事件数上限」告警（超限不静默） |

---

## 七、本周就能动手的三件（具体到文件）

按「改动小、收益立现、不阻塞别人」排序：

1. **G-05 一次修完**（半天）：`FlowSignalDispatcher:119,250,290,324` + `FlowExecutionEngine:943`
   五处 `selectLatestAttempt(x, y, 0)` → 统一为「按 waiting 状态 + 最大 iteration」。
   先补一个「循环第 2 轮人工确认」的红用例，再改绿。

2. **`completionMode()` 接进 `specOf()`**（半天）：`FlowSignalDispatcher.specOf` 一行改动 + 一个 `Map`。
   收益：`signal.rule` 立刻有真值，`doc/18` 里标「弱必要」的那几列开始有数据。

3. **`driveSubflow` 调换两行顺序**（两小时）：先 `row.setStatus(WAITING)` 提交再 `start(child)`。
   收益：G-06 消失，子流程秒完不再挂父节点。**这是全篇改动最小、影响最大的一处。**

三件加起来一天到一天半，都是「不加表、不改接口、不动前端」的内部修正。
做完之后，F0 剩下的 8 项可以按上表逐条推。
