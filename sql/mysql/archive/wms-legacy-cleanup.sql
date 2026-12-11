-- =============================================================================
-- 物料域历史残留清理（A-09 · 幂等可重复执行）
--
-- 目的：把从旧版 wms.sql（18 表 v1.4）演进而来的存量库对齐到权威基线 wms-final.sql（7 表）。
--   1. 删除 12 张芋道旧单据/库存遗留表（全仓代码与菜单 0 引用）
--   2. 删除废弃表 wms_zone_material_type（全仓 0 引用）
--   3. 删除 5 张在用主表上已迁入 ext_data 或废弃的 27 个孤儿列及 3 个关联索引
--
-- 注意：
--   - 新建环境直接执行 wms-final.sql 即可，不需要跑本脚本。
--   - 存量环境执行前请先 mysqldump 备份。
-- =============================================================================

SET NAMES utf8mb4;

-- 1. 删除 12 张芋道遗留表 + 1 张废弃关联表
DROP TABLE IF EXISTS `wms_check_order_detail`;
DROP TABLE IF EXISTS `wms_check_order`;
DROP TABLE IF EXISTS `wms_in_order_detail`;
DROP TABLE IF EXISTS `wms_in_order`;
DROP TABLE IF EXISTS `wms_inventory_history`;
DROP TABLE IF EXISTS `wms_inventory`;
DROP TABLE IF EXISTS `wms_material_batch`;
DROP TABLE IF EXISTS `wms_material_info`;
DROP TABLE IF EXISTS `wms_move_order_detail`;
DROP TABLE IF EXISTS `wms_move_order`;
DROP TABLE IF EXISTS `wms_out_order_detail`;
DROP TABLE IF EXISTS `wms_out_order`;
DROP TABLE IF EXISTS `wms_zone_material_type`;

-- 2. 幂等删索引 & 删列辅助过程（执行完即清理）
DROP PROCEDURE IF EXISTS `wms_drop_index_if_exists`;
DROP PROCEDURE IF EXISTS `wms_drop_column_if_exists`;

DELIMITER $$

CREATE PROCEDURE `wms_drop_index_if_exists`(IN p_table VARCHAR(64), IN p_index VARCHAR(64))
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND INDEX_NAME = p_index
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` DROP INDEX `', p_index, '`');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

CREATE PROCEDURE `wms_drop_column_if_exists`(IN p_table VARCHAR(64), IN p_col VARCHAR(64))
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND COLUMN_NAME = p_col
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` DROP COLUMN `', p_col, '`');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

DELIMITER ;

-- 3. 先删孤儿列上的旧索引
CALL wms_drop_index_if_exists('wms_material_instance', 'idx_batch_no');
CALL wms_drop_index_if_exists('wms_material_instance', 'idx_expired');
CALL wms_drop_index_if_exists('wms_material_instance', 'idx_source_execution');

-- 4. 删除 5 张主表上的孤儿列（均已迁入 ext_data 或废弃，wms-final.sql 与 DO 均不含）
-- wms_zone_info (4)
CALL wms_drop_column_if_exists('wms_zone_info', 'address');
CALL wms_drop_column_if_exists('wms_zone_info', 'rack_cols');
CALL wms_drop_column_if_exists('wms_zone_info', 'rack_rows');
CALL wms_drop_column_if_exists('wms_zone_info', 'slot_capacity');

-- wms_slot_info (3)
CALL wms_drop_column_if_exists('wms_slot_info', 'col_no');
CALL wms_drop_column_if_exists('wms_slot_info', 'layer_no');
CALL wms_drop_column_if_exists('wms_slot_info', 'row_no');

-- wms_container_type (8)
CALL wms_drop_column_if_exists('wms_container_type', 'material');
CALL wms_drop_column_if_exists('wms_container_type', 'max_nest_depth');
CALL wms_drop_column_if_exists('wms_container_type', 'size_x_mm');
CALL wms_drop_column_if_exists('wms_container_type', 'size_y_mm');
CALL wms_drop_column_if_exists('wms_container_type', 'size_z_mm');
CALL wms_drop_column_if_exists('wms_container_type', 'temp_max');
CALL wms_drop_column_if_exists('wms_container_type', 'temp_min');
CALL wms_drop_column_if_exists('wms_container_type', 'well_spacing_mm');

-- wms_content_def (1)
CALL wms_drop_column_if_exists('wms_content_def', 'require_batch');

-- wms_material_instance (11)
CALL wms_drop_column_if_exists('wms_material_instance', 'batch_no');
CALL wms_drop_column_if_exists('wms_material_instance', 'concentration');
CALL wms_drop_column_if_exists('wms_material_instance', 'depth');
CALL wms_drop_column_if_exists('wms_material_instance', 'expired_at');
CALL wms_drop_column_if_exists('wms_material_instance', 'last_clean_time');
CALL wms_drop_column_if_exists('wms_material_instance', 'lot_no');
CALL wms_drop_column_if_exists('wms_material_instance', 'opened_at');
CALL wms_drop_column_if_exists('wms_material_instance', 'received_at');
CALL wms_drop_column_if_exists('wms_material_instance', 'reuse_count');
CALL wms_drop_column_if_exists('wms_material_instance', 'source_execution_id');
CALL wms_drop_column_if_exists('wms_material_instance', 'source_node_id');

-- 5. 清理临时存储过程
DROP PROCEDURE IF EXISTS `wms_drop_index_if_exists`;
DROP PROCEDURE IF EXISTS `wms_drop_column_if_exists`;
