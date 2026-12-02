import BookingRefundRequests from './BookingRefundRequests'

const holdLabels = {
  ACTIVE: 'Đang giữ chỗ',
  EXPIRED: 'Đã hết hạn giữ chỗ',
  CONFIRMED: 'Đã xác nhận giữ chỗ',
}

const paymentLabels = {
  NOT_STARTED: 'Chưa tạo yêu cầu thanh toán',
  CREATED: 'Đang chờ xác minh thanh toán',
  PENDING: 'Đang chờ xác minh thanh toán',
  EXPIRED: 'Yêu cầu thanh toán đã hết hạn',
  FAILED: 'Giao dịch thất bại',
  SUCCEEDED: 'Đã ghi nhận giao dịch MoMo',
}

const appointmentLabels = {
  BOOKED: 'Đã xác nhận lịch hẹn',
  COMPLETED: 'Đã hoàn tất',
  CANCELLED: 'Đã hủy',
  NO_SHOW: 'Vắng mặt',
}

export default function OnlineBookingStatus({ status, formatMoney, expired }) {
  const holdStatus = expired && status.holdStatus === 'ACTIVE' ? 'EXPIRED' : status.holdStatus
  const title = status.appointment
    ? appointmentLabels[status.appointment.status] || 'Đã có lịch hẹn'
    : holdStatus === 'EXPIRED' ? holdLabels.EXPIRED : paymentLabels[status.paymentStatus] || 'Đang theo dõi giữ chỗ'
  return <section className='space-y-3 rounded-xl border border-clinical-border bg-white p-4 text-sm' aria-label='Kết quả kiểm tra giữ chỗ' aria-live='polite'>
    <p className={`rounded-lg px-3 py-2 font-bold ${status.appointment?.status === 'BOOKED' ? 'bg-clinical-leaf-soft text-clinical-success' : 'bg-suncare-100 text-suncare-800'}`}>{title}</p>
    <dl className='grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-2'>
      <dt className='text-clinical-muted'>Mã giữ chỗ</dt><dd className='break-all font-semibold'>{status.holdCode}</dd>
      <dt className='text-clinical-muted'>Giữ chỗ</dt><dd>{holdLabels[holdStatus] || 'Chưa rõ'}</dd>
      <dt className='text-clinical-muted'>Thanh toán</dt><dd>{status.demoPayment && status.paymentStatus === 'SUCCEEDED'
        ? 'Đã ghi nhận thanh toán mô phỏng' : paymentLabels[status.paymentStatus] || 'Chưa rõ'}</dd>
      {status.appointment && <>
        <dt className='text-clinical-muted'>Lịch hẹn</dt>
        <dd className='break-words font-semibold'>{appointmentLabels[status.appointment.status] || 'Đã có lịch hẹn'} · {status.appointment.code}</dd>
      </>}
    </dl>
    {status.refunds?.length > 0 && <div className='border-t border-clinical-border pt-3'>
      <BookingRefundRequests refunds={status.refunds} formatMoney={formatMoney} />
    </div>}
  </section>
}

