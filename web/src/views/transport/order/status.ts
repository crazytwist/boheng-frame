export const statusLabel = (status?: string) => {
  const labels: Record<string, string> = {
    CREATED: '已创建',
    DISPATCHED: '已下发',
    EXECUTING: '执行中',
    PARTIALLY_COMPLETED: '部分完成',
    COMPLETED: '已完成',
    FAILED: '失败',
    CANCELLED: '已取消'
  }
  return status ? labels[status] || status : '—'
}

export const statusType = (status?: string) => {
  if (status === 'COMPLETED') return 'success'
  if (status === 'FAILED' || status === 'CANCELLED') return 'danger'
  if (status === 'EXECUTING' || status === 'DISPATCHED') return 'warning'
  return 'info'
}

export const itemStatusLabel = (status?: string) => {
  const labels: Record<string, string> = {
    WAITING: '待搬运',
    ON_AGV: '在车上',
    DELIVERED: '已送达',
    FAILED: '失败'
  }
  return status ? labels[status] || status : '—'
}
