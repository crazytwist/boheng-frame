package cn.boheng.frame.module.device.api;

import cn.boheng.frame.module.device.api.dto.DeviceSelectReqDTO;
import cn.boheng.frame.module.device.api.dto.DeviceSummaryDTO;
import cn.boheng.frame.module.device.dal.dataobject.action.DeviceActionDO;
import cn.boheng.frame.module.device.dal.dataobject.device.DeviceInfoDO;
import cn.boheng.frame.module.device.dal.mysql.action.DeviceActionMapper;
import cn.boheng.frame.module.device.dal.mysql.device.DeviceInfoMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 设备选择契约的能力过滤。
 *
 * <p>此前 {@code DeviceSelectReqDTO.actionCodes} 声明了却没人实现，调用方按语义传参会拿到
 * 不具备该能力的设备，直到下发才失败。本用例锁定「全部具备」语义，并确认停用动作不算数。</p>
 */
class DeviceApiImplSelectTest {

    private static final String TYPE = "PLATE_READER";

    private DeviceApiImpl deviceApi;

    @BeforeEach
    void setUp() {
        DeviceInfoMapper infoMapper = fake(DeviceInfoMapper.class, Map.of(
                "selectListByTypeCode", List.of(
                        device(1L, "READER_01"),
                        device(2L, "READER_02"))));
        // READ_PLATE 启用；OPEN_DOOR 已停用（status=1）——停用动作不能算作能力
        DeviceActionMapper actionMapper = fake(DeviceActionMapper.class, Map.of(
                "selectListByTypeCode", List.of(
                        action("READ_PLATE", 0),
                        action("OPEN_DOOR", 1))));

        deviceApi = new DeviceApiImpl();
        ReflectionTestUtils.setField(deviceApi, "deviceInfoMapper", infoMapper);
        ReflectionTestUtils.setField(deviceApi, "deviceActionMapper", actionMapper);
    }

    @Test
    void select_by_enabled_action_returns_all_devices_of_type() {
        List<DeviceSummaryDTO> result = deviceApi.selectDevices(reqOf(List.of("READ_PLATE"), 10));
        assertEquals(2, result.size());
    }

    @Test
    void select_excludes_type_when_required_action_is_disabled() {
        // OPEN_DOOR 存在但已停用，不应算作可用能力
        List<DeviceSummaryDTO> result = deviceApi.selectDevices(reqOf(List.of("OPEN_DOOR"), 10));
        assertEquals(0, result.size());
    }

    @Test
    void select_excludes_type_when_any_required_action_missing() {
        // 「全部具备」语义：READ_PLATE 有、CLOSE_DOOR 没有 → 整类排除
        List<DeviceSummaryDTO> result = deviceApi.selectDevices(reqOf(List.of("READ_PLATE", "CLOSE_DOOR"), 10));
        assertEquals(0, result.size());
    }

    @Test
    void select_without_action_codes_keeps_previous_behaviour() {
        List<DeviceSummaryDTO> result = deviceApi.selectDevices(reqOf(null, 10));
        assertEquals(2, result.size());
    }

    @Test
    void select_respects_limit() {
        List<DeviceSummaryDTO> result = deviceApi.selectDevices(reqOf(null, 1));
        assertEquals(1, result.size());
    }

    private static DeviceSelectReqDTO reqOf(List<String> actionCodes, int limit) {
        DeviceSelectReqDTO req = new DeviceSelectReqDTO();
        req.setDeviceTypeCode(TYPE);
        req.setActionCodes(actionCodes);
        req.setLimit(limit);
        return req;
    }

    private static DeviceInfoDO device(Long id, String code) {
        return DeviceInfoDO.builder()
                .id(id)
                .deviceCode(code)
                .deviceName(code)
                .deviceTypeCode(TYPE)
                .status("ONLINE")
                .build();
    }

    private static DeviceActionDO action(String actionCode, Integer status) {
        return DeviceActionDO.builder()
                .deviceTypeCode(TYPE)
                .actionCode(actionCode)
                .status(status)
                .build();
    }

    /**
     * 只实现用到的方法，其余按返回类型给安全默认值。
     */
    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type, Map<String, Object> answers) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (answers.containsKey(method.getName())) {
                return answers.get(method.getName());
            }
            Class<?> rt = method.getReturnType();
            if (rt == boolean.class) {
                return false;
            }
            if (rt == int.class) {
                return 0;
            }
            if (rt == long.class) {
                return 0L;
            }
            return null;
        });
    }

}
