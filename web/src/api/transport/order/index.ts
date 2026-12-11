import request from '@/config/axios'

export interface TransportOrderItemVO {
  id?: number
  itemNo?: string
  materialInstanceId?: number
  quantity?: number
  sourceSlotId?: number
  sourceSlotCode?: string
  targetSlotId?: number
  targetSlotCode?: string
  robotAreaCode?: string
  robotPosCode?: string
  cargoKind?: string
  status?: string
}

export interface TransportOrderVO {
  id?: number
  orderNo?: string
  requestId?: number
  requestNo?: string
  sequenceNo?: number
  totalTrips?: number
  routeCode?: string
  routeName?: string
  status?: string
  targetItemCount?: number
  loadedItemCount?: number
  plateType?: string
  primaryExecutorType?: string
  primaryExecutorCode?: string
  failureCode?: string
  failureMessage?: string
  dispatchAt?: string
  startAt?: string
  finishAt?: string
  createTime?: string
  remark?: string
  materialInstanceId?: number
  sourceSlotCode?: string
  targetSlotCode?: string
  items?: TransportOrderItemVO[]
}

export interface TransportOrderCreateVO {
  routeCode: string
  materialCode: string
  sourceSlotCode?: string
  targetSlotCode: string
  quantity?: number
  remark?: string
}

export interface TransportOrderBatchItemVO {
  materialCode: string
  sourceSlotCode?: string
  targetSlotCode: string
  quantity?: number
}

export interface TransportOrderBatchCreateVO {
  routeCode: string
  items: TransportOrderBatchItemVO[]
  remark?: string
}

export interface TransportOrderBatchCreateRespVO {
  requestId: number
  requestNo: string
  tripCapacity: number
  totalTrips: number
  orderIds: number[]
  orderNos: string[]
}

export const TransportOrderApi = {
  getOrderPage: async (params: any) => {
    return await request.get({ url: '/transport/order/page', params })
  },
  getOrder: async (id: number) => {
    return await request.get({ url: '/transport/order/get?id=' + id })
  },
  createOrder: async (data: TransportOrderCreateVO) => {
    return await request.post({ url: '/transport/order/create', data })
  },
  createBatchOrders: async (data: TransportOrderBatchCreateVO): Promise<TransportOrderBatchCreateRespVO> => {
    return await request.post({ url: '/transport/order/create-batch', data })
  },
  executeOrder: async (id: number) => {
    return await request.post({ url: '/transport/order/execute?id=' + id })
  }
}
