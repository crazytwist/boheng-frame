import request from '@/config/axios'

export interface TransportRouteVO {
  id?: number
  routeCode: string
  routeName: string
  routeType: string
  sourceType: string
  sourceZoneCode?: string
  sourceStationCode?: string
  targetType: string
  targetZoneCode?: string
  targetStationCode?: string
  dispatchMode: string
  presetFlowKey?: string
  cargoKind: string
  plateType?: string
  agvLoadCapacity: number
  doorRequired?: boolean
  priority?: number
  enabled: number
  remark?: string
  createTime?: string
}

export const TransportRouteApi = {
  getRoutePage: async (params: any) => {
    return await request.get({ url: '/transport/route/page', params })
  },
  getRoute: async (id: number) => {
    return await request.get({ url: '/transport/route/get?id=' + id })
  },
  getSimpleList: async () => {
    return await request.get({ url: '/transport/route/simple-list' })
  },
  createRoute: async (data: TransportRouteVO) => {
    return await request.post({ url: '/transport/route/create', data })
  },
  updateRoute: async (data: TransportRouteVO) => {
    return await request.put({ url: '/transport/route/update', data })
  },
  deleteRoute: async (id: number) => {
    return await request.delete({ url: '/transport/route/delete?id=' + id })
  }
}
