package cn.boheng.frame.module.flow.engine.signal;

import cn.boheng.frame.module.device.api.dto.DeviceCommandCompletedEvent;
import cn.boheng.frame.module.device.api.dto.DeviceCommandProgressEvent;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 把设备域的两次广播接进流程：
 * <ul>
 *   <li>{@link DeviceCommandCompletedEvent} → 命令到终态，落事件并判完成</li>
 *   <li>{@link DeviceCommandProgressEvent} → 只到中途，落一条非终态事件，不结算</li>
 * </ul>
 */
@Component
public class DeviceCommandCompletionListener {

    private static final Logger log = LoggerFactory.getLogger(DeviceCommandCompletionListener.class);

    @Resource
    private FlowSignalDispatcher signalDispatcher;

    /** 接收设备域统一完成事件，驱动等待中的流程节点立即结算。 */
    @EventListener
    public void onCompleted(DeviceCommandCompletedEvent event) {
        signalDispatcher.deviceCommandSignal(event.commandId());
    }

    /**
     * 接收设备的非终态回调。
     *
     * <p>只落事件、不结算：这一条不是结论，不能拿来放行节点。
     * 它存在的意义是让「收到 3 条、还差 2 条」在库里看得见。</p>
     *
     * <p>异常一律吞掉：这个监听器跑在设备回调的应答线程里，
     * 抛出去会把 200 变成 500，设备就会认为没收到而无限重发。</p>
     */
    @EventListener
    public void onProgress(DeviceCommandProgressEvent event) {
        try {
            signalDispatcher.deviceCommandProgress(event.commandId(), event.body());
        } catch (RuntimeException ex) {
            log.warn("[flow][event] 设备进度回调落库失败，不影响本次回调应答: commandId={} err={}",
                    event.commandId(), ex.getMessage());
        }
    }
}
