-- 搬运基础版菜单：目录 + 路线配置 + 运输单
-- 12840 原来是停用的「运输管理」占位，这里改成可用目录

UPDATE `system_menu`
SET `name` = '搬运管理',
    `permission` = '',
    `type` = 1,
    `sort` = 325,
    `parent_id` = 0,
    `path` = '/transport',
    `icon` = 'ep:van',
    `component` = NULL,
    `component_name` = NULL,
    `status` = 0,
    `visible` = b'1',
    `keep_alive` = b'1',
    `always_show` = b'1',
    `updater` = 'admin',
    `update_time` = NOW()
WHERE `id` = 12840;

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12841, '路线配置', '', 2, 1, 12840, 'route', 'ep:guide', 'transport/route/index', 'TransportRoute', 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12841);

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12842, '路线查询', 'transport:route:query', 3, 1, 12841, '', '', '', NULL, 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12842);

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12843, '路线新增', 'transport:route:create', 3, 2, 12841, '', '', '', NULL, 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12843);

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12844, '路线修改', 'transport:route:update', 3, 3, 12841, '', '', '', NULL, 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12844);

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12845, '路线删除', 'transport:route:delete', 3, 4, 12841, '', '', '', NULL, 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12845);

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12846, '运输单', '', 2, 2, 12840, 'order', 'ep:list', 'transport/order/index', 'TransportOrder', 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12846);

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12847, '运输单查询', 'transport:order:query', 3, 1, 12846, '', '', '', NULL, 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12847);

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 12848, '下运输单', 'transport:order:create', 3, 2, 12846, '', '', '', NULL, 0, b'1', b'1', b'1', 'admin', NOW(), 'admin', NOW(), b'0'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 12848);

-- 已有物料空间权限的角色同时授予搬运菜单（当前是普通角色 role_id=2）
INSERT INTO `system_role_menu` (`role_id`, `menu_id`, `creator`, `create_time`, `updater`, `update_time`, `deleted`, `tenant_id`)
SELECT rm.role_id, m.id, 'admin', NOW(), 'admin', NOW(), b'0', rm.tenant_id
FROM `system_role_menu` rm
JOIN (
    SELECT 12840 AS id UNION ALL SELECT 12841 UNION ALL SELECT 12842 UNION ALL SELECT 12843
    UNION ALL SELECT 12844 UNION ALL SELECT 12845 UNION ALL SELECT 12846 UNION ALL SELECT 12847 UNION ALL SELECT 12848
) m
WHERE rm.menu_id = 1348 AND rm.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM `system_role_menu` x
      WHERE x.role_id = rm.role_id AND x.menu_id = m.id AND x.deleted = 0
  );
