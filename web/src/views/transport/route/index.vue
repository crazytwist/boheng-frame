<template>
  <ContentWrap title="路线配置">
    <el-form class="-mb-15px" :model="queryParams" :inline="true" label-width="80px">
      <el-form-item label="编码">
        <el-input v-model="queryParams.routeCode" placeholder="路线编码" clearable class="!w-200px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="名称">
        <el-input v-model="queryParams.routeName" placeholder="路线名称" clearable class="!w-200px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="下发">
        <el-select v-model="queryParams.dispatchMode" placeholder="全部" clearable class="!w-180px">
          <el-option label="一次取放" value="COMPOSITE" />
          <el-option label="分步" value="STEP_BY_STEP" />
          <el-option label="车端程序" value="PRESET_FLOW" />
        </el-select>
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="queryParams.enabled" placeholder="全部" clearable class="!w-140px">
          <el-option label="启用" :value="1" />
          <el-option label="停用" :value="0" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button @click="handleQuery"><Icon icon="ep:search" class="mr-5px" />搜索</el-button>
        <el-button @click="resetQuery"><Icon icon="ep:refresh" class="mr-5px" />重置</el-button>
        <el-button type="primary" plain @click="openForm('create')" v-hasPermi="['transport:route:create']">
          <Icon icon="ep:plus" class="mr-5px" />新增
        </el-button>
      </el-form-item>
    </el-form>
  </ContentWrap>

  <ContentWrap>
    <el-table v-loading="loading" :data="list">
      <el-table-column label="路线编码" prop="routeCode" min-width="140" show-overflow-tooltip />
      <el-table-column label="路线名称" prop="routeName" min-width="160" show-overflow-tooltip />
      <el-table-column label="下发" width="120" align="center">
        <template #default="scope">{{ dispatchLabel(scope.row.dispatchMode) }}</template>
      </el-table-column>
      <el-table-column label="起点" min-width="140" show-overflow-tooltip>
        <template #default="scope">{{ placeText(scope.row.sourceZoneCode, scope.row.sourceStationCode) }}</template>
      </el-table-column>
      <el-table-column label="终点" min-width="140" show-overflow-tooltip>
        <template #default="scope">{{ placeText(scope.row.targetZoneCode, scope.row.targetStationCode) }}</template>
      </el-table-column>
      <el-table-column label="载荷" width="90" align="center">
        <template #default="scope">{{ scope.row.cargoKind === 'TUBE' ? '管件' : '整盘' }}</template>
      </el-table-column>
      <el-table-column label="启用" width="80" align="center">
        <template #default="scope">
          <el-tag :type="scope.row.enabled === 1 ? 'success' : 'info'">{{ scope.row.enabled === 1 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="140" align="center" fixed="right">
        <template #default="scope">
          <el-button v-hasPermi="['transport:route:update']" link type="primary" @click="openForm('update', scope.row.id)">编辑</el-button>
          <el-button v-hasPermi="['transport:route:delete']" link type="danger" @click="handleDelete(scope.row.id)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <Pagination :total="total" v-model:page="queryParams.pageNo" v-model:limit="queryParams.pageSize" @pagination="getList" />
  </ContentWrap>

  <RouteForm ref="formRef" @success="getList" />
</template>

<script lang="ts" setup>
import { TransportRouteApi, TransportRouteVO } from '@/api/transport/route'
import RouteForm from './RouteForm.vue'

defineOptions({ name: 'TransportRoute' })

const message = useMessage()
const loading = ref(false)
const list = ref<TransportRouteVO[]>([])
const total = ref(0)
const queryParams = reactive({
  pageNo: 1,
  pageSize: 10,
  routeCode: undefined as string | undefined,
  routeName: undefined as string | undefined,
  dispatchMode: undefined as string | undefined,
  enabled: undefined as number | undefined
})
const formRef = ref()

const dispatchLabel = (mode?: string) => {
  if (mode === 'COMPOSITE') return '一次取放'
  if (mode === 'PRESET_FLOW') return '车端程序'
  return '分步'
}
const placeText = (zone?: string, station?: string) => [zone, station].filter(Boolean).join(' / ') || '—'

const getList = async () => {
  loading.value = true
  try {
    const data = await TransportRouteApi.getRoutePage(queryParams)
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
  queryParams.routeCode = undefined
  queryParams.routeName = undefined
  queryParams.dispatchMode = undefined
  queryParams.enabled = undefined
  handleQuery()
}
const openForm = (type: 'create' | 'update', id?: number) => {
  formRef.value.open(type, id)
}
const handleDelete = async (id: number) => {
  await message.delConfirm()
  await TransportRouteApi.deleteRoute(id)
  message.success('已删除')
  await getList()
}

onMounted(() => getList())
</script>
