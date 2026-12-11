<template>
  <Dialog :title="dialogTitle" v-model="dialogVisible" width="640px">
    <el-form ref="formRef" :model="formData" :rules="formRules" label-width="115px" v-loading="formLoading">
      <el-row :gutter="16">
        <el-col :span="12">
          <el-form-item label="车辆编码" prop="vehicleCode">
            <el-input v-model="formData.vehicleCode" :disabled="formType === 'update'" placeholder="如 AGV-SIM-01" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="车辆名称" prop="vehicleName">
            <el-input v-model="formData.vehicleName" placeholder="如 1号复合机器人" />
          </el-form-item>
        </el-col>
      </el-row>

      <el-form-item label="车端接口地址" prop="endpointUrl">
        <el-input v-model="formData.endpointUrl" placeholder="http://127.0.0.1:48180/stub/1/device/AGV-SIM-01" />
      </el-form-item>

      <el-row :gutter="16">
        <el-col :span="12">
          <el-form-item label="车辆类型" prop="vehicleType">
            <el-select v-model="formData.vehicleType" class="!w-1/1">
              <el-option label="复合机器人" value="COMPOUND_AGV" />
              <el-option label="AMR" value="AMR" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="支持载荷" prop="supportedCargoKinds">
            <el-input v-model="formData.supportedCargoKinds" placeholder="PLATE,TUBE" />
          </el-form-item>
        </el-col>
      </el-row>

      <el-row :gutter="16">
        <el-col :span="8">
          <el-form-item label="最低派单电量" prop="minDispatchBatteryPct">
            <el-input-number v-model="formData.minDispatchBatteryPct" :min="0" :max="100" controls-position="right" class="!w-1/1" />
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="回充阈值(%)" prop="chargeTriggerBatteryPct">
            <el-input-number v-model="formData.chargeTriggerBatteryPct" :min="0" :max="100" controls-position="right" class="!w-1/1" />
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="心跳超时(秒)" prop="heartbeatTimeoutSec">
            <el-input-number v-model="formData.heartbeatTimeoutSec" :min="0" controls-position="right" class="!w-1/1" />
          </el-form-item>
        </el-col>
      </el-row>

      <el-form-item label="启用状态" prop="enabled">
        <el-radio-group v-model="formData.enabled">
          <el-radio :value="1">启用</el-radio>
          <el-radio :value="0">停用</el-radio>
        </el-radio-group>
      </el-form-item>

      <el-form-item label="备注" prop="remark">
        <el-input v-model="formData.remark" type="textarea" :rows="2" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="formLoading" @click="submitForm">确定</el-button>
    </template>
  </Dialog>
</template>

<script lang="ts" setup>
import { TransportVehicleApi, TransportVehicleVO } from '@/api/transport/vehicle'

const emit = defineEmits(['success'])
const message = useMessage()

const dialogVisible = ref(false)
const dialogTitle = ref('')
const formLoading = ref(false)
const formType = ref<'create' | 'update'>('create')
const formRef = ref()

const defaultForm = (): TransportVehicleVO => ({
  id: undefined,
  vehicleCode: '',
  vehicleName: '',
  vehicleType: 'COMPOUND_AGV',
  protocolType: 'STANDARD_AGV_V1',
  endpointUrl: '',
  supportedCargoKinds: 'PLATE,TUBE',
  minDispatchBatteryPct: 20,
  chargeTriggerBatteryPct: 15,
  heartbeatTimeoutSec: 15,
  enabled: 1,
  remark: ''
})

const formData = ref<TransportVehicleVO>(defaultForm())

const formRules = reactive({
  vehicleCode: [{ required: true, message: '车辆编码不能为空', trigger: 'blur' }],
  vehicleName: [{ required: true, message: '车辆名称不能为空', trigger: 'blur' }],
  endpointUrl: [{ required: true, message: '接口地址不能为空', trigger: 'blur' }]
})

const open = async (type: 'create' | 'update', id?: number | string) => {
  dialogVisible.value = true
  dialogTitle.value = type === 'create' ? '新增 AGV 车辆' : '编辑 AGV 车辆'
  formType.value = type
  formData.value = defaultForm()
  if (id) {
    formLoading.value = true
    try {
      formData.value = await TransportVehicleApi.getVehicle(id)
    } finally {
      formLoading.value = false
    }
  }
}

const submitForm = async () => {
  await formRef.value.validate()
  formLoading.value = true
  try {
    if (formType.value === 'create') {
      await TransportVehicleApi.createVehicle(formData.value)
      message.success('新增成功')
    } else {
      await TransportVehicleApi.updateVehicle(formData.value)
      message.success('修改成功')
    }
    dialogVisible.value = false
    emit('success')
  } finally {
    formLoading.value = false
  }
}

defineExpose({ open })
</script>
