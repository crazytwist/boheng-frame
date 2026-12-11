<template>
  <ContentWrap title="运输单">
    <el-form class="-mb-15px" :model="queryParams" :inline="true" label-width="80px">
      <el-form-item label="单号">
        <el-input v-model="queryParams.orderNo" placeholder="运输单号" clearable class="!w-200px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="路线">
        <el-input v-model="queryParams.routeCode" placeholder="路线编码" clearable class="!w-180px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="queryParams.status" placeholder="全部" clearable class="!w-160px">
          <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button @click="handleQuery"><Icon icon="ep:search" class="mr-5px" />搜索</el-button>
        <el-button @click="resetQuery"><Icon icon="ep:refresh" class="mr-5px" />重置</el-button>
        <el-button type="primary" plain @click="openCreate" v-hasPermi="['transport:order:create']">
          <Icon icon="ep:plus" class="mr-5px" />下运输单
        </el-button>
      </el-form-item>
    </el-form>
  </ContentWrap>

  <ContentWrap>
    <el-table v-loading="loading" :data="list">
      <el-table-column label="运输单号" prop="orderNo" min-width="175" show-overflow-tooltip />
      <el-table-column label="需求 / 趟次" min-width="165" show-overflow-tooltip>
        <template #default="scope">
          <span>{{ scope.row.requestNo || '—' }}</span>
          <el-tag v-if="(scope.row.totalTrips || 1) > 1" size="small" class="ml-6px">
            第 {{ scope.row.sequenceNo || 1 }}/{{ scope.row.totalTrips }} 趟
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="路线" min-width="150" show-overflow-tooltip>
        <template #default="scope">{{ scope.row.routeName || scope.row.routeCode || '—' }}</template>
      </el-table-column>
      <el-table-column label="执行车辆" prop="primaryExecutorCode" width="115" align="center">
        <template #default="scope">{{ scope.row.primaryExecutorCode || '—' }}</template>
      </el-table-column>
      <el-table-column label="状态" width="110" align="center">
        <template #default="scope">
          <el-tag :type="statusType(scope.row.status)">{{ statusLabel(scope.row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="物料" prop="materialInstanceId" min-width="160" show-overflow-tooltip />
      <el-table-column label="起点" prop="sourceSlotCode" min-width="120" show-overflow-tooltip />
      <el-table-column label="终点" prop="targetSlotCode" min-width="120" show-overflow-tooltip />
      <el-table-column label="装载" width="90" align="center">
        <template #default="scope">{{ scope.row.loadedItemCount || 0 }}/{{ scope.row.targetItemCount || 0 }}</template>
      </el-table-column>
      <el-table-column label="创建时间" prop="createTime" width="170" :formatter="dateFormatter" />
      <el-table-column label="操作" width="140" align="center" fixed="right">
        <template #default="scope">
          <el-button v-if="scope.row.status === 'CREATED'" link type="primary" @click="handleExecute(scope.row)">执行</el-button>
          <el-button v-hasPermi="['transport:order:query']" link type="primary" @click="openDetail(scope.row.id)">状态</el-button>
        </template>
      </el-table-column>
    </el-table>
    <Pagination :total="total" v-model:page="queryParams.pageNo" v-model:limit="queryParams.pageSize" @pagination="getList" />
  </ContentWrap>

  <OrderForm ref="formRef" @success="getList" />
  <OrderDetailDrawer ref="detailRef" />
</template>

<script lang="ts" setup>
import { dateFormatter } from '@/utils/formatTime'
import { TransportOrderApi, TransportOrderVO } from '@/api/transport/order'
import OrderForm from './OrderForm.vue'
import OrderDetailDrawer from './OrderDetailDrawer.vue'
import { statusLabel, statusType } from './status'

defineOptions({ name: 'TransportOrder' })

const statusOptions = [
  { label: '已创建', value: 'CREATED' },
  { label: '已下发', value: 'DISPATCHED' },
  { label: '执行中', value: 'EXECUTING' },
  { label: '部分完成', value: 'PARTIALLY_COMPLETED' },
  { label: '已完成', value: 'COMPLETED' },
  { label: '失败', value: 'FAILED' },
  { label: '已取消', value: 'CANCELLED' }
]

const message = useMessage()
const loading = ref(false)
const list = ref<TransportOrderVO[]>([])
const total = ref(0)
const queryParams = reactive({
  pageNo: 1,
  pageSize: 10,
  orderNo: undefined as string | undefined,
  routeCode: undefined as string | undefined,
  status: undefined as string | undefined
})
const formRef = ref()
const detailRef = ref()

const getList = async () => {
  loading.value = true
  try {
    const data = await TransportOrderApi.getOrderPage(queryParams)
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
  queryParams.orderNo = undefined
  queryParams.routeCode = undefined
  queryParams.status = undefined
  handleQuery()
}
const openCreate = () => formRef.value.open()
const openDetail = (id: number) => detailRef.value.open(id)
const handleExecute = async (row: TransportOrderVO) => {
  await message.confirm(`确认执行运输单 ${row.orderNo}？将下发给仿真车。`)
  await TransportOrderApi.executeOrder(row.id!)
  message.success('已下发，仿真车回调后状态会更新')
  await getList()
}

onMounted(() => getList())
</script>
