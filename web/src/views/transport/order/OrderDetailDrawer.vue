<template>
  <el-drawer v-model="visible" title="运输单状态" size="480px">
    <el-descriptions v-if="order" :column="1" border>
      <el-descriptions-item label="运输单号">{{ order.orderNo }}</el-descriptions-item>
      <el-descriptions-item label="需求单号">{{ order.requestNo || '—' }}</el-descriptions-item>
      <el-descriptions-item label="路线">{{ order.routeName || order.routeCode || '—' }}</el-descriptions-item>
      <el-descriptions-item label="状态">
        <el-tag :type="statusType(order.status)">{{ statusLabel(order.status) }}</el-tag>
      </el-descriptions-item>
      <el-descriptions-item label="装载">{{ order.loadedItemCount || 0 }} / {{ order.targetItemCount || 0 }}</el-descriptions-item>
      <el-descriptions-item label="执行车辆">{{ order.primaryExecutorCode || '—' }}</el-descriptions-item>
      <el-descriptions-item label="物料">{{ order.materialInstanceId || '—' }}</el-descriptions-item>
      <el-descriptions-item label="起点槽位">{{ order.sourceSlotCode || '—' }}</el-descriptions-item>
      <el-descriptions-item label="目标槽位">{{ order.targetSlotCode || '—' }}</el-descriptions-item>
      <el-descriptions-item label="下发时间">{{ formatTime(order.dispatchAt) }}</el-descriptions-item>
      <el-descriptions-item label="开始时间">{{ formatTime(order.startAt) }}</el-descriptions-item>
      <el-descriptions-item label="完成时间">{{ formatTime(order.finishAt) }}</el-descriptions-item>
      <el-descriptions-item label="失败说明">{{ order.failureMessage || '—' }}</el-descriptions-item>
      <el-descriptions-item label="备注">{{ order.remark || '—' }}</el-descriptions-item>
    </el-descriptions>
    <el-table v-if="order?.items?.length" class="mt-16px" :data="order.items" size="small">
      <el-table-column label="明细" prop="itemNo" min-width="140" show-overflow-tooltip />
      <el-table-column label="车载位" width="90">
        <template #default="scope">
          {{ scope.row.robotPosCode ? `${scope.row.robotAreaCode || 'HC_1'}:${scope.row.robotPosCode}` : '—' }}
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="scope">{{ itemStatusLabel(scope.row.status) }}</template>
      </el-table-column>
      <el-table-column label="数量" prop="quantity" width="80" />
    </el-table>
  </el-drawer>
</template>

<script lang="ts" setup>
import { TransportOrderApi, TransportOrderVO } from '@/api/transport/order'
import { formatDate } from '@/utils/formatTime'
import { itemStatusLabel, statusLabel, statusType } from './status'

const visible = ref(false)
const order = ref<TransportOrderVO>()

const formatTime = (value?: string) => (value ? formatDate(value) : '—')

const open = async (id: number) => {
  visible.value = true
  order.value = await TransportOrderApi.getOrder(id)
}
defineExpose({ open })
</script>
