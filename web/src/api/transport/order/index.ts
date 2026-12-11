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
  cargoKind?: string
  status?: string
}

export interface TransportOrderVO {
  id?: number
  orderNo?: string
  requestId?: number
  requestNo?: string
  routeCode?: string
  routeName?: string
  status?: string
  targetItemCount?: number
  loadedItemCount?: number
  plateType?: string
  primaryExecutorType?: string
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
  executeOrder: async (id: number) => {
    return await request.post({ url: '/transport/order/execute?id=' + id })
  }
}
