export const money = (value) =>
  value == null
    ? '—'
    : `${new Intl.NumberFormat('vi-VN').format(BigInt(value))} ₫`

export function performingDepartment(service, roomId) {
  const rooms = service?.rooms || []
  if (roomId)
    return (
      rooms.find((room) => String(room.roomId) === String(roomId))
        ?.departmentId ?? null
    )
  const departments = [...new Set(rooms.map((room) => room.departmentId))]
  return departments.length === 1 ? departments[0] : null
}

export function clinicalTotals(orders) {
  const active = orders.filter(
    (order) => order.lineStatus !== 'CANCELLED'
  )
  if (
    active.some((order) =>
      [order.amount, order.paidAmount, order.outstandingAmount].some(
        (value) => value == null
      )
    )
  )
    return null
  return active.reduce(
    (sum, order) => ({
      total: sum.total + BigInt(order.amount),
      paid: sum.paid + BigInt(order.paidAmount),
      outstanding: sum.outstanding + BigInt(order.outstandingAmount)
    }),
    { total: 0n, paid: 0n, outstanding: 0n }
  )
}

// UI guidance only; the backend rechecks ownership, locks and every past allocation.
export function canCancelClinicalOrder(order) {
  return order?.status === 'PENDING_PAYMENT'
    && order.lineStatus === 'ACTIVE'
    && ['DRAFT', 'ISSUED'].includes(order.invoiceStatus)
    && ['NOT_DUE', 'UNPAID'].includes(order.paymentStatus)
    && order.paidAmount === '0'
    && !order.fullyPaidAt
}

export function doctorWorkflow(encounterId, orders, results, billing) {
  const activeOrders = orders.filter(order => order.status !== 'CANCELLED')
  const paid = Boolean(billing?.examinationInvoiced) && BigInt(billing.unbilledAmount || '0') === 0n
    && billing.invoices.filter(({ invoice }) => invoice.status !== 'VOID').every(({ invoice, paymentStatus }) =>
      invoice.status === 'ISSUED' && ['PAID', 'NOT_APPLICABLE'].includes(paymentStatus))
  const reviewed = orders.every(order => order.status === 'CANCELLED' || (order.status === 'COMPLETED'
    && results.some(result => result.orderId === order.id && result.current && result.review?.encounterId === encounterId
      && result.review.resultVersionId === result.resultId)))
  return { hasOrders: activeOrders.length > 0, paid, reviewed, treatmentReady: !activeOrders.length || (paid && reviewed) }
}

export function encounterSteps(withClinicalOrders, { paid = false, treatmentReady = true, showInvoices = false } = {}) {
  if (!withClinicalOrders) return [['clinical', 'Khám lâm sàng'], ['treatment', 'Chẩn đoán và điều trị'], ['invoices', 'Viện phí']]
  return [
    ['clinical', 'Khám lâm sàng'],
    ['orders', 'Cận lâm sàng'],
    ...(!paid || showInvoices ? [['invoices', 'Viện phí']] : []),
    ...(treatmentReady ? [['treatment', 'Chẩn đoán và điều trị']] : [])
  ]
}
