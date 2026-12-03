package cn.boheng.frame.module.device.api.dto;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 设备选择条件 DTO（契约层）
 *
 * 调度域「选设备」时只给条件，不硬编 device_code（设备域职责，见架构文档 §二）。
 * 设备域按类型和在线状态筛选；占用状态由资源域负责。
 *
 * @author yinan
 */
@Data
public class DeviceSelectReqDTO implements Serializable {

    /**
     * 设备类型编码（必填，如 PLATE_READER）
     */
    private String deviceTypeCode;

    /**
     * 需要的动作编码（可空）。
     *
     * <p>填了则只返回<b>同时具备这些动作</b>的设备。动作是挂在设备类型上的
     * （{@code device_action.device_type_code}），因此实际按类型能力集过滤：
     * 任一动作未配置或已停用，整个类型都会被排除。</p>
     */
    private List<String> actionCodes;

    /**
     * @deprecated 设备域不判忙闲。占用与排队属资源调度职责（见架构原则），
     *             该字段保留仅为兼容旧调用方，传入不会改变任何结果。
     *             需要判忙闲请查 {@code device_command} 中未结束的命令数，或由调度域自行记账。
     */
    @Deprecated
    private Boolean requireIdle;

    /**
     * 是否要求在线（true=只返回 ONLINE 的设备；默认 true）
     */
    private Boolean requireOnline;

    /**
     * 返回数量上限（默认 1，即「选一台」）
     */
    private Integer limit;

}
