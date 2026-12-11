package cn.boheng.frame.module.transport.api.enums;

/**
 * 运输载荷大类（决定抓取与放料动作参数模型）。
 */
public enum TransportCargoKind {
    /** 整盘 / 托板。 */
    PLATE,
    /** 管件（支持起始孔位与批量数量）。 */
    TUBE
}
