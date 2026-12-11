import request from '@/config/axios'

export interface TransportVehicleVO {
  id?: number | string
  vehicleCode: string
  vehicleName: string
  vehicleType?: string
  protocolType?: string
  endpointUrl: string
  supportedCargoKinds?: string
  minDispatchBatteryPct?: number
  chargeTriggerBatteryPct?: number
  heartbeatTimeoutSec?: number
  runState?: string
  batteryPct?: number
  currentStation?: string
  currentOrderId?: number | string
  lastHeartbeatAt?: string
  enabled?: number
  remark?: string
  createTime?: string
  totalSlotCount?: number
  freeSlotCount?: number
  occupiedSlotCount?: number
  sensorOccupiedCount?: number
  faultSlotCount?: number
}

export interface TransportVehicleSlotVO {
  id?: number | string
  vehicleId: number | string
  vehicleCode?: string
  areaCode: string
  posCode: string
  cargoKind?: string
  plateType?: string
  sortNo?: number
  allocStatus?: string
  sensorOccupied?: number
  occupiedOrderId?: number | string
  occupiedItemId?: number | string
  materialInstanceId?: number | string
  lastSyncAt?: string
  enabled?: number
  remark?: string
}

export const TransportVehicleApi = {
  getVehiclePage: async (params: any) => {
    return await request.get({ url: '/transport/vehicle/page', params })
  },
  getVehicle: async (id: number | string) => {
    return await request.get({ url: '/transport/vehicle/get?id=' + id })
  },
  createVehicle: async (data: TransportVehicleVO) => {
    return await request.post({ url: '/transport/vehicle/create', data })
  },
  updateVehicle: async (data: TransportVehicleVO) => {
    return await request.put({ url: '/transport/vehicle/update', data })
  },
  deleteVehicle: async (id: number | string) => {
    return await request.delete({ url: '/transport/vehicle/delete?id=' + id })
  },
  syncSnapshot: async (id: number | string) => {
    return await request.post({ url: '/transport/vehicle/sync?id=' + id })
  },
  getSlotList: async (vehicleId: number | string) => {
    return await request.get({ url: '/transport/vehicle/slot/list?vehicleId=' + vehicleId })
  },
  createSlot: async (data: TransportVehicleSlotVO) => {
    return await request.post({ url: '/transport/vehicle/slot/create', data })
  },
  updateSlot: async (data: TransportVehicleSlotVO) => {
    return await request.put({ url: '/transport/vehicle/slot/update', data })
  },
  deleteSlot: async (id: number | string) => {
    return await request.delete({ url: '/transport/vehicle/slot/delete?id=' + id })
  },
  resetSlot: async (id: number | string) => {
    return await request.post({ url: '/transport/vehicle/slot/reset?id=' + id })
  }
}
