import Notification from '../../components/ui/Notification'
import { useRef, useState } from 'react'
import Button from '../../components/ui/Button'
import InvoiceDetailModal from './InvoiceDetailModal'
import { reconcileMomoCheckout } from '../../services/billingApi'

export default function CashierMomoCheckout({ invoiceId, disabled, onReconciled, onDetailClosed, onCheckingChange, onSessionExpired }) {
  const [open, setOpen] = useState(false)
  const [view, setView] = useState({})
  const busy = useRef(false)
  async function reconcile() {
    if (busy.current || disabled) return
    busy.current = true
    onCheckingChange(true)
    setView({ loading: true })
    try {
      await reconcileMomoCheckout(invoiceId)
      // A request result is not the payment status of the whole invoice.
      setView({ message: 'Đã đối soát các yêu cầu MoMo. Số dư hóa đơn được tải lại từ máy chủ.' })
      onReconciled(invoiceId)
    } catch (failure) {
      if (failure.status === 401) onSessionExpired(failure.message)
      else setView({ error: failure.message })
    } finally {
      busy.current = false
      onCheckingChange(false)
    }
  }
  return <section className='space-y-3 rounded-xl border border-clinical-border p-4' aria-label='MoMo hóa đơn' aria-busy={Boolean(view.loading)}>
    <h3 className='font-bold'>Thanh toán MoMo qua hóa đơn in</h3>
    <p className='text-sm text-clinical-muted'>Chuẩn bị và in QR trên hóa đơn. Chỉ ghi nhận thanh toán sau khi hệ thống xác minh giao dịch.</p>
    <div className='flex flex-wrap gap-2'>
      <Button onClick={() => setOpen(true)} disabled={disabled || view.loading}>Xem / in hóa đơn</Button>
      <Button onClick={reconcile} disabled={disabled || view.loading}>{view.loading ? 'Đang đối soát…' : 'Đối soát MoMo'}</Button>
    </div>
    {view.error && <Notification as='p' type='error' inline role='alert' className='text-sm text-clinical-danger'>{view.error}</Notification>}
    {view.message && <Notification type='info'>{view.message}</Notification>}
    {open && <InvoiceDetailModal invoiceId={invoiceId} onClose={() => {
      setOpen(false)
      onDetailClosed?.(invoiceId)
    }} onSessionExpired={onSessionExpired} />}
  </section>
}
