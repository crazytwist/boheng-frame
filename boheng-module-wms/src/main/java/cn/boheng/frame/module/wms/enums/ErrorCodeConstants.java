package cn.boheng.frame.module.wms.enums;

import cn.boheng.frame.framework.common.exception.ErrorCode;

/**
 * WMS 错误码枚举类
 *
 * wms 模块，使用 1-003-000-000 段
 *
 * @author yinan
 */
public interface ErrorCodeConstants {

    // ========== 区域树 1-003-000-000 ==========
    ErrorCode ZONE_NOT_EXISTS = new ErrorCode(1_003_000_000, "区域不存在");
    ErrorCode ZONE_CODE_DUPLICATE = new ErrorCode(1_003_000_001, "已经存在区域编码为【{}】的区域");
    ErrorCode ZONE_HAS_CHILDREN = new ErrorCode(1_003_000_002, "区域【{}】下仍有 {} 个子区域，不允许删除");
    ErrorCode ZONE_HAS_SLOTS = new ErrorCode(1_003_000_003, "区域【{}】下仍有 {} 个槽位，不允许删除");

    // ========== 槽位 1-003-001-000 ==========
    ErrorCode SLOT_NOT_EXISTS = new ErrorCode(1_003_001_000, "槽位不存在");
    ErrorCode SLOT_CODE_DUPLICATE = new ErrorCode(1_003_001_001, "已经存在槽位编码为【{}】的槽位");
    ErrorCode SLOT_GENERATE_ZONE_NOT_RACK = new ErrorCode(1_003_001_002, "区域【{}】不是料架类型，无法按布局生成槽位");
    ErrorCode SLOT_GENERATE_NO_LAYOUT = new ErrorCode(1_003_001_003, "区域【{}】未配置货架布局尺寸，无法生成槽位");
    ErrorCode SLOT_DISABLED = new ErrorCode(1_003_001_004, "槽位【{}】已停用，不允许上架");
    ErrorCode SLOT_ALREADY_OCCUPIED = new ErrorCode(1_003_001_005, "槽位【{}】已被占用，不允许重复上架");
    ErrorCode SLOT_DEDICATED_TO_OTHER = new ErrorCode(1_003_001_006, "槽位【{}】已预留给实例【{}】，不允许放其他实例");
    ErrorCode SLOT_DEDICATED_CAPACITY_LIMIT = new ErrorCode(1_003_001_007, "槽位【{}】容量为 {} 位，只有容量为 1 的槽位才能设置专属实例");
    ErrorCode SLOT_DEDICATED_OCCUPIED_BY_OTHER = new ErrorCode(1_003_001_008, "槽位【{}】当前被实例【{}】占用，请先移走再绑定专属实例");
    ErrorCode SLOT_DEDICATED_INSTANCE_DUPLICATE = new ErrorCode(1_003_001_009, "实例【{}】已预留在槽位【{}】，同一实例不能绑定多个槽位");

    // ========== 容器类型 1-003-002-000 ==========
    ErrorCode CONTAINER_TYPE_NOT_EXISTS = new ErrorCode(1_003_002_000, "容器类型不存在");
    ErrorCode CONTAINER_TYPE_CODE_DUPLICATE = new ErrorCode(1_003_002_001, "已经存在容器类型编码为【{}】的容器类型");

    // ========== 内容物定义 1-003-003-000 ==========
    ErrorCode CONTENT_DEF_NOT_EXISTS = new ErrorCode(1_003_003_000, "内容物定义不存在");
    ErrorCode CONTENT_DEF_CODE_DUPLICATE = new ErrorCode(1_003_003_001, "已经存在内容物编码为【{}】的内容物定义");

    // ========== 物料实例 1-003-004-000 ==========
    ErrorCode MATERIAL_INSTANCE_NOT_EXISTS = new ErrorCode(1_003_004_000, "物料实例不存在");
    ErrorCode MATERIAL_INSTANCE_CODE_DUPLICATE = new ErrorCode(1_003_004_001, "已经存在实例编码为【{}】的物料实例");
    ErrorCode MATERIAL_INSTANCE_PARENT_NOT_EXISTS = new ErrorCode(1_003_004_002, "父实例【{}】不存在");
    ErrorCode MATERIAL_INSTANCE_HAS_CHILDREN = new ErrorCode(1_003_004_003, "物料实例【{}】仍有子实例，不允许删除");
    ErrorCode MATERIAL_INSTANCE_BATCH_EMPTY = new ErrorCode(1_003_004_004, "批量创建的物料实例列表不能为空");
    ErrorCode MATERIAL_INSTANCE_BATCH_SIZE_LIMIT = new ErrorCode(1_003_004_005, "批量创建的数量不能超过 {} 条");
    ErrorCode MATERIAL_INSTANCE_SLOT_ONLY_TOP = new ErrorCode(1_003_004_006, "仅顶层实例允许落位槽位，子实例不允许落位");
    ErrorCode MATERIAL_INSTANCE_SLOT_ONLY_VIA_OPERATION = new ErrorCode(1_003_004_007,
            "落位请使用上架 / 下架 / 转移接口，更新接口不接受槽位字段（否则会绕过物料流水）");
    ErrorCode MATERIAL_INSTANCE_DELETE_CHILDREN_OUTSIDE = new ErrorCode(1_003_004_008,
            "实例【{}】仍有 {} 个子实例不在本次删除范围内，请连同其子实例一起选择，否则子树会悬空");

    // ========== 物料实例 · 上下架 / 转移 / 消耗 1-003-005-000 ==========
    ErrorCode INSTANCE_NOT_PLACED = new ErrorCode(1_003_005_000, "实例【{}】当前未落位，无法执行该操作");
    ErrorCode INSTANCE_ALREADY_PLACED = new ErrorCode(1_003_005_001, "实例【{}】已落位在槽位【{}】，请使用转移");
    ErrorCode INSTANCE_TRANSFER_SAME_SLOT = new ErrorCode(1_003_005_002, "目标槽位与当前槽位相同，无需转移");
    ErrorCode INSTANCE_CONSUME_EXCEED = new ErrorCode(1_003_005_004, "实例【{}】可消耗量不足：本次需要 {}，当前剩余 {}");
    ErrorCode INSTANCE_CONSUME_NOT_ENOUGH_CHILD = new ErrorCode(1_003_005_005, "容器【{}】可用子实例不足：需要 {} 个，实际可用 {} 个");
    ErrorCode INSTANCE_CONSUME_NO_CHILD = new ErrorCode(1_003_005_006, "容器【{}】没有子实例，无法按容器消耗");
    ErrorCode INSTANCE_CONSUME_STATUS_ILLEGAL = new ErrorCode(1_003_005_007, "实例【{}】当前状态为【{}】，不允许消耗");
    ErrorCode MOVEMENT_IDEMPOTENT_DUPLICATE = new ErrorCode(1_003_005_008, "重复的操作请求（幂等键【{}】已处理过）");
    ErrorCode INSTANCE_CONSUME_CONFLICT = new ErrorCode(1_003_005_009, "实例【{}】已被其他请求消耗，请刷新后重试");
    ErrorCode BATCH_PUT_IN_SLOTS_EMPTY = new ErrorCode(1_003_005_010, "批量铺货的目标槽位列表不能为空");
    ErrorCode BATCH_PUT_IN_MATERIAL_KIND_INVALID = new ErrorCode(1_003_005_011, "物料类型【{}】非法，仅支持 CONTENT / CONTAINER");
    ErrorCode BATCH_PUT_IN_CONTAINER_REQUIRED = new ErrorCode(1_003_005_012, "铺货试剂类物料必须指定容器类型");
    ErrorCode INSTANCE_USE_STATUS_ILLEGAL = new ErrorCode(1_003_005_013, "实例【{}】当前状态为【{}】，不允许标记为使用中");
    ErrorCode INSTANCE_RELEASE_STATUS_ILLEGAL = new ErrorCode(1_003_005_014, "实例【{}】当前状态为【{}】，不允许释放");
    ErrorCode INSTANCE_ALREADY_RESERVED = new ErrorCode(1_003_005_015, "实例【{}】已被预留（reservationId={}）");
    ErrorCode INSTANCE_RESERVATION_OWNER_MISMATCH = new ErrorCode(1_003_005_016,
            "实例【{}】预留归属不符：期望 reservationId={}, executionId={}");
    ErrorCode INSTANCE_RESERVATION_EXPIRED = new ErrorCode(1_003_005_017, "实例【{}】预留已过期（reservedUntil={}）");
    ErrorCode MOVEMENT_IDEMPOTENT_CONFLICT = new ErrorCode(1_003_005_018,
            "幂等键【{}】已用于其他操作/参数，拒绝回放不相干结果");
    ErrorCode INSTANCE_RESERVE_STATUS_ILLEGAL = new ErrorCode(1_003_005_019, "实例【{}】当前状态为【{}】，不允许预留");
    ErrorCode INSTANCE_RESERVE_UNTIL_INVALID = new ErrorCode(1_003_005_020, "预留到期时间必须晚于当前时间");
    ErrorCode INSTANCE_RESERVE_EMPTY = new ErrorCode(1_003_005_021, "预留实例列表不能为空");
    ErrorCode INSTANCE_RESERVE_DUPLICATE = new ErrorCode(1_003_005_022, "预留实例列表存在重复编号");

    // ========== 样本 1-003-006-000 ==========
    ErrorCode SAMPLE_NOT_EXISTS = new ErrorCode(1_003_006_000, "样本不存在");
    ErrorCode SAMPLE_ID_DUPLICATE = new ErrorCode(1_003_006_001, "已经存在样本编号为【{}】的样本");
    ErrorCode SAMPLE_ID_CONFLICT = new ErrorCode(1_003_006_005, "样本编号【{}】已存在但关键属性不一致，拒绝覆盖");
    ErrorCode SAMPLE_HAS_INSTANCES = new ErrorCode(1_003_006_002, "样本【{}】已生成 {} 个实例，不允许删除");
    ErrorCode SAMPLE_DERIVE_TYPE_INVALID = new ErrorCode(1_003_006_003, "衍生样本必须指定衍生类型（SPLIT/ALIQUOT/MERGE/ADD_REAGENT）");
    ErrorCode SAMPLE_STATUS_TRANSITION_INVALID = new ErrorCode(1_003_006_004, "样本【{}】不能从【{}】流转到【{}】");
    ErrorCode SAMPLE_INSTANTIATE_PARAM_INVALID = new ErrorCode(1_003_006_006, "样本实物化参数不合法：{}");
    ErrorCode SAMPLE_DERIVE_PARENT_REQUIRED = new ErrorCode(1_003_006_007, "衍生样本必须指定父样本编号");

}
