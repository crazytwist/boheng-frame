<template>
  <Dialog v-model="dialogVisible" title="下运输单" width="560px">
    <el-alert class="mb-16px" type="info" :closable="false" title="基础版只生成运输单并记为「已创建」，不会向车辆下发。" />
    <el-form ref="formRef" v-loading="formLoading" :model="formData" :rules="formRules" label-width="110px">
      <el-form-item label="路线" prop="routeCode">
        <el-select v-model="formData.routeCode" placeholder="选择已启用路线" class="!w-1/1" filterable>
          <el-option v-for="item in routes" :key="item.routeCode" :label="`${item.routeName}（${item.routeCode}）`" :value="item.routeCode" />
        </el-select>
      </el-form-item>
      <el-form-item label="物料实例" prop="materialCode">
        <el-input v-model="formData.materialCode" maxlength="128" placeholder="实例编码，如 RACK6-643549-001" />
      </el-form-item>
      <el-form-item label="起点槽位" prop="sourceSlotCode">
        <el-input v-model="formData.sourceSlotCode" maxlength="128" placeholder="可空，默认取物料当前槽位" />
      </el-form-item>
      <el-form-item label="目标槽位" prop="targetSlotCode">
        <el-input v-model="formData.targetSlotCode" maxlength="128" placeholder="槽位编码，如 HPLC_R1C1" />
      </el-form-item>
      <el-form-item label="数量">
        <el-input-number v-model="formData.quantity" :min="1" controls-position="right" class="!w-1/1" />
      </el-form-item>
      <el-form-item label="备注">
        <el-input v-model="formData.remark" type="textarea" maxlength="512" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :disabled="formLoading" @click="submitForm">确定</el-button>
    </template>
  </Dialog>
</template>

<script lang="ts" setup>
import { TransportOrderApi, TransportOrderCreateVO } from '@/api/transport/order'
import { TransportRouteApi, TransportRouteVO } from '@/api/transport/route'

const emit = defineEmits(['success'])
const message = useMessage()
const dialogVisible = ref(false)
const formLoading = ref(false)
const formRef = ref()
const routes = ref<TransportRouteVO[]>([])
const formData = ref<TransportOrderCreateVO>(emptyForm())
const formRules = {
  routeCode: [{ required: true, message: '请选择路线', trigger: 'change' }],
  materialCode: [{ required: true, message: '请填写物料实例编码', trigger: 'blur' }],
  targetSlotCode: [{ required: true, message: '请填写目标槽位编码', trigger: 'blur' }]
}

function emptyForm(): TransportOrderCreateVO {
  return { routeCode: '', materialCode: '', sourceSlotCode: '', targetSlotCode: '', quantity: 1 }
}

const open = async () => {
  dialogVisible.value = true
  formData.value = emptyForm()
  routes.value = await TransportRouteApi.getSimpleList()
}
defineExpose({ open })

const submitForm = async () => {
  await formRef.value.validate()
  formLoading.value = true
  try {
    await TransportOrderApi.createOrder({
      ...formData.value,
      materialCode: formData.value.materialCode.trim(),
      sourceSlotCode: formData.value.sourceSlotCode?.trim() || undefined,
      targetSlotCode: formData.value.targetSlotCode.trim()
    })
    message.success('运输单已创建')
    dialogVisible.value = false
    emit('success')
  } finally {
    formLoading.value = false
  }
}
</script>
