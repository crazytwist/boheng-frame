# 设备域与流程域架构基线（as-is）

> 版本：v1.0.0 对应（提交 `8f53a5e`）
> 用途：**执行依据**。改代码前对照本文的判据；排期看 [03-缺陷清单与演进路线.md](03-缺陷清单与演进路线.md)。

---

## 一、这套文档是什么，不是什么

| | 内容 | 位置 |
|---|---|---|
| **是什么** | 两域的**现状**结构、边界契约、以及现状与目标之间的**偏差和缺陷** | 本文 + 01/02/03 |
| **不是什么** | 不是设计方案，不描述"应该长什么样" | 设计在 `.workbuddy/reference/` |
| 与旧文档的关系 | `doc/03-设备域分析.md`、`doc/13-flow模块详细设计.md` 是**介绍性**文档，保留可读 | 本文不重复其内容，只补它们没有的：契约、偏差、缺陷 |

**为什么拆成多个文件**：两域各自都超过一万行代码，塞进一份会变成没人读完的大部头。四个文件对应四种使用场景——理解结构（01/02）、防止越界（本文）、决定做什么（03）。

---

## 二、两域的定位

### 设备域（`boheng-module-device`）

| | |
|---|---|
| **管什么** | 把「业务意图」（动作 + 参数）翻译成厂商协议报文；把厂商应答/回调翻译成「成败结论 + 数据」；命令的生命周期与状态机 |
| **不管什么** | 什么时候调用（流程域）、设备当前能不能用（资源调度域）、数据怎么分析（数据域） |
| **一句话** | 协议适配 + 执行事实记录 |

### 流程域（`boheng-module-flow`）

| | |
|---|---|
| **管什么** | 一次实验的编排：节点、依赖、分支、循环、子流程；把「等待」与「信号」配对推进 |
| **不管什么** | 报文长什么样、设备怎么连、命令为什么失败 |
| **一句话** | 编排 + 信号驱动 |

### 共同事实源

- **设备域**：`device_command` 是"一次调用"的唯一事实源（参数快照 / 报文原文 / 状态 / 关联键 / 令牌摘要）
- **流程域**：`flow_step_execution` 是"一个节点一次尝试"的唯一事实源（`iterationNo + attempt` 唯一）

---

## 三、边界契约

### 3.1 依赖方向（只允许这些）

```
boheng-module-flow ──依赖──> boheng-module-device-api   （契约，零 Spring）
boheng-module-flow ──依赖──> boheng-module-wms-api      （契约）
boheng-server      ──引入──> flow 实现 + device 实现 + wms 实现（同 JVM 装配）
```

**流程域没有依赖 `boheng-module-device` 实现模块**，这一点是正确的，必须保持。

### 3.2 契约清单（`boheng-module-device-api`）

| 契约 | 方法 | 消费方 |
|---|---|---|
| `DeviceApi` | `getDeviceByCode` / `hasEnabledAction` / `listActionCodesByDevice` / `getUsableParamSet` / `selectDevices` | `FlowDefinitionServiceImpl`（发布校验）、`FlowDeviceTaskService`（任务认领）、`FlowExecutionEngine`（参数集解析） |
| `DeviceCommandApi` | `send(DeviceCommandSendReqDTO)` → `DeviceCommandResultDTO` | `DeviceCommandStepType` |
| `DeviceCommandApi` | `getResult(commandId)` | `FlowSignalDispatcher` |
| `DeviceCommandCompletedEvent` | Spring 事件 `(commandId, commandNo, status)` | `DeviceCommandCompletionListener` |
| `DeviceEnums` | 命令状态 / 错误类型等常量 | 流程侧状态判断 |

**反向通知只有一条**：命令终态时 `publishEvent(DeviceCommandCompletedEvent)` → 流程域监听 → `FlowSignalDispatcher.deviceCommandSignal` → `getResult` 取结果 → 引擎结算。流程域**不轮询**设备命令。

### 3.3 禁止项（判据的可执行部分）

| 编号 | 禁止 | 为什么 |
|---|---|---|
| B1 | 流程域 `import ...module.device.` 下除 `api`/`enums`/`api.dto` 之外的任何包 | 绕过契约等于把设备内部模型焊进流程，设备一改流程全崩 |
| B2 | 设备域反向调用流程域任何类 | 设备是"执行单位"，不知道自己在为谁干活 |
| B3 | 在 `controller.open` 以外的包放厂商回调入口 | 平台前缀按包名注入（`**.controller.admin.**` → `/admin-api`），放错位置路径会被改写 |
| B4 | 新增 StepType 时只加 Descriptor 或只加 Executor | 见判据 P4，`validate` 就是反例 |
| B5 | 把"等待"的超时责任同时推给对方（或同时不接） | 见判据 P3。**2026-12-01 已修**：`device.command` 由流程侧收盘（`awaitTimeoutMs` 30 分钟兜底），设备侧仍主执行超时，见 [04-ADR](04-ADR-回调节点形态.md) |

---

## 四、五条架构判据

改动前后用这五条自查，任一条不满足视为架构退化：

**P1 · 跨域只走契约**
流程域对设备域的调用必须落在 `device-api` 的 2 个接口 + 1 个事件里。需要新能力时，先加契约方法，不要在流程域直接查 `device_*` 表。

**P2 · 互不理解内部模型**
设备域不知道"节点""执行""迭代"；流程域不知道"报文模板""关联键""令牌"。跨域传递的只有：设备编码、动作编码、参数 JSON、命令号/ID、成败结论、可重试性。

**P3 · 每个「等待」有唯一超时归属**
一次等待（等回调 / 等任务 / 等人工 / 等子流程）必须能回答："超时归谁管、由谁扫、扫到后怎么收口"。没有归属的等待 = 永久挂起。

现行归属（2026-12-01 起）：

| 等待类型 | 超时取值 | 扫描者 | 到点收口 |
|---|---|---|---|
| `TIMER` | 自身 `waitRef` 即到期时刻 | Sweeper | 发定时信号唤醒 |
| `DEVICE_COMMAND_CALLBACK` | `StepTypeDescriptor.awaitTimeoutMs`，默认 30 分钟 | Sweeper | 判失败，**`retryable=false`，绝不重发** |
| `DEVICE_CALLBACK` | 类型声明值；未声明则节点执行超时 | Sweeper | 判失败 |
| `EXTERNAL_CONFIRMATION` | 同上 | Sweeper | 判失败 |
| `MANUAL` | 无 | — | 人工收口 |

回报超时与执行超时**不是一个量级**（分钟～小时 vs 秒～分钟），必须分开取值，
详见 [04-ADR-回调节点形态.md](04-ADR-回调节点形态.md)。

**P4 · 新增 StepType 的六件套**
① `StepTypeDescriptor` ② `StepExecutor`（或明确由引擎接管，如 loop/subflow）③ `StepTypeRegistry` 注册 ④ 若参与分支：`isControlType` 白名单 + `flow_node.branches` 落库 ⑤ 若是等待型：信号定位策略 ⑥ 发布期校验。缺一项就会出现在测试里跑得通、上线分支失效的类型。

**P5 · 表字段与 DO 一一映射**
DDL 有列而 DO 无字段 = 该列永远写不进、读不出。新增预留列时，必须在 DO 注释里标"无读取方，预留"，否则下一任维护者会以为它生效了。

---

## 五、文档索引

| 文件 | 回答什么问题 |
|---|---|
| [01-现状-设备域.md](01-现状-设备域.md) | 设备域现在有哪些包、哪些表、一次调用怎么走完 |
| [02-现状-流程域.md](02-现状-流程域.md) | 流程域现在有哪些包、哪些表、一次执行怎么推进 |
| [03-缺陷清单与演进路线.md](03-缺陷清单与演进路线.md) | 哪些是必须马上止血的、哪些是架构债、下个版本做什么 |
| [04-ADR-回调节点形态.md](04-ADR-回调节点形态.md) | 回调节点该不该拆成两个节点、三个超时怎么分层、为什么 `phase` 等五列不加 |

---

## 六、维护约定

- 本文只描述**代码里存在的事实**，每条结论应能对应到类名/表名/行号；描述与代码不符时，以代码为准并修正本文。
- 缺陷修完后，在 03 里把该项标记为已完成并注明提交号，不要删除条目——保留"曾经错过什么"比留白更有价值。
- 新增 StepType、新增回调入口、改变超时语义这三类改动，必须同步更新本文对应章节。
