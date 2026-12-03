import request from '@/config/axios'

// 槽位「适用物料」单条（存库为 JSON 数组字符串）
export interface SlotSuitableMaterial {
  kind: 'CONTENT' | 'CONTAINER'
  materialId: number
  materialCode: string
  materialName: string
}

// WMS 槽位 VO
export interface SlotVO {
  id?: number
  slotCode?: string
  zoneCode?: string
  slotType?: string
  status?: number
  slotStatus?: string
  capacity?: number
  uniqueBatch?: boolean
  extData?: string
  /** 适用物料（JSON 数组字符串，可绑定试剂/容器） */
  suitableMaterials?: string
  /** 专属实例编号（原取原放）。非空时只允许该实例占用本槽位 */
  dedicatedInstanceId?: number
  /** 专属实例编码（冗余，实例删除后仍可追溯） */
  dedicatedInstanceCode?: string
  deviceCode?: string
  devicePositionNo?: string
  occupiedQty?: number
  occupiedTime?: Date
  version?: number
  description?: string
  createTime?: Date
}

// WMS 槽位 API
export const SlotApi = {
  // 查询槽位分页
  getSlotPage: async (params: any) => {
    return await request.get({ url: '/wms/slot/page', params })
  },

  // 查询槽位列表（按区域过滤，用于槽位网格）
  getSlotList: async (params?: any) => {
    return await request.get({ url: '/wms/slot/list', params })
  },

  // 查询槽位详情
  getSlot: async (id: number) => {
    return await request.get({ url: '/wms/slot/get?id=' + id })
  },

  // 新增槽位
  createSlot: async (data: SlotVO) => {
    return await request.post({ url: '/wms/slot/create', data })
  },

  // 修改槽位
  updateSlot: async (data: SlotVO) => {
    return await request.put({ url: '/wms/slot/update', data })
  },

  // 删除槽位
  deleteSlot: async (id: number) => {
    return await request.delete({ url: '/wms/slot/delete?id=' + id })
  },

  // 按区域布局批量生成槽位
  generateByZone: async (zoneCode: string) => {
    return await request.post({ url: '/wms/slot/generate-by-zone', params: { zoneCode } })
  },

  // 更新槽位适用物料（可绑定试剂/容器，支持批量）
  updateSuitableMaterials: async (data: { ids: number[]; suitableMaterials?: string }) => {
    return await request.put({ url: '/wms/slot/update-suitable-materials', data })
  },

  // 绑定/解绑槽位专属实例（原取原放；instanceId 传空表示解绑）
  updateDedicatedInstance: async (data: { id: number; instanceId?: number }) => {
    return await request.put({ url: '/wms/slot/update-dedicated-instance', data })
  }
}
