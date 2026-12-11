<template>
  <Dialog v-model="dialogVisible" :title="dialogTitle" width="760px">
    <el-form ref="formRef" v-loading="formLoading" :model="formData" :rules="formRules" label-width="110px">
      <el-row :gutter="16">
        <el-col :span="12">
          <el-form-item label="路线编码" prop="routeCode">
            <el-input v-model="formData.routeCode" maxlength="64" placeholder="如 RACK_A_TO_B" :disabled="formType === 'update'" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="路线名称" prop="routeName">
            <el-input v-model="formData.routeName" maxlength="128" placeholder="如 料架 A 到料架 B" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="执行载体" prop="routeType">
            <el-select v-model="formData.routeType" class="!w-1/1">
              <el-option label="复合机器人 / AGV" value="AGV" />
              <el-option label="传送带" value="CONVEYOR" />
              <el-option label="机械臂" value="ROBOT_ARM" />
              <el-option label="人工" value="MANUAL" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="下发粒度" prop="dispatchMode">
            <el-select v-model="formData.dispatchMode" class="!w-1/1">
              <el-option label="一次取放（COMPOSITE）" value="COMPOSITE" />
              <el-option label="分步取、移、放" value="STEP_BY_STEP" />
              <el-option label="车端预置程序" value="PRESET_FLOW" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="起点类型" prop="sourceType">
            <el-select v-model="formData.sourceType" class="!w-1/1">
              <el-option v-for="item in locationTypes" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="终点类型" prop="targetType">
            <el-select v-model="formData.targetType" class="!w-1/1">
              <el-option v-for="item in locationTypes" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="起点区域">
            <el-input v-model="formData.sourceZoneCode" maxlength="64" placeholder="如 RACK" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="终点区域">
            <el-input v-model="formData.targetZoneCode" maxlength="64" placeholder="如 RACK" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="起点站点">
            <el-input v-model="formData.sourceStationCode" maxlength="64" placeholder="AGV 站点，如 AP1" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="终点站点">
            <el-input v-model="formData.targetStationCode" maxlength="64" placeholder="AGV 站点，如 AP5" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="载荷" prop="cargoKind">
            <el-select v-model="formData.cargoKind" class="!w-1/1">
              <el-option label="整盘 / 托板" value="PLATE" />
              <el-option label="管件" value="TUBE" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="托板类型">
            <el-input v-model="formData.plateType" maxlength="64" placeholder="如 Plate_5" />
          </el-form-item>
        </el-col>
        <el-col v-if="formData.dispatchMode === 'PRESET_FLOW'" :span="12">
          <el-form-item label="车端程序" prop="presetFlowKey">
            <el-input v-model="formData.presetFlowKey" maxlength="128" placeholder="车端已标定的工作流名" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="单趟件数" prop="agvLoadCapacity">
            <el-input-number v-model="formData.agvLoadCapacity" :min="1" controls-position="right" class="!w-1/1" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="优选级">
            <el-input-number v-model="formData.priority" :min="0" controls-position="right" class="!w-1/1" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="需要门禁">
            <el-switch v-model="formData.doorRequired" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="启用" prop="enabled">
            <el-switch v-model="formData.enabled" :active-value="1" :inactive-value="0" />
          </el-form-item>
        </el-col>
        <el-col :span="24">
          <el-form-item label="备注">
            <el-input v-model="formData.remark" type="textarea" maxlength="512" />
          </el-form-item>
        </el-col>
      </el-row>
    </el-form>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :disabled="formLoading" @click="submitForm">确定</el-button>
    </template>
  </Dialog>
</template>

<script lang="ts" setup>
import { TransportRouteApi, TransportRouteVO } from '@/api/transport/route'

const locationTypes = [
  { label: '存储位', value: 'STORAGE' },
  { label: '机台', value: 'MACHINE' },
  { label: '缓存位', value: 'BUFFER' },
  { label: '门禁', value: 'DOOR' }
]

const emit = defineEmits(['success'])
const message = useMessage()

const dialogVisible = ref(false)
const dialogTitle = ref('')
const formLoading = ref(false)
const formType = ref<'create' | 'update'>('create')
const formRef = ref()
const formData = ref<TransportRouteVO>(emptyForm())
const formRules = {
  routeCode: [{ required: true, message: '路线编码不能为空', trigger: 'blur' }],
  routeName: [{ required: true, message: '路线名称不能为空', trigger: 'blur' }],
  routeType: [{ required: true, message: '执行载体不能为空', trigger: 'change' }],
  dispatchMode: [{ required: true, message: '下发粒度不能为空', trigger: 'change' }],
  sourceType: [{ required: true, message: '起点类型不能为空', trigger: 'change' }],
  targetType: [{ required: true, message: '终点类型不能为空', trigger: 'change' }],
  cargoKind: [{ required: true, message: '载荷不能为空', trigger: 'change' }],
  agvLoadCapacity: [{ required: true, message: '单趟件数不能为空', trigger: 'blur' }],
  enabled: [{ required: true, message: '启用状态不能为空', trigger: 'change' }],
  presetFlowKey: [{
    validator: (_rule: unknown, value: string, callback: (error?: Error) => void) => {
      if (formData.value.dispatchMode === 'PRESET_FLOW' && !value) {
        callback(new Error('请填写车端程序'))
        return
      }
      callback()
    },
    trigger: 'blur'
  }]
}

function emptyForm(): TransportRouteVO {
  return {
    routeCode: '',
    routeName: '',
    routeType: 'AGV',
    sourceType: 'STORAGE',
    targetType: 'STORAGE',
    dispatchMode: 'COMPOSITE',
    cargoKind: 'PLATE',
    agvLoadCapacity: 1,
    doorRequired: false,
    priority: 0,
    enabled: 1
  }
}

const open = async (type: 'create' | 'update', id?: number) => {
  dialogVisible.value = true
  dialogTitle.value = type === 'create' ? '新增路线' : '编辑路线'
  formType.value = type
  formData.value = emptyForm()
  if (id) {
    formLoading.value = true
    try {
      formData.value = await TransportRouteApi.getRoute(id)
    } finally {
      formLoading.value = false
    }
  }
}
defineExpose({ open })

const submitForm = async () => {
  await formRef.value.validate()
  formLoading.value = true
  try {
    if (formType.value === 'create') {
      await TransportRouteApi.createRoute(formData.value)
      message.success('路线已创建')
    } else {
      await TransportRouteApi.updateRoute(formData.value)
      message.success('路线已更新')
    }
    dialogVisible.value = false
    emit('success')
  } finally {
    formLoading.value = false
  }
}
</script>
