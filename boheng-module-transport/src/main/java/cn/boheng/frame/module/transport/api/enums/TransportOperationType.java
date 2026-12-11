package cn.boheng.frame.module.transport.api.enums;

/**
 * Transport 领域标准动作类型（与具体厂商协议解耦）。
 */
public enum TransportOperationType {
    /** 从源工位取料至车载库位。 */
    PICK_TO_ROBOT,
    /** 移动底盘至目标站点。 */
    MOVE_TO_STATION,
    /** 从车载库位放料至目标工位。 */
    PLACE_FROM_ROBOT,
    /** 复合三段打包搬运（取+运+放）。 */
    COMPOSITE_TRANSFER,
    /** 执行车端预置工作流。 */
    RUN_PRESET_FLOW,
    /** 响应车端 waitSignal，通知继续执行。 */
    RESUME_TASK,
    /** 整机控制（初始化/暂停/终止/回等待位/回充）。 */
    ROBOT_CONTROL,
    /** 打开门禁/机台舱门。 */
    OPEN_DOOR,
    /** 关闭门禁/机台舱门。 */
    CLOSE_DOOR,
    /** 交接核验。 */
    VERIFY,
    /** WMS 落位与移动流水。 */
    UPDATE_LOCATION,
    /** 释放槽位预约。 */
    RELEASE_SLOT
}
