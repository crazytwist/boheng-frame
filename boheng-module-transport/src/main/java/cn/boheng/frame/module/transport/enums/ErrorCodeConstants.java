package cn.boheng.frame.module.transport.enums;

import cn.boheng.frame.framework.common.exception.ErrorCode;

/**
 * Transport 运输域错误码。
 *
 * <p>Transport 使用 1-006-000-000 段，避免与 Flow 的 1-005 段冲突。</p>
 */
public interface ErrorCodeConstants {

    /** 路线不存在或未启用。 */
    ErrorCode TRANSPORT_ROUTE_NOT_FOUND =
            new ErrorCode(1_006_000_000, "Transport 路线【{}】不存在或未启用");

    /** 路线主键不存在。 */
    ErrorCode TRANSPORT_ROUTE_NOT_EXISTS = new ErrorCode(1_006_000_001, "Transport 路线不存在");

    /** 路线编码重复。 */
    ErrorCode TRANSPORT_ROUTE_CODE_DUPLICATE = new ErrorCode(1_006_000_002, "Transport 路线编码【{}】已存在");

    /** 预置工作流键缺失。 */
    ErrorCode TRANSPORT_PRESET_FLOW_KEY_REQUIRED =
            new ErrorCode(1_006_000_003, "预置工作流模式下必须填写车端工作流键");

    /** 运输单不存在。 */
    ErrorCode TRANSPORT_ORDER_NOT_EXISTS = new ErrorCode(1_006_000_010, "运输单不存在");

    /** 槽位不存在。 */
    ErrorCode TRANSPORT_SLOT_NOT_FOUND = new ErrorCode(1_006_000_011, "槽位【{}】不存在");

    /** 物料实例不存在。 */
    ErrorCode TRANSPORT_MATERIAL_NOT_FOUND = new ErrorCode(1_006_000_013, "物料实例【{}】不存在");

    /** 运输单当前状态不能执行。 */
    ErrorCode TRANSPORT_ORDER_NOT_EXECUTABLE = new ErrorCode(1_006_000_014, "运输单【{}】当前状态为【{}】，不能执行");

    /** 物料未落在槽位上。 */
    ErrorCode TRANSPORT_MATERIAL_SLOT_MISSING =
            new ErrorCode(1_006_000_012, "物料【{}】未落在槽位上，请指定起点槽位");
}
