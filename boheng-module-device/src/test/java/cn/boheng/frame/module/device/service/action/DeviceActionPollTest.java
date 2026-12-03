package cn.boheng.frame.module.device.service.action;

import cn.boheng.frame.framework.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static cn.boheng.frame.module.device.enums.ErrorCodeConstants.DEVICE_ACTION_POLL_UNSUPPORTED;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 真机动作不能把未实现的轮询配成结果方式。
 */
class DeviceActionPollTest {

    @Test
    void pollIsRejected() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> DeviceActionServiceImpl.rejectUnimplementedPoll("POLL", "READ"));
        assertEquals(DEVICE_ACTION_POLL_UNSUPPORTED.getCode(), ex.getCode());
    }

    @Test
    void syncAndCallbackStayAllowed() {
        assertDoesNotThrow(() -> DeviceActionServiceImpl.rejectUnimplementedPoll("SYNC_RETURN", "READ"));
        assertDoesNotThrow(() -> DeviceActionServiceImpl.rejectUnimplementedPoll("CALLBACK", "READ"));
        assertDoesNotThrow(() -> DeviceActionServiceImpl.rejectUnimplementedPoll(null, "READ"));
    }
}
