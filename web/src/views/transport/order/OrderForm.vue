<template>
  <Dialog v-model="dialogVisible" title="下运输单（支持多件自动拆趟）" width="760px">
    <el-alert
      class="mb-14px"
      type="info"
      :closable="false"
      title="填多件物料时，会按 min(路线单趟上限, AGV 可用车载库位数) 自动拆成多趟运输单，执行第 1 趟后自动接力跑完。"
    />
    <el-form ref="formRef" v-loading="formLoading" :model="formData" :rules="formRules" label-width="85px">
      <el-form-item label="路线" prop="routeCode">
        <el-select v-model="formData.routeCode" placeholder="选择已启用路线" class="!w-1/1" filterable>
          <el-option
            v-for="item in routes"
            :key="item.routeCode"
            :label="`${item.routeName}（${item.routeCode}，单趟上限 ${item.agvLoadCapacity}）`"
            :value="item.routeCode"
          />
        </el-select>
      </el-form-item>

      <el-form-item label="搬运明细" required>
        <div class="w-1/1">
          <el-table :data="formData.items" border size="small">
            <el-table-column label="#" type="index" width="42" align="center" />
            <el-table-column label="物料实例编码 / ID" min-width="190">
              <template #default="{ row }">
                <el-input v-model="row.materialCode" maxlength="128" placeholder="如 INST-046927-006" />
              </template>
            </el-table-column>
            <el-table-column label="起点槽位（可空）" min-width="145">
              <template #default="{ row }">
                <el-input v-model="row.sourceSlotCode" maxlength="128" placeholder="默认当前槽位" />
              </template>
            </el-table-column>
            <el-table-column label="目标槽位编码" min-width="145">
              <template #default="{ row }">
                <el-input v-model="row.targetSlotCode" maxlength="128" placeholder="如 HPLC_R1C1" />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="60" align="center">
              <template #default="{ $index }">
                <el-button link type="danger" :disabled="formData.items.length <= 1" @click="removeRow($index)">删</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-button class="mt-8px" size="small" plain type="primary" @click="addRow">
            <Icon icon="ep:plus" class="mr-4px" />添加一件物料
          </el-button>
        </div>
      </el-form-item>

      <el-form-item label="备注">
        <el-input v-model="formData.remark" type="textarea" :rows="2" maxlength="512" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :disabled="formLoading" @click="submitForm">确定</el-button>
    </template>
  </Dialog>
</template>

<script lang="ts" setup>
import { TransportOrderApi, TransportOrderBatchCreateVO } from '@/api/transport/order'
import { TransportRouteApi, TransportRouteVO } from '@/api/transport/route'

const emit = defineEmits(['success'])
const message = useMessage()
const dialogVisible = ref(false)
const formLoading = ref(false)
const formRef = ref()
const routes = ref<TransportRouteVO[]>([])
const formData = ref<TransportOrderBatchCreateVO>(emptyForm())
const formRules = {
  routeCode: [{ required: true, message: '请选择路线', trigger: 'change' }]
}

function emptyRow() {
  return { materialCode: '', sourceSlotCode: '', targetSlotCode: '', quantity: 1 }
}

function emptyForm(): TransportOrderBatchCreateVO {
  return { routeCode: '', items: [emptyRow()], remark: '' }
}

const addRow = () => formData.value.items.push(emptyRow())
const removeRow = (index: number) => formData.value.items.splice(index, 1)

const open = async () => {
  dialogVisible.value = true
  formData.value = emptyForm()
  routes.value = await TransportRouteApi.getSimpleList()
}
defineExpose({ open })

const submitForm = async () => {
  await formRef.value.validate()
  for (let i = 0; i < formData.value.items.length; i++) {
    const row = formData.value.items[i]
    if (!row.materialCode?.trim() || !row.targetSlotCode?.trim()) {
      message.warning(`第 ${i + 1} 行请填写物料实例与目标槽位`)
      return
    }
  }
  formLoading.value = true
  try {
    const res = await TransportOrderApi.createBatchOrders({
      routeCode: formData.value.routeCode,
      remark: formData.value.remark,
      items: formData.value.items.map((row) => ({
        materialCode: row.materialCode.trim(),
        sourceSlotCode: row.sourceSlotCode?.trim() || undefined,
        targetSlotCode: row.targetSlotCode.trim(),
        quantity: row.quantity || 1
      }))
    })
    if (res.totalTrips > 1) {
      message.success(`已按单趟 ${res.tripCapacity} 件拆成 ${res.totalTrips} 趟运输单（${res.requestNo}）`)
    } else {
      message.success('运输单已创建')
    }
    dialogVisible.value = false
    emit('success')
  } finally {
    formLoading.value = false
  }
}
</script>
