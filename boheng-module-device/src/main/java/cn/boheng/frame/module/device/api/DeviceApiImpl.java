package cn.boheng.frame.module.device.api;

import cn.boheng.frame.module.device.api.dto.DeviceSelectReqDTO;
import cn.boheng.frame.module.device.api.dto.DeviceSummaryDTO;
import cn.boheng.frame.module.device.api.dto.DeviceParamSetDTO;
import cn.boheng.frame.module.device.dal.dataobject.action.DeviceActionDO;
import cn.boheng.frame.module.device.dal.dataobject.device.DeviceInfoDO;
import cn.boheng.frame.module.device.dal.dataobject.paramset.DeviceParamSetDO;
import cn.boheng.frame.module.device.dal.mysql.action.DeviceActionMapper;
import cn.boheng.frame.module.device.dal.mysql.device.DeviceInfoMapper;
import cn.boheng.frame.module.device.dal.mysql.paramset.DeviceParamSetMapper;
import cn.hutool.core.util.StrUtil;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static cn.boheng.frame.module.device.enums.DeviceEnums.DeviceStatusEnum;

/**
 * 设备域对外 API 实现
 *
 * 实现契约层 {@link DeviceApi}，供其它模块（调度域等）跨模块调用。
 *
 * @author yinan
 */
@Service
@Validated
public class DeviceApiImpl implements DeviceApi {
    /**
     * 设备台账表
     */

    @Resource
    private DeviceInfoMapper deviceInfoMapper;

    /**
     * 设备动作表。发布流程时用来确认动作仍启用
     */
    @Resource
    private DeviceActionMapper deviceActionMapper;

    /**
     * 参数集表。为流程等外部调用方筛选可执行的默认入参
     */
    @Resource
    private DeviceParamSetMapper deviceParamSetMapper;
    /**
     * 按设备类型和在线状态筛选设备；占用情况由资源域判断
     */

    @Override
    public List<DeviceSummaryDTO> selectDevices(DeviceSelectReqDTO reqVO) {
        List<DeviceInfoDO> devices = deviceInfoMapper.selectListByTypeCode(reqVO.getDeviceTypeCode());

        // 能力过滤：动作挂在设备类型上，同类型设备能力完全一致，查一次就够。
        // 语义是「全部具备」——调用方要 READ_PLATE + OPEN_DOOR，两个都得有；
        // 缺任一动作就把整个类型排掉，不必再逐台判断。
        Set<String> requiredActions = reqVO.getActionCodes() == null ? Set.of()
                : reqVO.getActionCodes().stream()
                        .filter(StrUtil::isNotBlank)
                        .map(String::trim)
                        .collect(Collectors.toSet());
        if (!requiredActions.isEmpty()
                && !enabledActionCodes(reqVO.getDeviceTypeCode()).containsAll(requiredActions)) {
            return List.of();
        }

        List<DeviceSummaryDTO> result = new ArrayList<>();
        for (DeviceInfoDO device : devices) {
            // 在线过滤
            if (Boolean.TRUE.equals(reqVO.getRequireOnline())
                    && !DeviceStatusEnum.ONLINE.getStatus().equals(device.getStatus())) {
                continue;
            }
            DeviceSummaryDTO summary = new DeviceSummaryDTO();
            summary.setId(device.getId());
            summary.setDeviceCode(device.getDeviceCode());
            summary.setDeviceName(device.getDeviceName());
            summary.setDeviceTypeCode(device.getDeviceTypeCode());
            summary.setStatus(device.getStatus());
            result.add(summary);
        }
        // 截取数量上限（默认 1）
        int limit = reqVO.getLimit() == null ? 1 : reqVO.getLimit();
        return result.size() > limit ? result.subList(0, limit) : result;
    }

    /**
     * 按编码取设备摘要。不存在时返回 null，不抛业务异常，交给调用方决定怎么提示。
     */
    @Override
    public DeviceSummaryDTO getDeviceByCode(String deviceCode) {
        if (StrUtil.isBlank(deviceCode)) {
            return null;
        }
        DeviceInfoDO device = deviceInfoMapper.selectByDeviceCode(deviceCode.trim());
        if (device == null) {
            return null;
        }
        DeviceSummaryDTO summary = toSummary(device);
        return summary;
    }

    /**
     * 类型下存在该动作，且状态为空或 0（启用）时返回 true。停用动作不能进已发布流程。
     */
    @Override
    public boolean hasEnabledAction(String deviceTypeCode, String actionCode) {
        if (StrUtil.hasBlank(deviceTypeCode, actionCode)) {
            return false;
        }
        DeviceActionDO action = deviceActionMapper.selectByTypeAndAction(deviceTypeCode.trim(), actionCode.trim());
        return action != null && (action.getStatus() == null || action.getStatus() == 0);
    }

    /**
     * 设备能力集：设备编码 -> 类型 -> 启用动作编码列表。任务队列按能力路由用。
     * 设备不存在、没有动作、或动作全停用时返回空列表，不抛业务异常。
     */
    @Override
    public List<String> listActionCodesByDevice(String deviceCode) {
        if (StrUtil.isBlank(deviceCode)) {
            return List.of();
        }
        DeviceInfoDO device = deviceInfoMapper.selectByDeviceCode(deviceCode.trim());
        if (device == null) {
            return List.of();
        }
        return List.copyOf(enabledActionCodes(device.getDeviceTypeCode()));
    }

    /**
     * 某设备类型当前启用的动作编码集合。
     *
     * <p>动作挂在类型上（{@code device_action.device_type_code}），所以同类型的所有设备
     * 能力完全一致——筛选设备和校验能力都走这里，不要按实例逐台查。</p>
     */
    private Set<String> enabledActionCodes(String deviceTypeCode) {
        if (StrUtil.isBlank(deviceTypeCode)) {
            return Set.of();
        }
        List<DeviceActionDO> actions = deviceActionMapper.selectListByTypeCode(deviceTypeCode.trim());
        if (actions == null || actions.isEmpty()) {
            return Set.of();
        }
        return actions.stream()
                .filter(action -> action.getStatus() == null || action.getStatus() == 0)
                .map(DeviceActionDO::getActionCode)
                .filter(StrUtil::isNotBlank)
                .collect(Collectors.toSet());
    }

    /**
     * 按目标设备和动作校验并返回参数集。流程运行期不能直接访问设备表，
     * 因此由设备域在这里统一保证参数集的启用、验证和归属约束。
     */
    @Override
    public DeviceParamSetDTO getUsableParamSet(Long paramSetId, String deviceCode, String actionCode) {
        if (paramSetId == null || StrUtil.hasBlank(deviceCode, actionCode)) {
            return null;
        }
        DeviceInfoDO device = deviceInfoMapper.selectByDeviceCode(deviceCode.trim());
        DeviceParamSetDO paramSet = deviceParamSetMapper.selectById(paramSetId);
        if (device == null || paramSet == null
                || !Boolean.TRUE.equals(paramSet.getValidated())
                || (paramSet.getStatus() != null && paramSet.getStatus() != 0)
                || !StrUtil.equals(device.getDeviceTypeCode(), paramSet.getDeviceTypeCode())
                || !StrUtil.equals(actionCode.trim(), paramSet.getActionCode())) {
            return null;
        }
        DeviceParamSetDTO result = new DeviceParamSetDTO();
        result.setId(paramSet.getId());
        result.setParamSetCode(paramSet.getParamSetCode());
        result.setParamSetName(paramSet.getParamSetName());
        result.setDeviceTypeCode(paramSet.getDeviceTypeCode());
        result.setActionCode(paramSet.getActionCode());
        result.setParamsJson(paramSet.getParamsJson());
        return result;
    }

    /**
     * 把台账行收成跨模块摘要，不带接入地址和登录信息。
     */
    private DeviceSummaryDTO toSummary(DeviceInfoDO device) {
        DeviceSummaryDTO summary = new DeviceSummaryDTO();
        summary.setId(device.getId());
        summary.setDeviceCode(device.getDeviceCode());
        summary.setDeviceName(device.getDeviceName());
        summary.setDeviceTypeCode(device.getDeviceTypeCode());
        summary.setStatus(device.getStatus());
        return summary;
    }

}
