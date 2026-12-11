# 项目级 TODO（Flow / WMS / Device 协作）

> 本文件是跨模块工作的长期待办入口。模块内部细节仍分别记录在对应模块的 `TODO.md`。
> 下次继续工作时先读取本文件和关联设计文档。完成项移入“已完成”，不要只在聊天中关闭。
>
> 图例：🔴 当前实施 / 🟠 下一批 / 🟡 待设计确认 / 🟢 后续治理
> 最后更新：2026-12-01

## 收敛批次 · 文档-代码对账产出（2026-12-01）

> 来源：`doc/00`～`doc/19` 一致性核查。原则：**代码先收敛，文档做事实源切换**，不逐篇回改历史设计稿。
> 除 A-07 外，每项都以「当前代码 + 本地库」为唯一事实来源；本地 `flow_execution_sample` / `flow_step_event` / `transport_*` / `wms_sample_info` 均为空表，schema 改动零迁移成本。

| 编号 | 工作项 | 状态 | 成本 | 完成标准 |
|---|---|---|---:|---|
| A-00 | 收口 11-30 未提交改动 | 🔴 待执行 | 0.5d | flow 17 个测试类全绿；拆 2 个提交；`git status` 干净 |
| A-01 | Transport 映射层对齐 `transport-v1-slim.sql` | ✅ 已落地 | 1d | 4 个 DO 删多余列 + 补齐 slim 列；`RouteConfig` 改 `ASSIGN_ID`；`TransportSchemaAlignmentTest` 绿 |
| A-02 | `validate` 纳入控制类白名单 | ✅ 已落地 | 0.5d | `isControlType` 加 `validate`；新增 `isBranchType` 统一 route/validate 的 branches 落库与发布校验；空分支不再 NPE |
| A-03 | `BranchResolver` 空分支判空 | ✅ 已落地 | 0.2d | `branches == null` 不再 NPE，改为按图依赖裁掉全部后继（避免退化成停在 PENDING） |
| A-04 | 循环内信号定位 | ✅ 已落地 | 1d | 5 处 `selectLatestAttempt(..., 0)` 改为 `selectWaitingByNode`；连带修掉信号编号缺 `iterationNo` 导致第 2 轮确认被当重复 |
| A-05 | 样本绑定语义闭环 | ✅ 已落地 | 1d | 采用方案 A：`sample_id` 改为 `varchar(64)` 业务编号；`bindInputSample` 不再 `toLong`；有 `SampleApi` 时先 `getSample` |
| A-06 | 恢复设备默认回调路由 | ✅ 已落地 | 0.5d | `DeviceCallbackController` 恢复带命令号的 `@PostMapping("/{commandNo}")`；`/api/callback/{commandNo}`、`/api/callback`、`/api/OnResponse` 三者共存不撞路径 |
| A-07 | 文档事实源切换 | ✅ 已落地 | 1d | `doc/11-全系统错误处理` 错误码段已改为 003=wms、005=flow；`doc/16/17/18` 文首加了样本字段勘误。历史设计稿正文未逐篇重写 |
| A-08 | 物料域建库脚本补 3 处迁移 | ✅ 已落地 | 0.5d | `wms-final.sql` 补齐 `max_count` / 预留 3 列 / `suitable_materials`；在空库上执行后启动无 `Unknown column` |
| A-09 | 物料域历史残留清理 | ✅ 已落地 | 1d | 12 张芋道遗留表、`wms_zone_material_type` 与 5 表 27 个孤儿列（含 3 索引）已从本地库移除；新增幂等清理脚本 `sql/mysql/archive/wms-legacy-cleanup.sql` |
| A-11 | 设备域建库脚本补 8 列 | ✅ 已落地 | 0.5d | `device.sql` 补齐 `device_action` 4 列 + `device_command` 4 列；空库建表后 10 个 DO 全部命中 |
| A-12 | 设备域两处 P0 代码缺陷 | ✅ 已落地 | 1.5d | G-02 响应体 4KB 截断移到日志层（解析/落库走全文）；G-01 恢复默认回调路由且不与 `AgvTaskCallbackController` 撞路径 |
| A-13 | 设备域契约与库残留 | ✅ 已落地 | 1d | `DeviceSelectReqDTO.actionCodes`／`requireIdle` 死参数处理；库中 11 列反向漂移清理 |
| A-14 | 回调节点形态拍板（ADR-04） | ✅ 已落地 | 0.5d | X1 + F4 关闭：`StepTypeDescriptor.awaitTimeoutMs` + `deadlineOf` 补分支 + Sweeper 兜底 + `deviceCommandTimeout`（`retryable=false`）；**不加 `phase` 等五列**；flow 117 测试全绿 |
| A-15 | 收尾判失败只看最新尝试（F1） | ✅ 已落地 | 0.5d | 抽出 `hasFailedNode`，`checkFinish` 的成败判定与输出汇总都改走 `latestByNode`；`SKIPPED` 不计失败；flow 131 测试全绿 |
| A-16 | 子流程汇合竞态（F3） | ✅ 已落地 | 1d | 父行先落 WAITING 和计划组数，`onChildFinished` 在已建组数小于计划组数时不收口；CHILD 等待有 24 小时兜底 |
| A-17 | 其余 P0：轮询误判、错误分类、中断事件、定义指纹 | ✅ 已落地 | 1d | 真机 `POLL` 保存和下发都拒绝；受理拒绝不再标成 `TRANSPORT`；中断命令逐条 `fail` 并发完成事件；推进时比对 checksum，有运行中的执行不能退回草稿 |

### A-08 明细（P0 · 新建环境必崩）

`wms-final.sql` 头注释自称「物料域唯一应执行的结构脚本，取代 wms.sql / wms-instance-minimal.sql / wms-movement.sql 等」，
但**三个增量迁移的内容从未回写**，在空库上执行它后启动会报 `Unknown column`：

| # | 表 | 缺列（DO 已映射） | 补丁脚本（存在但游离） |
|---|---|---|---|
| 1 | `wms_container_type` | `max_count` | `wms-container-type-max-count.sql` |
| 2 | `wms_material_instance` | `reservation_id`、`reserved_by_execution_id`、`reserved_until` | `wms-reservation-migrate.sql`（2026-11-09，W-2.2） |
| 3 | `wms_slot_info` | `suitable_materials` | `wms-slot-suitable-material.sql` |

改法：把三处 `ADD COLUMN` 合并进 `wms-final.sql` 的建表语句，三个独立脚本保留为存量库修复用并在文件头注明「新建库请用 wms-final.sql」。

> ✅ **2026-12-01 已执行**：`wms-final.sql` 升到 v1.6-final，三处列已并入建表语句；5 个游离脚本（含 `-migrate` 变体）头部加「已并入 v1.6，仅存量库补齐」标注。
> 验证方式：建临时 schema `wms_verify` → 执行脚本 1–368 行（建表段）→ 按 7 个 DO 反查列。
> 结果：7 张表全部建成，`uk_root_slot` / `uk_sample_id` / `uk_idempotent` 与 `slot_unique_key` / `sample_id_key` 生成列齐全，**7 个 DO 共 148 个业务列 0 缺**。临时库已清理。

### A-09 明细（P1 · 库污染与追溯缺口）

> ✅ **2026-12-09 已执行**：
> - 删除前备份至 `.workbuddy/backup/wms-20261209-before-a09-cleanup.sql`（110K，含 13 张待删表与 5 张主表结构及数据）。
> - 新增幂等脚本 `sql/mysql/archive/wms-legacy-cleanup.sql`，本地库实跑两次（验证幂等）：
>   1. 删除 12 张芋道遗留表 + `wms_zone_material_type`（均为 0 行、代码 0 引用）；
>   2. 删除 5 张主表上共 27 个孤儿列及 3 个旧索引（`idx_batch_no` / `idx_expired` / `idx_source_execution`）。
> - 验证：本地库 `wms_*` 仅剩权威 7 表，与 `wms-final.sql` 列比对 0 extra / 0 missing；`boheng-module-wms` 全量单测通过。

- **12 张芋道遗留表零引用**：`wms_inventory` / `wms_inventory_history` / `wms_material_info` / `wms_material_batch` / `wms_in_order(_detail)` / `wms_out_order(_detail)` / `wms_check_order(_detail)` / `wms_move_order(_detail)`，全部来自 `sql/mysql/wms.sql`（v1.4 十八表），代码与菜单均 0 引用。
- **`wms_zone_material_type` 零引用**：无 DO、无 Mapper、无菜单。
- **库 vs `wms-final.sql` 列数漂移**：`wms_material_instance` 库 36 列 / DDL 22 列；`wms_container_type` 28 / 18；`wms_zone_info` 17 / 13；`wms_slot_info` 19 / 15。
- **实例表 12 个历史列未映射**（代码层不可用，其中两项有功能影响）：
  - `source_execution_id` / `source_node_id` → 实例无法追溯到产出它的执行与节点（影响 `flow_execution_sample` 的 OUTPUT 方向）
  - `received_at` / `opened_at` / `expired_at` / `reuse_count` / `last_clean_time` → 效期与复用管理无数据支撑，`EXPIRED` 状态只能手工置
  - `batch_no` / `lot_no` / `concentration` / `depth` → 设计已改走 `ext_data`，属有意废弃
- **勘误**：权威建库脚本 `wms-final.sql` 没有 `depth`。本地历史库如果是从旧 `wms.sql` 来的，表上可能还有 `depth int`，但 DO 不映射，设计已改走 `ext_data`。不要为了迁就历史库把 `depth` 加回 DO。

### A-10 物料域逻辑层（已核，无需改）

供后续 review 参考，这几处实现是正确的，不要在本批次动：

- 预留并发：`doReserve` 用 CAS（`eq(instance_status, AVAILABLE)` + `isNull(reservation_id)`），`update != 1` 即抛冲突；`reserve` 有 `@Transactional(rollbackFor = Exception.class)`，批量部分失败整体回滚；撞键走 `findReserveReplay` 回放。
- 槽位占用：`validateSlotForPlacement` 用 `selectByIdForUpdate` 行锁 + 按 `wms_material_instance.root_slot_id` 反查，`refreshSlotOccupancy` 用 count 重算而非增量加减，保留 `LOCKED`/`CHECKING` 语义。
- 测试：9 个测试类 / 40 个测试方法，含 `FlowWmsMaterialContractIT`、`FlowWmsMaterialReservationContractIT` 两个跨模块合同测试。

仅两处小瑕疵（不阻塞）：`slot.capacity` 因 `uk_root_slot` 硬约束（一槽一实例）实际失效；
`refreshSlotOccupancy` 每次调用都会把 `occupied_time` 重置为 `now()`，丢失首次占用时间。

### A-11 明细（P0 · 与 A-08 同构，已修）

`device.sql` 头注释自称「权威 DDL 以 device.sql 为准」，但 4 个增量脚本的内容从未回写：

| 表 | 缺列（DO 已映射） | 游离补丁脚本 |
|---|---|---|
| `device_action` | `poll_path`、`result_rule`、`correlate_path`、`poll_timeout_sec` | device-action-poll-path-migrate / device-verdict-migrate / device-correlate-migrate / device-action-poll-timeout-migrate |
| `device_command` | `params_source`、`correlate_value`、`error_type`、`retryable` | device-verdict-migrate / device-correlate-migrate |

> ✅ **2026-12-01 已执行**：8 列已并入 `device.sql` 建表语句。
> 验证：临时 schema `device_verify` 全量执行 `device.sql`（479 行、纯 DDL 无 INSERT）→ 11 张表建成 → **10 个 DO 共 140 个业务列 0 缺**。临时库已清理。

### A-12 明细（P0 · 真正影响数据正确性）

**G-02 · 响应体 4KB 截断发生在解析与落库之前**（`DeviceHttpGateway:42 BODY_LIMIT=4000`、`:187-190`）

```java
String text = response.body();
if (text != null && text.length() > BODY_LIMIT) {
    text = text.substring(0, BODY_LIMIT);   // ← 截断后直接放进 HttpResult
}
return new HttpResult(response.getStatus(), text, response.header("Content-Type"));
```

`HttpResult` 的 body 随后流向 `DeviceInvokeRespVO.body` → `response_json` 落库 + codec 解析成测量。
后果：**超过 4KB 的仪器响应会被不可逆截断**，JSON 不合法则整条解析失败，截到一半则静默丢测量点。酶标仪 96 孔、流式原始数据都远超 4KB。
修法：截断只用于日志/展示字段，`HttpResult` 保留全文；落库受 `max_allowed_packet` 约束，超限显式报错而非静默截断。

**G-01 · 默认回调地址无路由**（`DeviceCallbackController` 132 行整文件注释）

恢复时注意：文件里 `@RequestMapping("/api/callback")` + 无参 `@PostMapping` 组合出的 `/api/callback` 与
`AgvTaskCallbackController`（`@RequestMapping("/api")` + `@PostMapping("/callback")`）完全同路径，直接恢复会
`Ambiguous mapping` 启动失败。**只恢复 `/api/callback/{commandNo}` 那个方法**（带令牌），无参方法保留注释或改名。

> ✅ **2026-12-01 已执行**：
> - **G-02**：删除 `DeviceHttpGateway.exchange` 里的截断，`HttpResult` 改为返回全文；
>   留档保护下沉到 `DeviceCommandServiceImpl.bodyForStore()`（上限 4MB，超限带 `...[truncated: original N chars]` 标记 + ERROR 日志），
>   **只作用于 `response_json`**，L0 `device_data_raw.raw_json` 与 `applyCodec` 解析走全文（否则解析会被截断破坏）。
> - **G-01**：`DeviceCallbackController` 只恢复 `/{commandNo}` 方法，无参 `receiveFixed` 不再恢复，
>   类 Javadoc 写明「根路径归 AGV，本类只能占一层，再加无参方法就 Ambiguous mapping」。
> - 新增回归测试：`DeviceHttpGatewayBodyTest`（真实 HTTP 服务返回 20KB，断言一字节不少）、
>   `DeviceCallbackRouteTest`（三个回调入口同时注册，验证路由不冲突）。
> - 设备模块 **90 个测试全绿**，物料模块 SUCCESS。

### A-13 明细（P1/P2）

> ✅ **2026-12-01 已执行**：
> - `selectDevices` 实现 `actionCodes` 过滤（「全部具备」语义，按类型能力集查一次，停用动作不算）；
>   `requireIdle` 标 `@Deprecated` 并在 Javadoc 说明「设备域不判忙闲 + 替代做法」。
> - 库中 7 列漂移已清理（`device_command` 的 `business_exec_id`/`node_id`/`idempotent_key`/`version`，
>   `device_info` 的 `inflight_count`/`poll_enabled`/`status_query_enabled`），连带删掉 3 个依赖索引
>   （`idx_business`/`uk_business`/`uk_idempotent`）。删除前已备份到
>   `.workbuddy/backup/device-20261201-before-drop-columns.sql`（175K，含两表结构与 96 条命令数据）。
> - 跨域 `wms_container_type.device_labware_name` 已落到 `wms-final.sql` + `ContainerTypeDO` + 两个 VO。
> - `device.sql` 头注释「一套占用锁」与 `doc/03` 的 `tryOccupy`/阻塞 `await` 描述已改为实际实现。

- **契约幽灵字段**：`DeviceSelectReqDTO.actionCodes` / `requireIdle` 全仓零调用，
  `selectDevices` 原先只筛 `deviceTypeCode` + `requireOnline`。
- **库反向漂移 7 列**（DO 与 DDL 均无，纯历史残留）：`device_command` 4 列、`device_info` 3 列。
- **跨域未落地**：`device.sql` 尾部 G1 要求给 `wms_container_type` 加 `device_labware_name`。
- **文档失真**：`device.sql` 头注释第 3 点「一套占用锁」、`doc/03` 的阻塞模型与锁描述。

### A-14 明细（X1 + F4 · 回调节点形态拍板）

> ✅ **2026-12-01 已执行**，决策记录：`doc/architecture/04-ADR-回调节点形态.md`。
> 结论：**单节点（不拆），`SPLIT` 只给扇出**；阶段语义靠「回报兜底超时」体现，**不加任何列**。

- **问题**：`deadlineOf` 只给 `TIMER` / `DEVICE_CALLBACK` / `EXTERNAL_CONFIRMATION` 算截止，
  `DEVICE_COMMAND_CALLBACK` 连截止都没有；`Sweeper` 扫到它直接 `deviceCommandSignal` 后 `continue`。
  → 设备回调不来，流程节点永久 WAITING，两端都以为对方兜底（X1）。
- **关键核实（推翻了原计划）**：`DeviceHttpService.invoke` 里 HTTP 往返是**同步**的，
  失败会 `fail()` 后 rethrow → `send()` 返回 `success=false` → 流程走 `failed` 而不是 `waiting`。
  所以流程侧一落 WAITING，设备必然已受理；`phase` 永远写不出 `DISPATCHED`，
  `dispatch_count` 恒为 1。五列全是死列，按 `flow-completion-v1.sql:10` 自己的规矩不加。
- **落地**：`StepTypeDescriptor.awaitTimeoutMs(Object config)`（`0`=未声明，退回节点超时保持历史行为；
  `<0`=显式不设兜底）→ `DeviceCommandConfig.awaitTimeoutSec`（默认 30 分钟，上限 24 小时）
  → `deadlineOf` 补分支 → `Sweeper` 先查终态再判兜底 → `deviceCommandTimeout` 结算
  `StepOutcome.failed(msg, retryable=false)`。
- **粒度修正**：原计划「`DeviceCommandStepType` 覆写 `retryable()=false`」被否决。那是**类型级**开关，
  `FlowExecutionEngine:544` 的短路会连「HTTP 没连上、设备根本没收到」的安全重试一起禁掉。
  改为**结果级**：只有回报超时这一种失败带 `retryable=false`。
- **顺带覆盖**：`deviceCommandTimeout` 的信号编号带 `iterationNo + attempt`
  （`devicecommand_timeout_{exe}_{node}_{iter}_{attempt}`），不在循环/重试里互相顶掉，
  与 F2 同类问题保持一致的写法。
- **测试**：flow 117 个全绿（新增 9 个），BUILD SUCCESS。

### A-15 明细（F1 · 收尾判失败）

> ✅ **2026-12-02 已执行**。

- **问题**：`checkFinish` 对整张 `flow_step_execution` 做 `any(DEAD || FAILED)`。重试是「旧行置 FAILED + 新行重跑」，
  旧行不删 → 第 1 次失败、第 2 次成功的节点仍然被旧行拖累，整条运行判 FAILED。**重试反而把结论搞坏**。
- **落地**：抽 `hasFailedNode(rows)`（内部先 `latestByNode`），`checkFinish` 的成败判定与输出汇总都改为只看每节点最新行；
  `SKIPPED`（被分支裁掉）不计入失败。
- **用例**：`FlowExecutionEngineTest` 5 个——重试成功不判失败 / 重试耗尽判失败 / 后续轮次失败判失败 /
  被裁剪不算失败 / 轮次优先于尝试。

### A-02 / A-03 / A-04 明细（F5 + F2）

> ✅ **2026-12-02 已执行**。三条互相咬合，一起改才不留半成品。

- **A-02 白名单**：`isControlType` 加 `validate`。但**只加白名单是不够的**——`flow_node.branches` 原本只在
  `stepType == route` 时落库，validate 的 pass/fail 出口仍是死的。所以新增 `StepTypeRegistry.isBranchType`（route / validate），
  替换 `FlowRelationServiceImpl` 三处硬编码（建节点、改出口、改 typeConfig），并把 `FlowGraphChecker` 的
  「出口目标必须存在」扩展到所有带出口类型。
- **A-03 空分支**：`BranchResolver` 不再 NPE；且不只是判空——空出口意味着全部下游不可达，改为按 `graph.dependents`
  把后继及其下游一起裁掉。否则会从「抛异常」退化成「节点停在 PENDING 永远等」，更难查。
- **A-04 信号定位**：5 处 `selectLatestAttempt(exe, node, 0)` 全部改 `selectWaitingByNode`（并补 iteration/attempt 倒序）。
  **连带修掉一个更隐蔽的**：这些入口的 `signalId` 只带 attempt，而循环每轮 attempt 都回到 1 → 第 2 轮的确认/定时唤醒
  会被 `selectBySignalId` 当成重复信号丢掉。统一走 `signalKey(prefix, exe, node, iter, attempt)`。
- **用例**：`StepTypeRegistryTest` 4 个、`BranchResolverTest` 3 个、`FlowSignalDispatcherTest` 新增 2 个（第 2 轮人工/定时）。

### A-05 已按方案 A 落地

`flow_execution_sample.sample_id` 改为 `varchar(64)`，存样本业务编号。`bindInputSample` 不再 `toLong`。容器里有 `SampleApi` 时先 `getSample`，不存在则跳过绑定、不阻断启动。存量库执行 `sql/mysql/flow-execution-sample-id-varchar.sql`（表里已有数字主键时不要直接改，先确认表为空）。

### A-16 明细（F3 · 已修）

父行先写成 WAITING，并把计划组数放进 `output_data.children`，然后再 `start` 子执行。`onChildFinished` 在已建组数小于计划组数时直接返回，避免第一个孩子结束就把父节点收口。子执行如果在 `start` 里已经全部终态，分发结束后再判一次。CHILD 等待默认 24 小时兜底；节点显式配了正数超时则用节点超时，显式负数表示不设兜底。

### A-01 字段明细（已用脚本比对，可直接照改）

**A 类 · DO 有 / SQL 无 → 运行报 `Unknown column`（必修）**

| DO | 多余字段 |
|---|---|
| `TransportRouteConfigDO` | `flowDefinitionKey`、`flowDefinitionVersion`、`sourceAreaCode`、`targetAreaCode` |
| `TransportRequestDO` | `executionId` |
| `TransportStopDO` | `routeSegmentRef` |
| `TransportHandoverSessionDO` | `wmsMovementId` |

同时 `TransportRouteConfigDO` 的 `@TableId(type = IdType.AUTO)` 改 `ASSIGN_ID`（SQL 已去掉自增，否则插入报 `Field 'id' doesn't have a default value`），并把 `sourceAreaCode`/`targetAreaCode` 换名为 `sourceZoneCode`/`targetZoneCode`（对齐 `source_zone_code`/`target_zone_code`）。

**B 类 · SQL 有 / DO 无 → 静默丢字段（必补）**

| DO | 缺失字段 |
|---|---|
| `TransportOrderDO` | `sequenceNo`、`routeCode`、`plateType`、`targetItemCount`、`loadedItemCount`、`currentCycleNo` |
| `TransportHandoverSessionDO` | `movementBatchNo`、`verifiedAt`、`committedAt` |
| `TransportItemDO` | `loadCycleNo` |
| `TransportStopDO` | `cycleNo` |
| `TransportOperationDO` | `cycleNo` |
| `TransportLocalLockDO` | `releaseReason` |

**已一致、无需改动**：`TransportEventDO`、`TransportHandoverEvidenceDO`、`TransportLockRefDO`。

### 明确不在本批次

- 不逐篇回改 22 份文档；`doc/05/06/07/08/10×2/11-中枢/12/15/17` 属设计稿，冻结处理。
- 不把 Transport 6 个 Action 扩成 11 个节点（`doc/09` 第 3 步，属功能开发）。
- 不做 `flow-api` 拆分与 ArchUnit（属 `doc/14` S1，待 A-01～A-06 收敛后再启）。

## 当前实施

| 编号 | 工作项 | 状态 | 预计成本 | 完成标准 |
|---|---|---|---:|---|
| X-01 | 错误处理模型与记录 | 🔴 设计中 | 4～6d | 内部错误、设备错误均可追踪原文、归类、处置和结果 |
| X-02 | Flow 节点认领与孤儿恢复 | 🔴 待实施 | 1.5～2d | 同一节点不重复认领；重启后无永久 RUNNING |
| X-03 | WMS 物料使用统一接口 | ✅ 已落地 | 2～3d | 检查、使用、消耗、释放形成统一契约和流水 |
| X-04 | WMS 操作幂等接通 | ✅ 已落地 | 1～2d | 重复请求不重复扣减、不重复写流水 |
| X-05 | 样本登记幂等 | ✅ 已落地 | 1d | Flow 重试登记返回原样本 |
| X-06 | 样本谱系完善 | 🔴 待实施 | 2～3d | 原始、拆分、分装、合样等关系可正反向查询 |
| X-07 | 事件通知留痕与补偿 | 🔴 待实施 | 2d | 事件有稳定 ID；重复事件不重复推进；丢失可扫描补偿 |
| X-08 | 三模块闭环集成测试 | 🔴 待实施 | 2～3d | Flow→WMS→事件通知及失败路径自动化通过 |

## 下一批：业务闭环

| 编号 | 工作项 | 状态 | 预计成本 |
|---|---|---|---:|
| X-09 | Flow 串联样本全生命周期 | 🟠 | 3～4d |
| X-10 | WMS 资源预留、释放与取消补偿 | ✅ 已落地（W-2.2 / W04·W05 已验） | 2～3d |
| X-11 | 样本实物化、分样、合样规则 | 🟠 | 3d |
| X-12 | 流程发布期跨模块静态检查 | 🟠 | 2d |
| X-13 | 重试模式 SAFE / IDEMPOTENT / MANUAL / NEVER | 不再做。重试只看结果级 `retryable`，见 A-14 | — |
| X-14 | 状态唯一归属全面落实 | 🟠 | 1～2d |

## 后续治理

| 编号 | 工作项 | 状态 | 预计成本 |
|---|---|---|---:|
| X-15 | 状态/类型/来源等固定字符串继续收口 | 🟢 | 1～2d |
| X-16 | 库存变化强制流水与冲正 | 🟢 | 3d |
| X-17 | 下架与报废语义拆分 | 🟢 | 1d |
| X-18 | ArchUnit 模块边界测试 | 🟢 | 1.5d |
| X-19 | 循环依赖清理 | 🟢 | 2d |
| X-20 | JDK 17 Enforcer/CI 固定 | 🟢 | 0.5d |
| X-21 | 水质示例移出 Flow 引擎核心包 | 🟢 | 0.5d |

## 明确不由本系统承担

| 事项 | 责任方 | 本系统只做什么 |
|---|---|---|
| 设备占用、忙闲和内部排队 | 设备侧 | 记录并消费 ACCEPTED/BUSY/REJECTED 等事实 |
| 物理命令幂等 | 本系统按 `source_type + source_ref` 回放原命令；设备侧负责物理动作不重复执行 | 传递稳定业务键。重复提交时查原命令，不盲目重发 |
| 物理动作安全恢复 | 设备侧 | UNKNOWN 时等待查询或人工确认，不盲目重发 |

## 已完成

- **X-03 / X-04**（doc/06 Phase C+D / W-1.5）：`MaterialApi.check/use/consume/consumeByContainer/release`；流水预查与撞键回放；`FlowWmsMaterialContractIT`。
- **X-05**（Phase B）：样本业务键同态幂等 + 批量契约；`WaterRegister` 改调批量。
- **X-10 / W-2.2**（认领 wms TODO C1；W04/W05 本轮验收）：`reserve/consumeReservation/releaseByExecution`、`MaterialReservationSweeper` 跨租户；竞争与契约 IT 已补测。
- 状态字符串收口第一轮：Flow 运行状态/信号/等待原因、Device 命令状态、WMS 样本状态和谱系类型。
- 物料实例分页列表、中文容器/内容物、区域到库位路径、多级子实例管理。
- 修复子实例路由将雪花 ID 转 `Number` 导致的精度丢失。

## 关联文档

- `doc/architecture/`：当前架构事实源（现状、缺陷、ADR）
- `doc/12-中枢平台逐步实施计划与基线核查.md`：2026-11-09 的历史基线，不再作为当前实施入口
- `TODO.md` 文首 A 批次：当前代码收敛入口
- `doc/06-三模块修复计划.md`
- `doc/07-统一错误处理设计.md`
- `doc/10-中枢能力划分与权威事实.md`：能力域、权威矩阵、五条待决策
- `doc/11-中枢平台实施方案.md`：五期实施计划、每期出口判据、风险与回退
- `boheng-module-wms/TODO.md`

## 平台能力期（2026-11-09 新增）

按 `doc/11` 分期推进，与业务需求并行。这里的「期 0」是契约和记分卡，不是 `doc/architecture` 里那批 P0；P0 已收进文首 A 批次。`script/arch-score.sh` 目前不存在，先不要拿它当出口。

| 期 | 目标 | 单人工期 | 出口判据 | 状态 |
|---|---|---|---:|---|
| 0 | 契约闭环 + 记分卡可执行 | 2d | 非契约跨模块 import 归零 | 🟡 待启动 |
| 1 | 关联层 + 设备时间与偏移 | 1.5w | 外部单号可反查；读数可答「几点测的」 | 🟡 待启动 |
| 2 | Resource 抽象 + 租约 | 2.5w | 新增资源只写适配器 | 🟡 待启动 |
| 3 | 审计 + 签名 + 留存策略 | 3w | 审计员只读系统可还原一次实验 | 🟡 待启动 |
| 4 | 对外契约 + 证据导出 | 2.5w | 外人只看 OpenAPI 能写集成 | 🟡 待启动 |

约束：每新增一张业务表，必须同时满足有 `tenant_id`、有审计覆盖、有时间语义、
若对应外部对象则有 `source_system` + 外部号。否则平台能力会被业务需求逐步侵蚀。
