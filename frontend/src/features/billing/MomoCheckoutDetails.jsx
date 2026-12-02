import { useEffect, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faArrowUpRightFromSquare, faCircleCheck, faClock } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'

const secondsLeft = (expiresAt) => Math.max(0, Math.ceil((Date.parse(expiresAt) - Date.now()) / 1000)) || 0

export default function MomoCheckoutDetails({
  checkout,
  formatMoney,
  succeeded = false,
  successTitle = 'Thanh toán thành công',
  successDescription = '',
  onConfirmDemo,
  demoBusy = false,
}) {
  const { expiresAt, qrCodeData, payUrl, amount, demo, scanUrl } = checkout
  const [remaining, setRemaining] = useState(() => secondsLeft(expiresAt))
  const [qr, setQr] = useState({})
  const expired = !succeeded && remaining === 0

  useEffect(() => {
    if (expired || succeeded) return
    const timer = window.setInterval(() => setRemaining(secondsLeft(expiresAt)), 250)
    return () => window.clearInterval(timer)
  }, [expired, succeeded, expiresAt])

  useEffect(() => {
    if (!qrCodeData || expired || succeeded) return
    let active = true
    import('qrcode').then(({ default: encoder }) =>
      encoder.toDataURL(qrCodeData, { margin: 4, scale: 6 }),
    ).then((image) => {
      if (active) setQr({ image })
    }).catch(() => {
      if (active) setQr({ failed: true })
    })
    return () => { active = false }
  }, [qrCodeData, expired, succeeded])

  if (succeeded) {
    return <div role='status' className='grid min-w-0 justify-items-center gap-3 rounded-2xl border border-clinical-success/30 bg-clinical-leaf-soft/50 p-5 text-center'>
      <span className='grid size-16 place-items-center rounded-full bg-clinical-leaf-soft text-clinical-success'>
        <FontAwesomeIcon icon={faCircleCheck} className='text-4xl' aria-hidden='true' />
      </span>
      <div className='min-w-0 space-y-1'>
        <p className='text-lg font-bold text-clinical-success'>{successTitle}</p>
        <p className='break-words text-2xl font-bold tabular-nums text-clinical-ink'>{formatMoney(amount)}</p>
        {successDescription && <p className='text-sm text-clinical-ink'>{successDescription}</p>}
      </div>
    </div>
  }

  if (expired) {
    return <p role='status' className='rounded-lg bg-suncare-100 p-3 text-sm text-suncare-800'>
      {demo ? 'Mã giả lập đã hết hạn. Đóng cửa sổ rồi mở lại để xem mã mới.' : 'Yêu cầu MoMo đã hết hạn. Cần đối soát trước khi cấp mã thanh toán mới.'}
    </p>
  }

  const countdown = [Math.floor(remaining / 60), remaining % 60]
    .map((value) => String(value).padStart(2, '0')).join(':')

  return <div className='grid min-w-0 justify-items-center gap-3 rounded-2xl border border-suncare-200 bg-suncare-50 p-4 text-center sm:p-5'>
    {scanUrl ? <p className='rounded-lg bg-suncare-100 px-3 py-2 text-sm font-semibold text-suncare-900'>
      Quét mã QR hoặc bấm xác nhận ngay bên dưới để hoàn tất thanh toán mô phỏng. Không thu tiền thật.
    </p> : demo && <p className='rounded-lg bg-suncare-100 px-3 py-2 text-sm font-semibold text-suncare-900'>
      Chỉ dùng để trình diễn. Mã này không thu tiền hay xác nhận lịch hẹn.
    </p>}
    <div className='min-w-0'>
      <p className='text-sm text-clinical-muted'>{demo ? 'Số tiền minh họa' : 'Số tiền thanh toán'}</p>
      <p className='break-words text-2xl font-bold tabular-nums text-suncare-900'>{formatMoney(amount)}</p>
    </div>
    {(payUrl || demo) && (qr.image
      ? <img src={qr.image} alt={demo ? 'Mã QR giả lập' : 'Mã QR thanh toán MoMo'} width='192' height='192' className='h-auto w-48 max-w-full rounded-xl border border-clinical-border bg-white' />
      : <p role='status' className='text-sm text-clinical-muted'>
        {!qrCodeData || qr.failed ? (demo ? 'Không tạo được mã giả lập.' : 'QR không khả dụng. Hãy mở cổng MoMo.') : 'Đang hiển thị mã QR…'}
      </p>)}
    <div className='inline-flex items-center gap-1.5 rounded-full bg-suncare-100 px-2.5 py-1 text-xs text-suncare-800'>
      <FontAwesomeIcon icon={faClock} aria-hidden='true' />
      <span>Còn lại</span>
      <span role='timer' aria-label='Thời gian còn lại' className='font-bold tabular-nums'>{countdown}</span>
    </div>
    {scanUrl && (onConfirmDemo
      ? <Button variant='primary' disabled={demoBusy} onClick={onConfirmDemo}>
        {demoBusy ? 'Đang xác nhận thanh toán…' : 'Xác nhận thanh toán'}
      </Button>
      : <a href={scanUrl} target='_blank' rel='noopener noreferrer'
        className='inline-flex min-h-11 items-center rounded-xl bg-suncare-400 px-4 text-sm font-semibold text-clinical-ink'>
        Mở liên kết mô phỏng
      </a>)}
    {payUrl && qr.image && <p className='text-sm text-clinical-muted'>Quét mã bằng ứng dụng MoMo Sandbox.</p>}
    {payUrl && <a className='inline-flex min-h-11 max-w-full items-center justify-center gap-2 rounded-xl bg-suncare-400 px-4 py-2 text-sm font-semibold text-clinical-ink hover:bg-suncare-500 focus-visible:outline-2'
      href={payUrl} target='_blank' rel='noopener noreferrer'>
      <FontAwesomeIcon icon={faArrowUpRightFromSquare} aria-hidden='true' />Mở cổng MoMo Sandbox
    </a>}
    {payUrl && <p className='max-w-xs text-sm text-clinical-muted'>Sau khi thanh toán, quay lại đây để kiểm tra trạng thái giao dịch.</p>}
  </div>
}
