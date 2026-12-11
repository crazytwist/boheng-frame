-- =============================================================================
-- Transport 运输域：AGV 车辆档案、车载库位与管理菜单（幂等，可重复执行）
-- 底座: boheng-frame    目标库: MySQL 8.0+
-- =============================================================================

SET NAMES utf8mb4;

-- ----------------------------------------------------------------------------
-- 1. transport_vehicle 运载车辆档案与实时状态快照（一车一行）
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `transport_vehicle` (
    `id`                         bigint        NOT NULL COMMENT '主键(雪花)',
    `vehicle_code`               varchar(64)   NOT NULL COMMENT '车辆编码(租户内唯一，如 AGV-SIM-01)',
    `vehicle_name`               varchar(128)  NOT NULL COMMENT '车辆名称',
    `vehicle_type`               varchar(32)   NOT NULL DEFAULT 'COMPOUND_AGV' COMMENT '车辆类型: COMPOUND_AGV/AMR/CONVEYOR',
    `protocol_type`              varchar(64)   NOT NULL DEFAULT 'STANDARD_AGV_V1' COMMENT '协议适配器类型',
    `endpoint_url`               varchar(255)  NOT NULL COMMENT '车端接口根地址',
    `supported_cargo_kinds`      varchar(64)   NOT NULL DEFAULT 'PLATE,TUBE' COMMENT '支持的载荷大类(逗号分隔): PLATE/TUBE',
    `min_dispatch_battery_pct`   int           NOT NULL DEFAULT 20 COMMENT '最低允许派单电量(0-100)',
    `charge_trigger_battery_pct` int           NOT NULL DEFAULT 15 COMMENT '建议回充电量阈值(0-100)',
    `heartbeat_timeout_sec`      int           NOT NULL DEFAULT 15 COMMENT '心跳超时秒数(0表示不校验)',
    `run_state`                  varchar(32)   NOT NULL DEFAULT 'IDLE' COMMENT '运行状态: IDLE/RUNNING/CHARGING/ERROR/OFFLINE',
    `battery_pct`                int           NOT NULL DEFAULT 100 COMMENT '当前电量(0-100)',
    `current_station`            varchar(64)   NULL COMMENT '当前位置(站点如 LM1 或区间 LM1-LM2)',
    `current_order_id`           bigint        NULL COMMENT '当前正在执行的运输单ID(空表示空闲)',
    `last_heartbeat_at`          datetime      NULL COMMENT '最近一次遥测/查询同步时间',
    `enabled`                    tinyint       NOT NULL DEFAULT 1 COMMENT '是否启用: 1 启用 / 0 停用',
    `remark`                     varchar(512)  NULL COMMENT '备注',
    `version`                    int           NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    `creator`                    varchar(64)   NULL DEFAULT '' COMMENT '创建者',
    `create_time`                datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`                    varchar(64)   NULL DEFAULT '' COMMENT '更新者',
    `update_time`                datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`                    bit(1)        NOT NULL DEFAULT b'0' COMMENT '是否删除',
    `tenant_id`                  bigint        NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (`id`) USING BTREE,
    KEY `idx_transport_vehicle_code` (`tenant_id`, `vehicle_code`),
    KEY `idx_transport_vehicle_dispatch` (`tenant_id`, `enabled`, `run_state`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = 'Transport运载车辆档案与实时快照';

-- ----------------------------------------------------------------------------
-- 2. transport_vehicle_slot AGV 车载库位（一车多行，逻辑占用与物理感应分离）
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `transport_vehicle_slot` (
    `id`                   bigint        NOT NULL COMMENT '主键(雪花)',
    `vehicle_id`           bigint        NOT NULL COMMENT '所属车辆ID',
    `vehicle_code`         varchar(64)   NOT NULL COMMENT '所属车辆编码冗余',
    `area_code`            varchar(64)   NOT NULL DEFAULT 'HC_1' COMMENT '车载区域编码(对应协议 agvArea)',
    `pos_code`             varchar(64)   NOT NULL COMMENT '车载位号(对应协议 agvPos，如 1/2)',
    `cargo_kind`           varchar(16)   NOT NULL DEFAULT 'ANY' COMMENT '可承载大类: PLATE/TUBE/ANY',
    `plate_type`           varchar(64)   NULL COMMENT '适配托板/工装类型(为空不限)',
    `sort_no`              int           NOT NULL DEFAULT 10 COMMENT '优先分配顺序，越小越优先',
    `alloc_status`         varchar(32)   NOT NULL DEFAULT 'FREE' COMMENT '逻辑占用态: FREE/RESERVED/OCCUPIED/FAULT',
    `sensor_occupied`      tinyint       NOT NULL DEFAULT 0 COMMENT '传感器物理有无: 0 无 / 1 有',
    `occupied_order_id`    bigint        NULL COMMENT '当前占用运输单ID',
    `occupied_item_id`     bigint        NULL COMMENT '当前占用运输明细ID',
    `material_instance_id` bigint        NULL COMMENT '当前承载物料实例ID',
    `last_sync_at`         datetime      NULL COMMENT '传感器最近同步时间',
    `enabled`              tinyint       NOT NULL DEFAULT 1 COMMENT '是否启用: 1 启用 / 0 停用',
    `remark`               varchar(255)  NULL COMMENT '备注',
    `version`              int           NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    `creator`              varchar(64)   NULL DEFAULT '' COMMENT '创建者',
    `create_time`          datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`              varchar(64)   NULL DEFAULT '' COMMENT '更新者',
    `update_time`          datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`              bit(1)        NOT NULL DEFAULT b'0' COMMENT '是否删除',
    `tenant_id`            bigint        NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (`id`) USING BTREE,
    KEY `idx_transport_vslot_vehicle` (`tenant_id`, `vehicle_id`, `sort_no`),
    KEY `idx_transport_vslot_pos` (`tenant_id`, `vehicle_code`, `area_code`, `pos_code`),
    KEY `idx_transport_vslot_order` (`tenant_id`, `occupied_order_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = 'Transport车载库位';

-- ----------------------------------------------------------------------------
-- 3. 本地默认仿真车与 2 个车载库位（幂等种子）
-- ----------------------------------------------------------------------------
INSERT INTO `transport_vehicle` (
    `id`, `vehicle_code`, `vehicle_name`, `vehicle_type`, `protocol_type`, `endpoint_url`,
    `supported_cargo_kinds`, `min_dispatch_battery_pct`, `charge_trigger_battery_pct`, `heartbeat_timeout_sec`,
    `run_state`, `battery_pct`, `current_station`, `enabled`, `remark`, `version`,
    `creator`, `create_time`, `updater`, `update_time`, `deleted`, `tenant_id`
)
SELECT
    2131400000000000001, 'AGV-SIM-01', '本地仿真复合机器人 01', 'COMPOUND_AGV', 'STANDARD_AGV_V1',
    'http://127.0.0.1:48180/stub/1/device/AGV-SIM-01',
    'PLATE,TUBE', 20, 15, 0,
    'IDLE', 95, 'LM1', 1, '默认本地仿真车，heartbeat_timeout_sec=0 便于本地联调', 0,
    'admin', NOW(), 'admin', NOW(), b'0', 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `transport_vehicle` WHERE `tenant_id` = 0 AND `vehicle_code` = 'AGV-SIM-01' AND `deleted` = b'0'
);

INSERT INTO `transport_vehicle_slot` (
    `id`, `vehicle_id`, `vehicle_code`, `area_code`, `pos_code`, `cargo_kind`,
    `sort_no`, `alloc_status`, `sensor_occupied`, `enabled`, `remark`, `version`,
    `creator`, `create_time`, `updater`, `update_time`, `deleted`, `tenant_id`
)
SELECT
    2131400000000000101, v.`id`, v.`vehicle_code`, 'HC_1', '1', 'ANY',
    10, 'FREE', 0, 1, '1号车载库位', 0,
    'admin', NOW(), 'admin', NOW(), b'0', 0
FROM `transport_vehicle` v
WHERE v.`tenant_id` = 0 AND v.`vehicle_code` = 'AGV-SIM-01' AND v.`deleted` = b'0'
  AND NOT EXISTS (
      SELECT 1 FROM `transport_vehicle_slot` s
      WHERE s.`tenant_id` = 0 AND s.`vehicle_id` = v.`id` AND s.`area_code` = 'HC_1' AND s.`pos_code` = '1' AND s.`deleted` = b'0'
  );

INSERT INTO `transport_vehicle_slot` (
    `id`, `vehicle_id`, `vehicle_code`, `area_code`, `pos_code`, `cargo_kind`,
    `sort_no`, `alloc_status`, `sensor_occupied`, `enabled`, `remark`, `version`,
    `creator`, `create_time`, `updater`, `update_time`, `deleted`, `tenant_id`
)
SELECT
    2131400000000000102, v.`id`, v.`vehicle_code`, 'HC_1', '2', 'ANY',
    20, 'FREE', 0, 1, '2号车载库位', 0,
    'admin', NOW(), 'admin', NOW(), b'0', 0
FROM `transport_vehicle` v
WHERE v.`tenant_id` = 0 AND v.`vehicle_code` = 'AGV-SIM-01' AND v.`deleted` = b'0'
  AND NOT EXISTS (
      SELECT 1 FROM `transport_vehicle_slot` s
      WHERE s.`tenant_id` = 0 AND s.`vehicle_id` = v.`id` AND s.`area_code` = 'HC_1' AND s.`pos_code` = '2' AND s.`deleted` = b'0'
  );

-- ----------------------------------------------------------------------------
-- 4. 菜单：搬运管理 -> AGV 车辆（12849 ~ 12853）
-- ----------------------------------------------------------------------------
INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12849, 'AGV车辆', '', 2, 3, 12840, 'vehicle', 'ep:cpu', 'transport/vehicle/index', 'TransportVehicle', 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12849);

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12850, '车辆查询', 'transport:vehicle:query', 3, 1, 12849, '', '', '', NULL, 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12850);

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12851, '车辆新增', 'transport:vehicle:create', 3, 2, 12849, '', '', '', NULL, 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12851);

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12852, '车辆修改', 'transport:vehicle:update', 3, 3, 12849, '', '', '', NULL, 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12852);

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12853, '车辆删除', 'transport:vehicle:delete', 3, 4, 12849, '', '', '', NULL, 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12853);

INSERT INTO `system_role_menu` (`role_id`, `menu_id`, `creator`, `create_time`, `updater`, `update_time`, `deleted`, `tenant_id`)
SELECT rm.role_id, m.id, 'admin', NOW(), 'admin', NOW(), b'0', rm.tenant_id
FROM `system_role_menu` rm
JOIN (
    SELECT 12849 AS id UNION ALL SELECT 12850 UNION ALL SELECT 12851 UNION ALL SELECT 12852 UNION ALL SELECT 12853
) m
WHERE rm.menu_id = 1348 AND rm.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM `system_role_menu` x
      WHERE x.role_id = rm.role_id AND x.menu_id = m.id AND x.deleted = 0
  );
