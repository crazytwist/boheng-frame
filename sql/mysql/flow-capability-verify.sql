-- ----------------------------------------------------------------------------
-- 能力验收：一条主流程覆盖当前已落地的编排能力（可重复执行）
--
-- 场景：标准品浓度复测
--   计算   script.run        浓度 > 阈值 → 出口 recheck，否则 pass
--   同步   device.command    读板 CAP-SYNC-01 / READ_ABS，仿真立即回
--   分支   route             recheck 进循环，pass 进直通标记，default 同 pass
--   循环   loop              循环体内再读一次板，最多 2 轮（while 必须写，空条件实际只跑 1 轮）
--   异步   device.command    孵育 CAP-CB-01 / INCUBATE，仿真受理后 2 秒自动回调
--   拉取   device.task       机械臂 CAP-PULL-01 / PICK，要机器端 claim + complete 才放行
--   子流程 subflow SINGLE    cap_dilute：把 factor 乘 10，得到稀释体积
--   汇总   script.run        等子流程和拉取任务都成功后，记下子流程组数
--
-- 图（依赖，不是画布从左到右的视觉顺序）：
--   calc_grade → baseline_read → grade_route
--        ├─ recheck → recheck_loop（体内 recheck_read → round_mark，2 轮）
--        └─ pass    → pass_note
--   grade_route 之后与分支并行：
--        async_incubate → dilute_child(cap_dilute)
--        pull_pick
--   summary 等 dilute_child 与 pull_pick
--
-- ★ 汇合点不要同时依赖两条互斥出口。分支裁剪会把「未选中出口的全部下游」标 SKIPPED，
--   连「另一条出口也指过来的汇合节点」一起裁掉。所以孵育 / 拉取 / 子流程只依赖路由节点，
--   和被选中的那条支路并行；整次运行仍要等循环或直通标记进入终态才收口。
--
-- 默认入参 concentration=12.5、threshold=10，走复测：
--   会打到同步读板（基线 1 次 + 循环内 2 次）、循环、回调、拉取、子流程。
-- 另起一次运行，入参 {"concentration":3} 走直通：
--   循环和循环内读板被裁掉，pass_note 会跑；回调、拉取、子流程仍会跑。
--
-- 用法：
--   1. 本脚本灌库（草稿，不代发布——发布要算 checksum，子流程还必须先于主流程发布）
--   2. 先发布 cap_dilute，再发布 cap_verify
--   3. 启动 cap_verify。不传参即用默认入参
--   4. 跑到 pull_pick 会停住，按文末 curl 认领并回报，summary 才会成功
--
-- 依赖：flow_definition / flow_step / flow_node、device_info / device_action /
--       device_simulate_profile 已建；本地库 tenant_id = 1
-- ----------------------------------------------------------------------------

SET NAMES utf8mb4;

-- ======================== 0. 清掉上一版验收数据 ========================
DELETE n FROM flow_node n
INNER JOIN flow_definition d ON d.id = n.definition_id
WHERE d.tenant_id = 1 AND d.pipeline_key IN ('cap_dilute', 'cap_verify');

DELETE FROM flow_definition
WHERE tenant_id = 1 AND pipeline_key IN ('cap_dilute', 'cap_verify');

DELETE FROM flow_step
WHERE tenant_id = 1 AND step_key IN (
    'cap_grade', 'cap_read', 'cap_round', 'cap_pass',
    'cap_incubate', 'cap_pick', 'cap_summary', 'cap_dilute_calc'
);

DELETE FROM device_simulate_profile
WHERE tenant_id = 1 AND device_code IN ('CAP-SYNC-01', 'CAP-CB-01');

DELETE FROM device_info
WHERE tenant_id = 1 AND device_code IN ('CAP-SYNC-01', 'CAP-CB-01', 'CAP-PULL-01');

DELETE FROM device_action
WHERE tenant_id = 1 AND device_type_code IN ('CAP_READER', 'CAP_INCUBATOR', 'CAP_ROBOT');

-- 设备类型字典（已有则跳过）。给设计器下拉用，引擎不读这张表
INSERT INTO system_dict_data (`sort`, `label`, `value`, `dict_type`, `status`, `color_type`,
                              `css_class`, `remark`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 90, '验收读板器', 'CAP_READER', 'device_type', 0, 'primary', '', '能力验收：同步读板', 'system', NOW(), 'system', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM system_dict_data
    WHERE dict_type = 'device_type' AND value = 'CAP_READER' AND deleted = b'0'
);
INSERT INTO system_dict_data (`sort`, `label`, `value`, `dict_type`, `status`, `color_type`,
                              `css_class`, `remark`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 91, '验收孵育器', 'CAP_INCUBATOR', 'device_type', 0, 'warning', '', '能力验收：回调异步', 'system', NOW(), 'system', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM system_dict_data
    WHERE dict_type = 'device_type' AND value = 'CAP_INCUBATOR' AND deleted = b'0'
);
INSERT INTO system_dict_data (`sort`, `label`, `value`, `dict_type`, `status`, `color_type`,
                              `css_class`, `remark`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 92, '验收机械臂', 'CAP_ROBOT', 'device_type', 0, 'success', '', '能力验收：拉取任务', 'system', NOW(), 'system', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM system_dict_data
    WHERE dict_type = 'device_type' AND value = 'CAP_ROBOT' AND deleted = b'0'
);

-- ======================== 1. 三台仿真设备 ========================
INSERT INTO device_action (id, device_type_code, action_code, action_name, source, result_mode,
                           callback_timeout_sec, status, tenant_id, creator)
VALUES (930101, 'CAP_READER',    'READ_ABS', '读吸光度', 'MANUAL', 'SYNC_RETURN', NULL, 0, 1, 'system'),
       (930102, 'CAP_INCUBATOR', 'INCUBATE', '孵育',     'MANUAL', 'CALLBACK',    180,  0, 1, 'system'),
       (930103, 'CAP_ROBOT',     'PICK',     '抓取',     'MANUAL', 'CALLBACK',    NULL, 0, 1, 'system');

INSERT INTO device_info (id, device_code, device_name, device_type_code, model, vendor,
                         driver_type, status, connection_type, task_mode, simulation_mode,
                         callback_enabled, callback_timeout_sec, concurrency_policy, remark, tenant_id, creator)
VALUES (930201, 'CAP-SYNC-01', '验收读板器', 'CAP_READER', 'CAP-R1', '伯珩仿真',
        'HTTP', 'ONLINE', 'HTTP', 'PUSH', b'1',
        b'0', NULL, 'EXCLUSIVE', '能力验收：同步读数，仿真立即回', 1, 'system'),
       (930202, 'CAP-CB-01', '验收孵育器', 'CAP_INCUBATOR', 'CAP-I1', '伯珩仿真',
        'HTTP', 'ONLINE', 'HTTP', 'PUSH', b'1',
        b'1', 180, 'EXCLUSIVE', '能力验收：受理后 2 秒由仿真设备回调', 1, 'system'),
       (930203, 'CAP-PULL-01', '验收机械臂', 'CAP_ROBOT', 'CAP-A1', '伯珩仿真',
        'HTTP', 'ONLINE', 'HTTP', 'PULL', b'1',
        b'0', NULL, 'EXCLUSIVE', '能力验收：device.task 拉取，不走 HTTP 下发', 1, 'system');

INSERT INTO device_simulate_profile (id, device_id, device_code, action_code, return_mode,
                                     async_wait_ms, poll_interval_ms, poll_max_times,
                                     response_body, status, tenant_id, creator)
VALUES (930301, 930201, 'CAP-SYNC-01', 'READ_ABS', 'SYNC', 0, 1000, 30,
        '{"status":"DONE","absorbance":0.842,"sampleCode":"${sampleCode}"}', 0, 1, 'system'),
       (930302, 930202, 'CAP-CB-01', 'INCUBATE', 'CALLBACK', 2000, 1000, 30,
        '{"status":"DONE","incubated":true,"sampleCode":"${sampleCode}"}', 0, 1, 'system');

-- ======================== 2. 能力目录 ========================
INSERT INTO flow_step (id, step_key, name, step_type, type_config, output_schema,
                       timeout_ms, max_attempts, remark, status, tenant_id, creator)
VALUES
    (930401, 'cap_grade', '浓度判定', 'script.run',
     JSON_OBJECT('expression', 'concentration > threshold ? ''recheck'' : ''pass''', 'resultKey', 'grade'),
     JSON_OBJECT('grade', 'recheck 复测 / pass 直通'),
     60000, 1, '计算模块：比较浓度和阈值，产出路由出口名', 0, 1, 'system'),
    (930402, 'cap_read', '读吸光度', 'device.command',
     JSON_OBJECT('deviceCode', 'CAP-SYNC-01', 'actionCode', 'READ_ABS'),
     JSON_OBJECT('absorbance', '吸光度', 'status', '设备状态', 'sampleCode', '回显的样品编号'),
     60000, 1, '同步设备：仿真 SYNC，下发当次就返回', 0, 1, 'system'),
    (930403, 'cap_round', '轮次占位', 'script.run',
     JSON_OBJECT('expression', '1', 'resultKey', 'tick'),
     JSON_OBJECT('tick', '循环体走完的标记'),
     60000, 1, '循环体出口。本身不决定是否再转，轮次由 loop.whileExpression 管', 0, 1, 'system'),
    (930404, 'cap_pass', '直通标记', 'script.run',
     JSON_OBJECT('expression', '''pass''', 'resultKey', 'note'),
     JSON_OBJECT('note', '直通支路标记'),
     60000, 1, '分支的 pass / default 出口', 0, 1, 'system'),
    (930405, 'cap_incubate', '孵育', 'device.command',
     JSON_OBJECT('deviceCode', 'CAP-CB-01', 'actionCode', 'INCUBATE', 'awaitTimeoutSec', 180),
     JSON_OBJECT('incubated', '是否孵育完成', 'status', '设备状态', 'sampleCode', '回显的样品编号'),
     60000, 1, '异步设备：HTTP 受理后节点等待回调。仿真 2 秒后自己回调', 0, 1, 'system'),
    (930406, 'cap_pick', '抓取', 'device.task',
     JSON_OBJECT('deviceCode', 'CAP-PULL-01', 'actionCode', 'PICK'),
     JSON_OBJECT('picked', '机器端回报是否抓到'),
     600000, 1, '拉取任务：入队后挂起，等 claim/complete。超时 10 分钟', 0, 1, 'system'),
    (930407, 'cap_summary', '验收汇总', 'script.run',
     JSON_OBJECT('expression', 'children', 'resultKey', 'childCount'),
     JSON_OBJECT('childCount', '子流程实际拉起的组数'),
     60000, 1, '子流程和拉取都成功后记一笔', 0, 1, 'system'),
    (930408, 'cap_dilute_calc', '稀释计算', 'script.run',
     JSON_OBJECT('expression', 'factor * 10', 'resultKey', 'volumeUl'),
     JSON_OBJECT('volumeUl', '稀释体积，微升'),
     60000, 1, '子流程里的计算：factor 乘 10', 0, 1, 'system');

-- ======================== 3. 子流程 cap_dilute ========================
INSERT INTO flow_definition (id, pipeline_key, version, name, remark, input_params, status, tenant_id, creator)
VALUES (930501, 'cap_dilute', 1, '稀释计算',
        '能力验收子流程。主流程以 SINGLE 引用，入参 factor 默认 2，产出 volumeUl = factor * 10',
        JSON_OBJECT('factor', 2, '__comments__', JSON_OBJECT('factor', '稀释倍数，体积 = 倍数 × 10 µL')),
        'DRAFT', 1, 'system');

INSERT INTO flow_node (id, definition_id, step_id, node_id, name, sort_no, depends_on,
                       input_mapping, output_mapping, x, y, tenant_id, creator)
VALUES (930601, 930501, 930408, 'dilute_calc', '稀释计算', 0, JSON_ARRAY(),
        JSON_ARRAY(JSON_OBJECT('param', 'factor', 'source', 'INPUT', 'field', 'factor')),
        JSON_OBJECT('volumeUl', 'volumeUl'),
        80, 80, 1, 'system');

-- ======================== 4. 主流程 cap_verify ========================
INSERT INTO flow_definition (id, pipeline_key, version, name, remark, input_params, status, tenant_id, creator)
VALUES (930502, 'cap_verify', 1, '能力验收主流程',
        '计算 → 同步读板 → 分支（复测循环 / 直通）→ 并行：回调孵育后进稀释子流程、机械臂拉取 → 汇总',
        JSON_OBJECT(
            'sampleCode', 'STD-001',
            'concentration', 12.5,
            'threshold', 10,
            '__comments__', JSON_OBJECT(
                'sampleCode', '样品编号，会回显进设备报文',
                'concentration', '浓度 mg/L。大于阈值走复测，否则走直通',
                'threshold', '复测阈值，默认 10'
            )
        ),
        'DRAFT', 1, 'system');

-- 路由的 type_config.branches 与 flow_node.branches 必须一致：
-- 执行器拿 type_config 对出口名，调度器拿 branches 列裁图
INSERT INTO flow_node (id, definition_id, step_id, node_id, name, sort_no, depends_on,
                       step_type, type_config, input_mapping, output_mapping,
                       join_policy, branches, x, y, tenant_id, creator)
VALUES
    (930611, 930502, 930401, 'calc_grade', '浓度判定', 0, JSON_ARRAY(),
     NULL, NULL,
     JSON_ARRAY(
         JSON_OBJECT('param', 'concentration', 'source', 'INPUT', 'field', 'concentration'),
         JSON_OBJECT('param', 'threshold', 'source', 'INPUT', 'field', 'threshold')
     ),
     JSON_OBJECT('grade', 'grade'),
     NULL, NULL, 80, 80, 1, 'system'),

    (930612, 930502, 930402, 'baseline_read', '基线读板', 1, JSON_ARRAY('calc_grade'),
     NULL, NULL,
     JSON_ARRAY(JSON_OBJECT('param', 'sampleCode', 'source', 'INPUT', 'field', 'sampleCode')),
     JSON_OBJECT('absorbance', 'absorbance'),
     NULL, NULL, 320, 80, 1, 'system'),

    (930613, 930502, NULL, 'grade_route', '浓度分支', 2, JSON_ARRAY('calc_grade', 'baseline_read'),
     'route',
     JSON_OBJECT(
         'router', JSON_OBJECT('kind', 'expression', 'expression', 'grade'),
         'matchMode', 'EXCLUSIVE',
         'missingKeyPolicy', 'default',
         'branches', JSON_OBJECT(
             'recheck', JSON_ARRAY('recheck_loop'),
             'pass', JSON_ARRAY('pass_note'),
             'default', JSON_ARRAY('pass_note')
         )
     ),
     JSON_ARRAY(JSON_OBJECT('param', 'grade', 'source', 'NODE', 'nodeId', 'calc_grade', 'field', 'grade')),
     NULL,
     'ALL_SUCCESS',
     JSON_OBJECT(
         'recheck', JSON_ARRAY('recheck_loop'),
         'pass', JSON_ARRAY('pass_note'),
         'default', JSON_ARRAY('pass_note')
     ),
     560, 80, 1, 'system'),

    -- 循环体：sort 3～4 的闭区间。循环节点自己的 sort 必须在区间外面
    (930614, 930502, 930402, 'recheck_read', '复测读板', 3, JSON_ARRAY('grade_route'),
     NULL, NULL,
     JSON_ARRAY(JSON_OBJECT('param', 'sampleCode', 'source', 'INPUT', 'field', 'sampleCode')),
     JSON_OBJECT('absorbance', 'absorbance'),
     NULL, NULL, 800, 220, 1, 'system'),

    (930615, 930502, 930403, 'round_mark', '轮次占位', 4, JSON_ARRAY('recheck_read'),
     NULL, NULL, NULL,
     JSON_OBJECT('tick', 'tick'),
     NULL, NULL, 1040, 220, 1, 'system'),

    (930616, 930502, NULL, 'recheck_loop', '复测循环', 5, JSON_ARRAY('grade_route'),
     'loop',
     JSON_OBJECT(
         'bodyEntryNodeId', 'recheck_read',
         'bodyExitNodeId', 'round_mark',
         'maxIterations', 2,
         'whileExpression', 'true'
     ),
     NULL, NULL, NULL, NULL, 1280, 220, 1, 'system'),

    (930617, 930502, 930404, 'pass_note', '直通标记', 6, JSON_ARRAY('grade_route'),
     NULL, NULL, NULL,
     JSON_OBJECT('note', 'note'),
     NULL, NULL, 800, 20, 1, 'system'),

    -- 与分支并行，只依赖路由，避免被未选中出口连带裁掉
    (930618, 930502, 930405, 'async_incubate', '孵育等待', 7, JSON_ARRAY('grade_route'),
     NULL, NULL,
     JSON_ARRAY(JSON_OBJECT('param', 'sampleCode', 'source', 'INPUT', 'field', 'sampleCode')),
     JSON_OBJECT('incubated', 'incubated'),
     NULL, NULL, 800, 420, 1, 'system'),

    (930619, 930502, 930406, 'pull_pick', '机械臂抓取', 8, JSON_ARRAY('grade_route'),
     NULL, NULL,
     JSON_ARRAY(JSON_OBJECT('param', 'sampleCode', 'source', 'INPUT', 'field', 'sampleCode')),
     JSON_OBJECT('picked', 'picked'),
     NULL, NULL, 1040, 420, 1, 'system'),

    (930620, 930502, NULL, 'dilute_child', '稀释子流程', 9, JSON_ARRAY('async_incubate'),
     'subflow',
     JSON_OBJECT(
         'dispatchMode', 'SINGLE',
         'pipelineKey', 'cap_dilute',
         'version', 1,
         'inputJson', '{"factor":2}'
     ),
     NULL, NULL, NULL, NULL, 1280, 420, 1, 'system'),

    (930621, 930502, 930407, 'summary', '验收汇总', 10, JSON_ARRAY('dilute_child', 'pull_pick'),
     NULL, NULL,
     JSON_ARRAY(
         JSON_OBJECT('param', 'children', 'source', 'NODE', 'nodeId', 'dilute_child', 'field', 'children'),
         JSON_OBJECT('param', 'picked', 'source', 'NODE', 'nodeId', 'pull_pick', 'field', 'picked')
     ),
     JSON_OBJECT('childCount', 'childCount'),
     'ALL_SUCCESS', NULL, 1520, 420, 1, 'system');

-- ----------------------------------------------------------------------------
-- 5. 机械臂回报（pull_pick 不会自己完成）
--
-- 开发态端口一般是 48080。tenant-id 必须是 1。
--
-- (1) 认领
-- curl -X POST 'http://localhost:48080/app-api/flow/device-task/claim' \
--   -H 'Content-Type: application/json' -H 'tenant-id: 1' \
--   -d '{"deviceCode":"CAP-PULL-01","actionCode":"PICK","workerId":"cap-verify"}'
--
-- (2) 用响应里的 taskNo、callbackToken 回报。picked 会进 summary 的入参快照
-- curl -X POST 'http://localhost:48080/app-api/flow/device-task/complete' \
--   -H 'Content-Type: application/json' -H 'tenant-id: 1' \
--   -d '{"taskNo":"<taskNo>","callbackToken":"<callbackToken>","success":true,"resultJson":"{\"picked\":true}"}'
--
-- 孵育不用手工回报：仿真档案 return_mode=CALLBACK、async_wait_ms=2000，
-- 平台受理后约 2 秒自己打回调，async_incubate 随后放行，才启动 cap_dilute。
-- ----------------------------------------------------------------------------
