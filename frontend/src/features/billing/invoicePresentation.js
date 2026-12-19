export const invoiceMoney = (value) =>
  value == null
    ? '—'
    : `${new Intl.NumberFormat('vi-VN').format(BigInt(value))} đ`
export const invoiceTime = (value) =>
  value
    ? new Intl.DateTimeFormat('vi-VN', {
        timeZone: 'Asia/Saigon',
        dateStyle: 'short',
        timeStyle: 'short'
      }).format(new Date(value))
    : '—'

export function roomDescription(line, rooms) {
  if (line.lineType !== 'CLS') return '—'
  const room = rooms.find((item) => item.lineId === line.id)
  if (!room?.roomName || !['ASSIGNED', 'PREFERRED'].includes(room.source))
    return 'Chờ phân phòng'
  return `${room.roomName}${room.roomCode ? ` · ${room.roomCode}` : ''}${room.source === 'PREFERRED' ? ' (Ưu tiên)' : ''}`
}

export function invoicePaymentSummary(detail) {
  const money = (value) => value != null && /^\d+(?:\.0+)?$/.test(String(value))
    ? BigInt(String(value).split('.')[0]) : null
  const total = money(detail.invoice.totalAmount)
  const due = money(detail.sepay?.outstandingAmount ?? detail.payment?.outstandingAmount)
  const paid = total != null && due != null && due <= total ? total - due : null
  if (detail.invoice.status === 'DRAFT') return { total, due, paid, state: 'draft', label: 'Bản nháp' }
  if (detail.invoice.status !== 'ISSUED') return { total, due, paid, state: 'unknown', label: 'Không còn hiệu lực' }
  const state = paid == null ? 'unknown' : due === 0n ? 'paid' : paid > 0n ? 'partial' : 'pending'
  const labels = { paid: 'Đã thanh toán', partial: 'Thanh toán một phần', pending: 'Chờ thanh toán', unknown: 'Chưa xác minh số dư' }
  return { total, due, paid, state, label: labels[state] }
}
