const refundLabels = {
  REQUESTED: 'Chờ hoàn tiền',
  PROCESSING: 'Đang xử lý hoàn tiền',
  COMPLETED: 'Đã hoàn tiền',
}

export default function BookingRefundRequests({ refunds, formatMoney }) {
  return <ul className='space-y-2'>
    {refunds.map((refund) => <li className='break-words' key={refund.code}>
      <p className='font-semibold'>{refundLabels[refund.status] || 'Đã ghi nhận yêu cầu hoàn'}</p>
      <p className='text-clinical-muted'>{refund.code} · {formatMoney(refund.amount)}</p>
    </li>)}
  </ul>
}
