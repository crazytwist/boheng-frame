<template>
  <el-drawer v-model="visible" :title="`车载库位 - ${vehicle?.vehicleCode || ''}`" size="760px">
    <div class="mb-12px flex items-center justify-between">
      <div class="text-13px text-gray-500">
        逻辑态管派单预占，传感器态反映物理有无；两者同时空闲才允许派单。
      </div>
      <el-button type="primary" size="small" @click="openSlotForm('create')" v-hasPermi="['transport:vehicle:update']">
        <Icon icon="ep:plus" class="mr-4px" />新增库位
      </el-button>
    </div>

    <el-table v-loading="loading" :data="slots" border>
      <el-table-column label="区域" prop="areaCode" width="90" align="center" />
      <el-table-column label="位号" prop="posCode" width="75" align="center" />
      <el-table-column label="载荷" prop="cargoKind" width="80" align="center">
        <template #default="scope">{{ cargoLabel(scope.row.cargoKind) }}</template>
      </el-table-column>
      <el-table-column label="逻辑状态" width="95" align="center">
        <template #default="scope">
          <el-tag :type="allocMeta(scope.row.allocStatus).type">{{ allocMeta(scope.row.allocStatus).label }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="传感器" width="85" align="center">
        <template #default="scope">
          <el-tag :type="scope.row.sensorOccupied === 1 ? 'warning' : 'success'">
            {{ scope.row.sensorOccupied === 1 ? '有货' : '无货' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="顺序" prop="sortNo" width="65" align="center" />
      <el-table-column label="备注" prop="remark" min-width="120" show-overflow-tooltip />
      <el-table-column label="操作" width="175" align="center" fixed="right">
        <template #default="scope">
          <el-button
            v-if="scope.row.allocStatus !== 'FREE' || scope.row.sensorOccupied === 1"
            v-hasPermi="['transport:vehicle:update']"
            link
            type="warning"
            @click="handleReset(scope.row)"
          >
            复位
          </el-button>
          <el-button v-hasPermi="['transport:vehicle:update']" link type="primary" @click="openSlotForm('update', scope.row)">编辑</el-button>
          <el-button v-hasPermi="['transport:vehicle:update']" link type="danger" @click="handleDelete(scope.row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <Dialog :title="slotFormMode === 'create' ? '新增车载库位' : '编辑车载库位'" v-model="slotDialogVisible" width="460px">
      <el-form ref="slotFormRef" :model="slotForm" :rules="slotRules" label-width="95px">
        <el-form-item label="车载区域" prop="areaCode">
          <el-input v-model="slotForm.areaCode" placeholder="如 HC_1" />
        </el-form-item>
        <el-form-item label="车载位号" prop="posCode">
          <el-input v-model="slotForm.posCode" placeholder="如 1 / 2" />
        </el-form-item>
        <el-form-item label="承载载荷" prop="cargoKind">
          <el-select v-model="slotForm.cargoKind" class="!w-1/1">
            <el-option label="通用" value="ANY" />
            <el-option label="整盘" value="PLATE" />
            <el-option label="管件" value="TUBE" />
          </el-select>
        </el-form-item>
        <el-form-item label="分配顺序" prop="sortNo">
          <el-input-number v-model="slotForm.sortNo" :min="1" controls-position="right" class="!w-1/1" />
        </el-form-item>
        <el-form-item label="启用状态" prop="enabled">
          <el-radio-group v-model="slotForm.enabled">
            <el-radio :value="1">启用</el-radio>
            <el-radio :value="0">停用</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="slotForm.remark" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="slotDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="slotSubmitting" @click="submitSlot">确定</el-button>
      </template>
    </Dialog>
  </el-drawer>
</template>

<script lang="ts" setup>
import { TransportVehicleApi, TransportVehicleSlotVO, TransportVehicleVO } from '@/api/transport/vehicle'

const emit = defineEmits(['change'])
const message = useMessage()

const visible = ref(false)
const loading = ref(false)
const vehicle = ref<TransportVehicleVO>()
const slots = ref<TransportVehicleSlotVO[]>([])

const slotDialogVisible = ref(false)
const slotFormMode = ref<'create' | 'update'>('create')
const slotSubmitting = ref(false)
const slotFormRef = ref()
const slotForm = ref<TransportVehicleSlotVO>({
  vehicleId: 0,
  areaCode: 'HC_1',
  posCode: '1',
  cargoKind: 'ANY',
  sortNo: 10,
  enabled: 1,
  remark: ''
})

const slotRules = reactive({
  areaCode: [{ required: true, message: '车载区域不能为空', trigger: 'blur' }],
  posCode: [{ required: true, message: '车载位号不能为空', trigger: 'blur' }]
})

const allocMap: Record<string, { label: string; type: 'success' | 'warning' | 'danger' | 'primary' | 'info' }> = {
  FREE: { label: '空闲', type: 'success' },
  RESERVED: { label: '已预占', type: 'warning' },
  OCCUPIED: { label: '已装载', type: 'primary' },
  FAULT: { label: '异常锁定', type: 'danger' }
}

const allocMeta = (status?: string) => allocMap[status || ''] || { label: status || '-', type: 'info' as const }
const cargoLabel = (kind?: string) => (kind === 'PLATE' ? '整盘' : kind === 'TUBE' ? '管件' : '通用')

const loadSlots = async () => {
  if (!vehicle.value?.id) return
  loading.value = true
  try {
    slots.value = await TransportVehicleApi.getSlotList(vehicle.value.id)
  } finally {
    loading.value = false
  }
}

const open = async (row: TransportVehicleVO) => {
  vehicle.value = row
  visible.value = true
  await loadSlots()
}

const openSlotForm = (mode: 'create' | 'update', row?: TransportVehicleSlotVO) => {
  slotFormMode.value = mode
  if (mode === 'create') {
    slotForm.value = {
      vehicleId: vehicle.value!.id!,
      areaCode: 'HC_1',
      posCode: String(slots.value.length + 1),
      cargoKind: 'ANY',
      sortNo: (slots.value.length + 1) * 10,
      enabled: 1,
      remark: ''
    }
  } else if (row) {
    slotForm.value = { ...row }
  }
  slotDialogVisible.value = true
}

const submitSlot = async () => {
  await slotFormRef.value.validate()
  slotSubmitting.value = true
  try {
    if (slotFormMode.value === 'create') {
      await TransportVehicleApi.createSlot(slotForm.value)
      message.success('新增库位成功')
    } else {
      await TransportVehicleApi.updateSlot(slotForm.value)
      message.success('修改库位成功')
    }
    slotDialogVisible.value = false
    await loadSlots()
    emit('change')
  } finally {
    slotSubmitting.value = false
  }
}

const handleReset = async (row: TransportVehicleSlotVO) => {
  await message.confirm(`确认人工复位库位 ${row.areaCode}:${row.posCode}？复位后将恢复为空闲可派单状态。`)
  await TransportVehicleApi.resetSlot(row.id!)
  message.success('已复位')
  await loadSlots()
  emit('change')
}

const handleDelete = async (row: TransportVehicleSlotVO) => {
  await message.delConfirm()
  await TransportVehicleApi.deleteSlot(row.id!)
  message.success('删除成功')
  await loadSlots()
  emit('change')
}

defineExpose({ open })
</script>
