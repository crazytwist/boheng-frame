package cn.boheng.frame.module.device.api.dto;

/**
 * 设备回了一次，但还没到终态。
 *
 * <p>「回调不等于结果」：AGV 推任务过程中的若干站、色谱仪推采集进度、
 * 批量设备逐孔位推送——这些都发生过，但命令仍然是 WAITING。
 * 改造前设备域直接把它们丢进 {@code pendingReceipt}，回了 200 让设备别重发，
 * 库里一无所有，于是「一条命令回调 5 次」在流程侧只剩最后一次看得见。</p>
 *
 * <p>这个事件只传事实，不传结论：{@code terminal} 恒为 false，
 * 判定是否算完是流程域的事，设备域不替它决定。</p>
 *
 * @param commandId 命令编号
 * @param commandNo 对外命令号
 * @param body      回调原始报文，流程域用它派生幂等键（同一报文重发认成同一条事件）
 */
public record DeviceCommandProgressEvent(Long commandId, String commandNo, String body) {
}
