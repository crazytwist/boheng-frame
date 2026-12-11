-- =============================================================================
-- 设备时钟与授时字段迁移（幂等，可重复执行）
-- 背景：doc/archive/20-实验室授时与时间同步方案.md
--
-- 设计要点：
--   1. device_info 只存「最近一次」偏移快照，供列表页与告警判断，避免查历史表
--   2. device_clock_offset 是只增不改的证据表，GMP 审计时要能自证「已受控」
--   3. 不建 UNIQUE（沿用本项目约定）：同一设备同一时刻允许重复测量
--   4. offset_ms 正数 = 设备比平台快；负数 = 设备慢
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. device_info 补充时钟字段
--    同批新增，故只判断第一个列是否存在即可（若存在则说明本批已执行）
-- -----------------------------------------------------------------------------
SET @db = DATABASE();
SET @sql = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE `device_info`
     ADD COLUMN `time_sync_mode`      varchar(16)  NOT NULL DEFAULT ''NONE'' COMMENT ''★对时方式: NTP NTP授时/PTP 精密授时/MANUAL 仅人工校准/NONE 无时钟能力(时间戳一律由平台打)'',
     ADD COLUMN `ntp_server`          varchar(128) NULL COMMENT ''NTP/PTP 服务器地址(仅 time_sync_mode 为 NTP/PTP 时有意义)'',
     ADD COLUMN `clock_offset_ms`     bigint       NULL COMMENT ''★最近一次测得时钟偏移(ms)：设备时间 - 平台时间，正=设备快。空表示从未测过'',
     ADD COLUMN `clock_checked_at`    datetime     NULL COMMENT ''最近一次偏移测量时刻(平台时钟)'',
     ADD COLUMN `clock_offset_source` varchar(16)  NULL COMMENT ''偏移来源: HEALTH_CHECK 状态接口/HTTP_DATE 响应头/CALLBACK 回调报文/MANUAL 人工''',
  'SELECT 1') FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'device_info' AND COLUMN_NAME = 'time_sync_mode');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- -----------------------------------------------------------------------------
-- 2. 设备时钟偏移测量历史（只增不改）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `device_clock_offset` (
    `id`            bigint       NOT NULL COMMENT '主键(雪花)',
    `device_code`   varchar(64)  NOT NULL COMMENT '设备编码',
    `measured_at`   datetime     NOT NULL COMMENT '测量时刻(平台时钟)',
    `device_time`   datetime     NULL COMMENT '设备自报时刻(已解析为平台时区)，无报时能力时为空',
    `offset_ms`     bigint       NOT NULL COMMENT '偏移(ms)：设备时间 - 平台时间，正=设备快',
    `rtt_ms`        int          NULL COMMENT '往返时延(ms)，用于判断本次测量是否可信；HTTP_DATE 方式无意义',
    `source`        varchar(16)  NOT NULL COMMENT '来源: HEALTH_CHECK/HTTP_DATE/CALLBACK/MANUAL',
    `exceeded`      bit(1)       NOT NULL DEFAULT b'0' COMMENT '是否超阈值(记录当时的判定，不随阈值调整而变)',
    `remark`        varchar(255) NULL COMMENT '备注/异常说明',
    -- 框架字段（与 device_info 保持一致）
    `creator`       varchar(64)  NULL DEFAULT '' COMMENT '创建者',
    `create_time`   datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`       varchar(64)  NULL DEFAULT '' COMMENT '更新者',
    `update_time`   datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`       bit(1)       NOT NULL DEFAULT b'0' COMMENT '是否删除',
    `tenant_id`     bigint       NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (`id`) USING BTREE,
    KEY `idx_dco_device_time` (`device_code`, `measured_at`),
    KEY `idx_dco_exceeded` (`exceeded`, `measured_at`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '设备时钟偏移测量历史(授时审计证据)';

-- -----------------------------------------------------------------------------
-- 3. 存量设备初始化：已有 NTP 配置的设备请按实际改写
--    ⚠️ 默认全部置 NONE —— 宁可显式承认「未受控」，也不要假装可信
-- -----------------------------------------------------------------------------
UPDATE `device_info`
   SET `time_sync_mode` = 'NONE'
 WHERE `time_sync_mode` IS NULL OR `time_sync_mode` = '';

-- 示例：把仿真设备标记为无需对时
-- UPDATE device_info SET time_sync_mode = 'MANUAL' WHERE driver_type = 'SIMULATED';
