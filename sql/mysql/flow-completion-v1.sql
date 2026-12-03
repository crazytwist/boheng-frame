-- =============================================================================
-- Flow 节点完成语义 v1 · 事件与样本关联（MySQL 8.0+，存量库幂等，可重复执行）
-- 底座: boheng-frame (cn.boheng.frame)    目标库: boheng-frame
--
-- 背景（doc/17-节点完成语义与扇出架构）:
--   现在「算不算完成」散落在三处：step_execution.status、FANOUT 的 ALL/ANY、
--   设备命令终态；而一条命令多次回调时，flow_step_signal 的 signal_id 只能存一条，
--   中间回调无处安放（G-12）。
--
-- 本脚本做三件事，每列都有明确写入方，不留「DDL 有列、代码不写」的死列：
--   1. flow_step_event     事件事实：0..N，只增，幂等键去重
--   2. flow_execution_sample 执行↔样本：补上「这管做过什么」的查询基础
--   3. 增量列              step_execution.received_count、signal 的结算依据五列
--
-- 不在本脚本内（等有写入方时再加，避免死列）:
--   · flow_step_execution.phase / dispatched_at  → 确认不加：下发在 send 内同步完成，
--     流程侧不存在「已下发未受理」停留态，两列没有写入方（architecture/04-ADR-回调节点形态）
--   · flow_step_execution.expected_count          → 可由定义配置算出，不必冗余落库
--   · wms_sample_info.current_execution_id        → 改 SampleApi.updateStatus 时一起加
-- =============================================================================

SET NAMES utf8mb4;

-- -----------------------------------------------------------------------------
-- 1. flow_step_event · 事件事实
--    一条命令的第 N 次回调 = 一行；重复回调被唯一键挡掉。
--    终态与否是**设备域的协议判定**，流程域只按 CompletionRule 决定能否结算。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `flow_step_event` (
    `id`            bigint       NOT NULL COMMENT '主键(雪花)',
    `execution_id`  bigint       NOT NULL COMMENT '所属运行 flow_execution.id',
    `node_id`       varchar(32)  NOT NULL COMMENT '节点编码',
    `iteration_no`  int          NOT NULL DEFAULT 0 COMMENT '循环轮次。非循环节点恒为 0',
    `attempt`       int          NOT NULL DEFAULT 1 COMMENT '该轮第几次尝试。重试后属于新的一轮事件',
    `event_key`     varchar(96)  NOT NULL COMMENT '事件幂等键。厂商 eventId / 孔位号 / 批次号；都没有时用 seq+body 哈希',
    `source`        varchar(24)  NOT NULL COMMENT '事件来源：DEVICE 设备回调 / TIMER 定时 / MANUAL 人工 / CHILD 子执行 / EXTERNAL 外部系统',
    `terminal`      bit(1)       NOT NULL DEFAULT b'0' COMMENT '本条是否为终态。由设备域按协议判定，流程域不改写',
    `success`       bit(1)       NULL COMMENT '本条事件的结论。仅终态时有值，供 TerminalRule 判定；非终态为空',
    `payload`       json         NULL COMMENT '事件原文或解析后结果。结算时作为节点输出的来源',
    `occurred_at`   datetime     NULL COMMENT '业务发生时间（设备自报时间戳）。设备不给时间则为空，绝不用收到时间顶替',
    `received_at`   datetime     NOT NULL COMMENT '平台收到时间（记录时基）。永不回填为业务时间，审计重放按它排序',
    `creator`       varchar(64)  NULL DEFAULT '' COMMENT '创建者',
    `create_time`   datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`       varchar(64)  NULL DEFAULT '' COMMENT '更新者',
    `update_time`   datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`       bit(1)       NOT NULL DEFAULT b'0' COMMENT '是否删除。事件只增不删，此列为基座约定',
    `tenant_id`     bigint       NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (`id`) USING BTREE,
    UNIQUE KEY `uk_flow_step_event` (`tenant_id`, `execution_id`, `node_id`, `iteration_no`, `attempt`, `event_key`),
    KEY `idx_flow_step_event_scan` (`execution_id`, `node_id`, `iteration_no`, `attempt`, `received_at`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = '节点事件事实。一条命令的每次回调一行，只增；重复回调由 event_key 唯一键挡掉';

-- -----------------------------------------------------------------------------
-- 2. flow_execution_sample · 执行与样本的多对多
--    没有它，「这个样本做过哪些实验」「这次实验涉及哪些样本」都只能翻 JSON。
--    role 区分方向：同一批次「投入 1 个母样本、产出 4 个子样本」，
--    缺 role 会把产出数算成参与者数。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `flow_execution_sample` (
    `id`           bigint      NOT NULL COMMENT '主键(雪花)',
    `execution_id` bigint      NOT NULL COMMENT '执行 flow_execution.id',
    `sample_id`    varchar(64) NOT NULL COMMENT '样本业务编号 wms_sample_info.sample_id，不是表主键',
    `role`         varchar(16) NOT NULL COMMENT '方向：INPUT 本执行投入的样本 / OUTPUT 本执行产出的样本',
    `seq`          int         NULL COMMENT '同执行同角色内的顺序。流式扇出按它排序与展示；单一投入时为空',
    `bound_at`     datetime    NOT NULL COMMENT '绑定时刻。与 create_time 的区别：绑定可能晚于行创建（如产出后补登记）',
    `creator`      varchar(64) NULL DEFAULT '' COMMENT '创建者',
    `create_time`  datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`      varchar(64) NULL DEFAULT '' COMMENT '更新者',
    `update_time`  datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`      bit(1)      NOT NULL DEFAULT b'0' COMMENT '是否删除。解绑用逻辑删除，保留历史',
    `tenant_id`    bigint      NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (`id`) USING BTREE,
    UNIQUE KEY `uk_flow_execution_sample` (`tenant_id`, `execution_id`, `sample_id`, `role`),
    KEY `idx_flow_execution_sample_sample` (`tenant_id`, `sample_id`, `role`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = '执行与样本关联。双向查询的基础：样本→做过哪些实验，执行→涉及哪些样本';

-- -----------------------------------------------------------------------------
-- 3.1 flow_step_execution 加 received_count
--     写入方：StepEventInbox 每收一条事件 +1（幂等，重复事件不计）
--     读取方：页面展示「收到 3/5」；超时结算时写入 signal.missing
-- -----------------------------------------------------------------------------
SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'flow_step_execution'
      AND COLUMN_NAME = 'received_count'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `flow_step_execution` ADD COLUMN `received_count` int NOT NULL DEFAULT 0 COMMENT ''本轮已收到的事件数。只增，重复事件不计'' AFTER `output_data`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- -----------------------------------------------------------------------------
-- 3.2 flow_step_signal 加结算依据五列
--     写入方：CompletionEvaluator 结算时把判定依据一并落库
--     读取方：审计七问里的「为什么算完 / 等到什么时候超时」
--     这五列是「可解释」约束（doc/17 第二节 C4）的落地点
-- -----------------------------------------------------------------------------
SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'flow_step_signal'
      AND COLUMN_NAME = 'rule'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `flow_step_signal` ADD COLUMN `rule` varchar(24) NULL COMMENT ''按哪条完成判据结算：TERMINAL/COUNT/ALL_OF/ANY_OF/THRESHOLD/CUSTOM'' AFTER `signal_type`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'flow_step_signal'
      AND COLUMN_NAME = 'received'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `flow_step_signal` ADD COLUMN `received` int NULL COMMENT ''结算时已收到的事件数'' AFTER `rule`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'flow_step_signal'
      AND COLUMN_NAME = 'expected'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `flow_step_signal` ADD COLUMN `expected` int NULL COMMENT ''判据要求的事件数。TERMINAL 恒为 1'' AFTER `received`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'flow_step_signal'
      AND COLUMN_NAME = 'missing'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `flow_step_signal` ADD COLUMN `missing` json NULL COMMENT ''未到达的 event_key 列表。超时或部分失败时说明缺什么'' AFTER `expected`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'flow_step_signal'
      AND COLUMN_NAME = 'reason'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `flow_step_signal` ADD COLUMN `reason` varchar(256) NULL COMMENT ''判定说明。一句话能读懂为什么算完或为什么判失败'' AFTER `missing`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- -----------------------------------------------------------------------------
-- 4. 权限菜单（可选）：事件表只给开发排障用，不做业务菜单。
--    如需页面查看，执行下面语句后自行挂到「流程运行」菜单下。
-- -----------------------------------------------------------------------------
-- SELECT COUNT(*) FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('flow_step_event','flow_execution_sample');
