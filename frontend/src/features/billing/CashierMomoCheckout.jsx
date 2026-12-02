import { useCallback, useEffect, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faQrcode, faRotateRight } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import MomoCheckoutDialog from './MomoCheckoutDialog'
import { openMomoCheckout, reconcileMomoCheckout } from '../../services/billingApi'
import { scanOnlineDemo } from '../../services/onlineAppointmentApi'

const reconciliationMessages = {
  PENDING: 'MoMo đang xử lý giao dịch. Hãy kiểm tra lại sau.',
  UNKNOWN: 'Chưa xác định được kết quả từ MoMo. Hãy kiểm tra lại sau.',
  FAILED: 'MoMo xác nhận giao dịch thất bại. Có thể lấy mã mới nếu hóa đơn còn khoản cần thu.',
  EXPIRED: 'Mã thanh toán mô phỏng đã hết hạn. Hãy lấy mã mới nếu hóa đơn còn khoản cần thu.',
  MISSING: 'Hóa đơn chưa có yêu cầu thanh toán MoMo.',
}

export default function CashierMomoCheckout({
  invoiceId, amount, canCollect, disabled, formatMoney, onSessionExpired, onReconciled, onCheckingChange,
}) {
  const [view, setView] = useState({})
  const [paymentOpen, setPaymentOpen] = useState(false)
  const active = useRef(true)
  const busy = useRef(false)
  const demoKey = view.checkout?.demo ? view.checkout.requestKey : null

  const showSuccess = useCallback(() => {
    setView((previous) => ({
      checkout: previous.checkout || { amount, expiresAt: new Date(Date.now() + 60000).toISOString() },
      succeeded: true,
    }))
    setPaymentOpen(true)
    onReconciled(invoiceId, Boolean(demoKey))
  }, [amount, demoKey, invoiceId, onReconciled])

  useEffect(() => {
    active.current = true
    return () => { active.current = false }
  }, [])

  useEffect(() => {
    if (!paymentOpen || !demoKey || view.succeeded || view.action) return
    let watching = true
    let timer
    async function refresh() {
      if (!busy.current) {
        try {
          const result = await reconcileMomoCheckout(invoiceId, demoKey)
          if (!watching) return
          if (!busy.current && result.status === 'SUCCEEDED') {
            showSuccess()
            return
          }
          if (!busy.current && ['FAILED', 'EXPIRED'].includes(result.status)) {
            setView({ status: reconciliationMessages.EXPIRED })
            setPaymentOpen(false)
            return
          }
        } catch (failure) {
          if (!watching) return
          if (!busy.current && failure.status === 401) {
            onSessionExpired(failure.message)
            return
          }
        }
      }
      if (watching) timer = window.setTimeout(refresh, 2000)
    }
    timer = window.setTimeout(refresh, 2000)
    return () => { watching = false; window.clearTimeout(timer) }
  }, [paymentOpen, demoKey, view.succeeded, view.action, invoiceId, showSuccess, onSessionExpired])

  async function openCheckout() {
    if (busy.current || disabled) return
    if (view.checkout && Date.parse(view.checkout.expiresAt) > Date.now() && view.checkout.amount === amount) {
      setPaymentOpen(true)
      return
    }
    busy.current = true
    setView({ action: 'checkout' })
    try {
      const checkout = await openMomoCheckout(invoiceId)
      if (active.current) {
        if (checkout.requestKey?.startsWith('DEMO-')) {
          const scanUrl = new URL('/', window.location.origin)
          scanUrl.hash = `cashier-demo-scan=${checkout.requestKey}`
          Object.assign(checkout, { demo: true, scanUrl: scanUrl.href, qrCodeData: scanUrl.href })
        }
        setView({ checkout })
        setPaymentOpen(true)
      }
    } catch (failure) {
      if (!active.current) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else setView({ error: failure.message })
    } finally {
      busy.current = false
    }
  }

  async function reconcile({ confirmDemo = false } = {}) {
    if (busy.current || disabled || (confirmDemo && !demoKey)) return
    busy.current = true
    onCheckingChange(true)
    setView((previous) => ({ checkout: previous.checkout, action: confirmDemo ? 'confirm-demo' : 'reconcile' }))
    try {
      if (confirmDemo) {
        await scanOnlineDemo(demoKey, true)
        if (active.current) showSuccess()
        return
      }
      const result = await reconcileMomoCheckout(invoiceId, demoKey)
      if (!active.current) return
      if (result.status === 'SUCCEEDED') {
        showSuccess()
      } else {
        const closed = ['FAILED', 'EXPIRED'].includes(result.status)
        if (closed) setPaymentOpen(false)
        setView((previous) => ({
          checkout: closed ? null : previous.checkout,
          status: demoKey && closed ? reconciliationMessages.EXPIRED
            : demoKey ? 'Đang chờ mở liên kết thanh toán mô phỏng.'
              : reconciliationMessages[result.status] || reconciliationMessages.UNKNOWN,
        }))
      }
    } catch (failure) {
      if (!active.current) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else setView((previous) => ({
        checkout: previous.checkout,
        ...(failure.code === 'MOMO_REQUEST_NOT_FOUND'
          ? { status: reconciliationMessages.MISSING }
          : { error: failure.message }),
      }))
    } finally {
      busy.current = false
      onCheckingChange(false)
    }
  }

  const title = 'Thanh toán QR'
  return <section className='space-y-4 rounded-2xl border border-clinical-border bg-clinical-canvas p-4 sm:p-5' aria-label={title} aria-busy={Boolean(view.action)}>
    <div className='flex flex-wrap items-center justify-between gap-2'>
      <h3 className='text-lg font-bold'>{title}</h3>
      <div className='flex flex-wrap gap-2'>
        {canCollect && <Button variant='primary' aria-haspopup='dialog' disabled={disabled || Boolean(view.action)} onClick={openCheckout}>
          <FontAwesomeIcon icon={faQrcode} />{view.action === 'checkout' ? 'Đang lấy thông tin…' : 'Lấy mã thanh toán'}
        </Button>}
        <Button variant='outline' disabled={disabled || Boolean(view.action)} onClick={reconcile}>
          <FontAwesomeIcon icon={faRotateRight} />{view.action === 'reconcile' ? 'Đang kiểm tra…' : 'Kiểm tra trạng thái'}
        </Button>
      </div>
    </div>
    {view.error && <p role='alert' className='text-sm text-clinical-danger'>{view.error}</p>}
    {view.status && <p role='status' className='rounded-lg bg-suncare-100 p-3 text-sm text-suncare-800'>{view.status}</p>}
    {view.checkout && <MomoCheckoutDialog
      open={paymentOpen && (Boolean(view.succeeded) || !disabled)}
      checkout={view.checkout}
      formatMoney={formatMoney}
      succeeded={Boolean(view.succeeded)}
      successTitle={demoKey ? 'Thanh toán mô phỏng thành công' : 'Thanh toán MoMo thành công'}
      successDescription='Hệ thống đã ghi nhận giao dịch và cập nhật trạng thái hóa đơn.'
      onConfirmDemo={demoKey ? () => reconcile({ confirmDemo: true }) : undefined}
      demoBusy={disabled || Boolean(view.action)}
      onClose={() => setPaymentOpen(false)}>
      {view.error && <p role='alert' className='text-sm text-clinical-danger'>{view.error}</p>}
      {!view.succeeded && view.status && <p role='status' className='text-sm text-clinical-muted'>{view.status}</p>}
      {!view.succeeded && <Button disabled={Boolean(view.action)} onClick={reconcile}>Kiểm tra trạng thái</Button>}
    </MomoCheckoutDialog>}
  </section>
}
