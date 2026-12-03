-- =====================================================================
-- 【已并入 wms-final.sql v1.7】新建库直接执行 wms-final.sql；本脚本仅用于存量库补齐，可重复执行。
-- WMS 槽位「专属实例」字段（原取原放）
--
-- 背景：标准品柜 / 毒麻柜这类位置是「一个位固定放某一瓶」，管理员事先指定归属，
--       别的实例不得占用；实例报废或耗尽后位子保持原状，不自动释放。
--       这与「适用物料」（按规格提示能放什么品类）是两个正交维度：
--         适用物料 = 规格维度 + 软提示（可多选、可为空）
--         专属实例 = 实例维度 + 硬约束（1:1、非空即锁死）
--
-- 设计取舍：
--   1. 槽位与实例是 1:1，直接加列，不建关联表。
--   2. 不给 slot_status 加 HELD 状态——DDL 约定 occupied_qty=0 <=> FREE，
--      加预留态会破坏这条不变式。「已预留但空着」用
--      dedicated_instance_id IS NOT NULL AND occupied_qty = 0 表达。
--   3. 实例报废不解绑，故 instance_code 冗余存储，实例物理删除后仍可追溯。
--
-- 可重复执行（幂等，通过 information_schema 判断列/索引是否存在）。
-- =====================================================================

SET @col_exists = (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'wms_slot_info'
      AND COLUMN_NAME = 'dedicated_instance_id'
);

SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE wms_slot_info
        ADD COLUMN `dedicated_instance_id` bigint NULL DEFAULT NULL
            COMMENT ''专属实例编号(原取原放)：非空时只允许该实例占用本槽位'' AFTER `suitable_materials`,
        ADD COLUMN `dedicated_instance_code` varchar(64) NULL DEFAULT NULL
            COMMENT ''专属实例编码(冗余，实例删除后仍可追溯)'' AFTER `dedicated_instance_id`',
    'SELECT ''column dedicated_instance_id already exists, skip'' AS msg');

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'wms_slot_info'
      AND INDEX_NAME = 'idx_dedicated_instance'
);

SET @ddl = IF(@idx_exists = 0,
    'ALTER TABLE wms_slot_info ADD INDEX `idx_dedicated_instance`(`dedicated_instance_id` ASC) USING BTREE',
    'SELECT ''index idx_dedicated_instance already exists, skip'' AS msg');

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
