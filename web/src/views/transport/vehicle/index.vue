<template>
  <ContentWrap title="AGV 运载车辆">
    <el-form class="-mb-15px" :model="queryParams" :inline="true" label-width="80px">
      <el-form-item label="编码">
        <el-input v-model="queryParams.vehicleCode" placeholder="车辆编码" clearable class="!w-180px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="名称">
        <el-input v-model="queryParams.vehicleName" placeholder="车辆名称" clearable class="!w-180px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="运行状态">
        <el-select v-model="queryParams.runState" placeholder="全部" clearable class="!w-140px">
          <el-option label="空闲" value="IDLE" />
          <el-option label="执行中" value="RUNNING" />
          <el-option label="充电中" value="CHARGING" />
          <el-option label="故障" value="ERROR" />
          <el-option label="离线" value="OFFLINE" />
        </el-select>
      </el-form-item>
      <el-form-item label="启用">
        <el-select v-model="queryParams.enabled" placeholder="全部" clearable class="!w-120px">
          <el-option label="启用" :value="1" />
          <el-option label="停用" :value="0" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button @click="handleQuery"><Icon icon="ep:search" class="mr-5px" />搜索</el-button>
        <el-button @click="resetQuery"><Icon icon="ep:refresh" class="mr-5px" />重置</el-button>
        <el-button type="primary" plain @click="openForm('create')" v-hasPermi="['transport:vehicle:create']">
          <Icon icon="ep:plus" class="mr-5px" />新增车辆
        </el-button>
      </el-form-item>
    </el-form>
  </ContentWrap>

  <ContentWrap>
    <el-table v-loading="loading" :data="list">
      <el-table-column label="车辆编码" prop="vehicleCode" min-width="130" show-overflow-tooltip />
      <el-table-column label="车辆名称" prop="vehicleName" min-width="150" show-overflow-tooltip />
      <el-table-column label="状态" width="95" align="center">
        <template #default="scope">
          <el-tag :type="stateMeta(scope.row.runState).type">{{ stateMeta(scope.row.runState).label }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="电量" width="140" align="center">
        <template #default="scope">
          <el-progress
            :percentage="scope.row.batteryPct ?? 0"
            :status="batteryStatus(scope.row.batteryPct, scope.row.minDispatchBatteryPct)"
            :stroke-width="14"
            text-inside
          />
        </template>
      </el-table-column>
      <el-table-column label="当前位置" prop="currentStation" width="110" align="center">
        <template #default="scope">{{ scope.row.currentStation || '-' }}</template>
      </el-table-column>
      <el-table-column label="车载库位（空闲/总数）" width="175" align="center">
        <template #default="scope">
          <span>{{ scope.row.freeSlotCount ?? 0 }} / {{ scope.row.totalSlotCount ?? 0 }}</span>
          <el-tag v-if="(scope.row.faultSlotCount ?? 0) > 0" type="danger" size="small" class="ml-6px">
            异常 {{ scope.row.faultSlotCount }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="接口地址" prop="endpointUrl" min-width="200" show-overflow-tooltip />
      <el-table-column label="最近心跳" prop="lastHeartbeatAt" width="165" align="center">
        <template #default="scope">{{ scope.row.lastHeartbeatAt || '-' }}</template>
      </el-table-column>
      <el-table-column label="启用" width="75" align="center">
        <template #default="scope">
          <el-tag :type="scope.row.enabled === 1 ? 'success' : 'info'">{{ scope.row.enabled === 1 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="230" align="center" fixed="right">
        <template #default="scope">
          <el-button link type="primary" @click="openSlots(scope.row)">库位</el-button>
          <el-button v-hasPermi="['transport:vehicle:update']" link type="success" @click="handleSync(scope.row)">同步</el-button>
          <el-button v-hasPermi="['transport:vehicle:update']" link type="primary" @click="openForm('update', scope.row.id)">编辑</el-button>
          <el-button v-hasPermi="['transport:vehicle:delete']" link type="danger" @click="handleDelete(scope.row.id)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <Pagination :total="total" v-model:page="queryParams.pageNo" v-model:limit="queryParams.pageSize" @pagination="getList" />
  </ContentWrap>

  <VehicleForm ref="formRef" @success="getList" />
  <VehicleSlotDrawer ref="slotDrawerRef" @change="getList" />
</template>

<script lang="ts" setup>
import { TransportVehicleApi, TransportVehicleVO } from '@/api/transport/vehicle'
import VehicleForm from './VehicleForm.vue'
import VehicleSlotDrawer from './VehicleSlotDrawer.vue'

defineOptions({ name: 'TransportVehicle' })

const message = useMessage()
const loading = ref(false)
const list = ref<TransportVehicleVO[]>([])
const total = ref(0)
const queryParams = reactive({
  pageNo: 1,
  pageSize: 10,
  vehicleCode: undefined as string | undefined,
  vehicleName: undefined as string | undefined,
  runState: undefined as string | undefined,
  enabled: undefined as number | undefined
})

const formRef = ref()
const slotDrawerRef = ref()

const stateMap: Record<string, { label: string; type: 'success' | 'warning' | 'danger' | 'info' | 'primary' }> = {
  IDLE: { label: '空闲', type: 'success' },
  RUNNING: { label: '执行中', type: 'primary' },
  CHARGING: { label: '充电中', type: 'warning' },
  ERROR: { label: '故障', type: 'danger' },
  OFFLINE: { label: '离线', type: 'info' }
}

const stateMeta = (state?: string) => stateMap[state || ''] || { label: state || '-', type: 'info' as const }

const batteryStatus = (pct?: number, min?: number) => {
  const value = pct ?? 0
  const threshold = min ?? 20
  if (value < threshold) return 'exception'
  if (value < threshold + 15) return 'warning'
  return 'success'
}

const getList = async () => {
  loading.value = true
  try {
    const data = await TransportVehicleApi.getVehiclePage(queryParams)
    list.value = data.list
    total.value = data.total
  } finally {
    loading.value = false
  }
}

const handleQuery = () => {
  queryParams.pageNo = 1
  getList()
}

const resetQuery = () => {
  queryParams.vehicleCode = undefined
  queryParams.vehicleName = undefined
  queryParams.runState = undefined
  queryParams.enabled = undefined
  handleQuery()
}

const openForm = (type: 'create' | 'update', id?: number | string) => {
  formRef.value.open(type, id)
}

const openSlots = (row: TransportVehicleVO) => {
  slotDrawerRef.value.open(row)
}

const handleSync = async (row: TransportVehicleVO) => {
  await TransportVehicleApi.syncSnapshot(row.id!)
  message.success(`已同步 ${row.vehicleCode} 状态与车载库位`)
  await getList()
}

const handleDelete = async (id: number | string) => {
  await message.delConfirm()
  await TransportVehicleApi.deleteVehicle(id)
  message.success('删除成功')
  await getList()
}

onMounted(getList)
</script>
