package cn.boheng.frame.module.device.service.action;

import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.framework.common.util.object.BeanUtils;
import cn.boheng.frame.module.device.controller.admin.action.vo.DeviceActionPageReqVO;
import cn.boheng.frame.module.device.controller.admin.action.vo.DeviceActionSaveReqVO;
import cn.boheng.frame.module.device.dal.dataobject.action.DeviceActionDO;
import cn.boheng.frame.module.device.dal.mysql.action.DeviceActionMapper;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.google.common.annotations.VisibleForTesting;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import jakarta.annotation.Resource;
import java.util.List;

import static cn.boheng.frame.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.boheng.frame.module.device.enums.DeviceEnums.ResultModeEnum;
import static cn.boheng.frame.module.device.enums.ErrorCodeConstants.*;

/**
 * 设备动作定义 Service 实现类
 *
 * @author yinan
 */
@Service
@Validated
public class DeviceActionServiceImpl implements DeviceActionService {
    /**
     * 设备动作表
     */

    @Resource
    private DeviceActionMapper deviceActionMapper;
    /**
     * 设备动作输入契约解析器
     */
    @Resource
    private DeviceParamResolver deviceParamResolver;
    /**
     * 报文映射与输入契约的一致性校验
     */
    @Resource
    private DeviceTemplateChecker deviceTemplateChecker;
    /**
     * 创建设备动作
     */

    @Override
    public Long createAction(DeviceActionSaveReqVO createReqVO) {
        // 校验「类型 + 动作」唯一性
        validateActionUnique(createReqVO.getId(), createReqVO.getDeviceTypeCode(), createReqVO.getActionCode());
        deviceParamResolver.validateSchema(createReqVO.getParamSchema());
        deviceTemplateChecker.check(createReqVO.getParamSchema(), createReqVO.getRequestTemplate());
        normalizeRequest(createReqVO);

        // 插入
        DeviceActionDO action = BeanUtils.toBean(createReqVO, DeviceActionDO.class);
        deviceActionMapper.insert(action);
        return action.getId();
    }
    /**
     * 更新设备动作
     */

    @Override
    public void updateAction(DeviceActionSaveReqVO updateReqVO) {
        // 校验存在
        validateActionExists(updateReqVO.getId());
        // 校验「类型 + 动作」唯一性
        validateActionUnique(updateReqVO.getId(), updateReqVO.getDeviceTypeCode(), updateReqVO.getActionCode());
        deviceParamResolver.validateSchema(updateReqVO.getParamSchema());
        deviceTemplateChecker.check(updateReqVO.getParamSchema(), updateReqVO.getRequestTemplate());
        normalizeRequest(updateReqVO);

        // 更新
        DeviceActionDO updateObj = BeanUtils.toBean(updateReqVO, DeviceActionDO.class);
        deviceActionMapper.updateById(updateObj);
    }
    /**
     * 删除设备动作
     */

    @Override
    public void deleteAction(Long id) {
        validateActionExists(id);
        deviceActionMapper.deleteById(id);
    }
    /**
     * 批量删除设备动作
     */

    @Override
    public void deleteActionList(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            return;
        }
        deviceActionMapper.deleteBatch(DeviceActionDO::getId, ids);
    }
    /**
     * 获得设备动作
     */

    @Override
    public DeviceActionDO getAction(Long id) {
        return deviceActionMapper.selectById(id);
    }
    /**
     * 获得设备动作分页
     */

    @Override
    public PageResult<DeviceActionDO> getActionPage(DeviceActionPageReqVO pageReqVO) {
        return deviceActionMapper.selectPage(pageReqVO);
    }
    /**
     * 获得设备动作列表，可按设备类型过滤
     */

    @Override
    public List<DeviceActionDO> getActionList(String deviceTypeCode) {
        if (StrUtil.isBlank(deviceTypeCode)) {
            return deviceActionMapper.selectList();
        }
        return deviceActionMapper.selectListByTypeCode(deviceTypeCode);
    }
    /**
     * 校验动作存在
     */

    @VisibleForTesting
    DeviceActionDO validateActionExists(Long id) {
        DeviceActionDO action = deviceActionMapper.selectById(id);
        if (action == null) {
            throw exception(DEVICE_ACTION_NOT_EXISTS);
        }
        return action;
    }
    /**
     * 校验同一设备类型下动作编码不重复
     */

    @VisibleForTesting
    void validateActionUnique(Long id, String deviceTypeCode, String actionCode) {
        if (StrUtil.hasBlank(deviceTypeCode, actionCode)) {
            return;
        }
        DeviceActionDO action = deviceActionMapper.selectByTypeAndAction(deviceTypeCode, actionCode);
        if (action == null) {
            return;
        }
        if (id == null || !action.getId().equals(id)) {
            throw exception(DEVICE_ACTION_CODE_DUPLICATE, deviceTypeCode, actionCode);
        }
    }

    /**
     * 路径是相对地址。补上前导斜杠，避免和台账上的 base URL 拼成缺分隔符的地址。
     */
    private void normalizeRequest(DeviceActionSaveReqVO reqVO) {
        if (StrUtil.isBlank(reqVO.getHttpMethod())) {
            reqVO.setHttpMethod(null);
        } else {
            reqVO.setHttpMethod(reqVO.getHttpMethod().trim().toUpperCase());
        }
        if (StrUtil.isBlank(reqVO.getBodyFormat())) {
            reqVO.setBodyFormat("JSON");
        } else {
            reqVO.setBodyFormat(reqVO.getBodyFormat().trim().toUpperCase());
        }
        reqVO.setCodecCode(StrUtil.trimToNull(reqVO.getCodecCode()));
        reqVO.setResultMode(StrUtil.blankToDefault(reqVO.getResultMode(), ResultModeEnum.SYNC_RETURN.getMode()));
        rejectUnimplementedPoll(reqVO.getResultMode(), reqVO.getActionCode());
        if (StrUtil.isBlank(reqVO.getRequestPath())) {
            reqVO.setRequestPath(null);
            return;
        }
        String path = reqVO.getRequestPath().trim();
        if (!path.startsWith("/")) {
            path = "/" + path;
        }
        reqVO.setRequestPath(path);
    }

    /**
     * 真机轮询还没实现。保存和真实下发都拒绝 POLL，避免把「已受理」当成「已完成」。
     * 仿真设备的轮询走仿真配置，不经过动作上的这个结果方式。
     *
     * @param resultMode 动作结果方式
     * @param actionCode 动作编码，写进错误提示
     */
    public static void rejectUnimplementedPoll(String resultMode, String actionCode) {
        if (ResultModeEnum.POLL.getMode().equals(resultMode)) {
            throw exception(DEVICE_ACTION_POLL_UNSUPPORTED, StrUtil.blankToDefault(actionCode, "未命名"));
        }
    }

}
