package cn.boheng.frame.module.transport.service;

import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderBatchCreateReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderBatchCreateRespVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderCreateReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderPageReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportOrderRespVO;

/** 运输单查询与手工下单。 */
public interface TransportOrderAdminService {

    /** 创建需求、运输单和一条明细，状态停在已创建。 */
    Long createOrder(TransportOrderCreateReqVO reqVO);

    /** 批量创建运输单：1 张总需求按 min(路线单趟上限, 车辆车载库位数) 自动拆成多趟运输单。 */
    TransportOrderBatchCreateRespVO createBatchOrders(TransportOrderBatchCreateReqVO reqVO);

    /** 分页查询运输单。 */
    PageResult<TransportOrderRespVO> getOrderPage(TransportOrderPageReqVO reqVO);

    /** 查询运输单及明细。 */
    TransportOrderRespVO getOrder(Long id);
}
