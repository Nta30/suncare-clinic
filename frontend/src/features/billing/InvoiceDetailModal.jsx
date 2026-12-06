import Notification from '../../components/ui/Notification'
import { useEffect, useId, useRef, useState } from 'react'
import { createPortal, flushSync } from 'react-dom'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faPrint, faXmark } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { getInvoicePrintDetail, prepareInvoiceMomo } from '../../services/encounterApi'
import { getCashInvoicePrintDetail, openMomoCheckout } from '../../services/billingApi'
import InvoiceContent from './InvoiceContent'
import styles from './InvoiceDetail.module.css'

async function loadInvoice(encounterId, invoiceId, signal, allowMomo = true) {
  const data = encounterId == null
    ? await getCashInvoicePrintDetail(invoiceId)
    : await getInvoicePrintDetail(encounterId, invoiceId, signal)
  if (data.invoice?.id !== invoiceId || !Array.isArray(data.invoice.lines) || !Array.isArray(data.rooms)) {
    throw new Error('Dữ liệu chi tiết hóa đơn không hợp lệ.')
  }
  let qrImage
  let qrError
  if (allowMomo && data.payment?.qrStatus === 'READY' && Date.parse(data.payment.expiresAt) > Date.now()) {
    try {
      const { default: encoder } = await import('qrcode')
      qrImage = await encoder.toDataURL(data.payment.qrCodeData, { margin: 4, width: 240 })
    } catch {
      qrError = 'Không hiển thị được QR. Có thể in hóa đơn và thanh toán tiền mặt.'
    }
  }
  return { data, qrImage, qrError }
}

export default function InvoiceDetailModal({
  encounterId,
  invoiceId,
  onClose,
  onSessionExpired,
  allowMomo = true,
  returnFocusId
}) {
  const id = useId()
  const dialog = useRef(null)
  const opener = useRef(null)
  const closing = useRef(false)
  const timer = useRef(null)
  const printLock = useRef(false)
  const [state, setState] = useState({ loading: true })
  const [revision, setRevision] = useState(0)
  const [printing, setPrinting] = useState(false)
  const [preparing, setPreparing] = useState(false)
  const [actionError, setActionError] = useState('')
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [])
  useEffect(() => {
    opener.current = document.activeElement
    dialog.current?.showModal()
    const overflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    return () => {
      window.clearTimeout(timer.current)
      document.body.style.overflow = overflow
      const target = (returnFocusId && document.getElementById(returnFocusId))
        || (opener.current?.isConnected ? opener.current : document.getElementById(`invoice-view-${invoiceId}`))
      target?.focus({ preventScroll: true })
    }
  }, [invoiceId, returnFocusId])
  useEffect(() => {
    const controller = new AbortController()
    loadInvoice(encounterId, invoiceId, controller.signal, allowMomo)
      .then((view) => {
        if (controller.signal.aborted) return
        setState(view)
      })
      .catch((failure) => {
        if (controller.signal.aborted) return
        if (failure.status === 401) onSessionExpired(failure.message)
        else setState({ error: failure.message })
      })
    return () => controller.abort()
  }, [encounterId, invoiceId, revision, onSessionExpired, allowMomo])
  const printable = state.data?.invoice.status === 'ISSUED'
  const qrImage = Date.parse(state.data?.payment?.expiresAt) > now ? state.qrImage : undefined
  const sepayStatus = state.data?.sepay?.status
  useEffect(() => {
    if (sepayStatus !== 'READY') return undefined
    const controller = new AbortController()
    let timer
    const refresh = async () => {
      if (!printLock.current && !document.hidden) {
        try {
          const view = await loadInvoice(encounterId, invoiceId, controller.signal, allowMomo)
          if (!controller.signal.aborted) setState(view)
        } catch (failure) {
          if (!controller.signal.aborted) {
            if (failure.status === 401) onSessionExpired(failure.message)
            else setState({ error: 'Chưa xác minh được số dư mới. Hãy tải lại chi tiết hóa đơn.' })
          }
        }
      }
      if (!controller.signal.aborted) timer = window.setTimeout(refresh, 5000)
    }
    timer = window.setTimeout(refresh, 5000)
    return () => { controller.abort(); window.clearTimeout(timer) }
  }, [sepayStatus, encounterId, invoiceId, onSessionExpired, allowMomo])
  useEffect(() => {
    if (!printable) return undefined
    document.body.dataset.suncareInvoicePrint = 'true'
    return () => {
      delete document.body.dataset.suncareInvoicePrint
    }
  }, [printable])
  function close() {
    if (closing.current || printLock.current) return
    closing.current = true
    dialog.current?.classList.add('logout-dialog--closing')
    timer.current = window.setTimeout(
      () => {
        dialog.current?.close()
        onClose()
      },
      window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 180
    )
  }
  async function print() {
    if (!printable || printLock.current) return
    printLock.current = true
    setPrinting(true)
    setActionError('')
    try {
      // Re-read balances and QR eligibility immediately before printing.
      const view = await loadInvoice(encounterId, invoiceId, undefined, allowMomo)
      flushSync(() => setState(view))
      await document.fonts.ready
      for (const image of document.querySelectorAll('[data-suncare-invoice-paper] img')) await image.decode()
      if (Date.parse(view.data.payment?.expiresAt) <= Date.now()) flushSync(() => setNow(Date.now()))
      if (dialog.current?.open && view.data.invoice.status === 'ISSUED') window.print()
    } catch (failure) {
      if (failure.status === 401) onSessionExpired(failure.message)
      else setActionError(failure.message || 'Không mở được bản in. Hãy thử lại.')
    } finally {
      printLock.current = false
      setPrinting(false)
    }
  }
  async function prepareQr() {
    if (!allowMomo || printLock.current) return
    printLock.current = true
    setPreparing(true)
    setActionError('')
    try {
      if (encounterId == null) await openMomoCheckout(invoiceId)
      else await prepareInvoiceMomo(encounterId, invoiceId)
      setState(await loadInvoice(encounterId, invoiceId, undefined, allowMomo))
    } catch (failure) {
      if (failure.status === 401) onSessionExpired(failure.message)
      else setActionError(failure.message)
    } finally {
      printLock.current = false
      setPreparing(false)
    }
  }
  return createPortal(
    <>
      <dialog
        ref={dialog}
        aria-labelledby={`${id}-title`}
        onCancel={(event) => {
          event.preventDefault()
          close()
        }}
        onClick={(event) => {
          if (event.target === event.currentTarget) {
            const r = event.currentTarget.getBoundingClientRect()
            if (
              event.clientX < r.left ||
              event.clientX > r.right ||
              event.clientY < r.top ||
              event.clientY > r.bottom
            )
              close()
          }
        }}
        className={`logout-dialog ${styles.dialog}`}
      >
        <header className={styles.modalHeader}>
          <div>
            <h2 id={`${id}-title`} className='text-xl font-bold'>Chi tiết hóa đơn</h2>
            <p className='mt-1 text-xs text-clinical-muted'>Thông tin viện phí và bản in khổ A4</p>
          </div>
          <Button
            autoFocus
            onClick={close}
            disabled={printing || preparing}
            aria-label='Đóng chi tiết hóa đơn'
            className='shrink-0 px-3'
          >
            <FontAwesomeIcon icon={faXmark} />
          </Button>
        </header>
        <div className={styles.scroll} aria-busy={state.loading}>
          {state.loading && (
            <p role='status' className='p-5 text-sm'>
              Đang tải chi tiết hóa đơn...
            </p>
          )}
          {state.error && (
            <Notification as='div' type='error' inline
              role='alert'
              className='space-y-3 p-5 text-sm text-clinical-danger'
            >
              <p>{state.error}</p>
              <Button
                onClick={() => {
                  setState({ loading: true })
                  setRevision((value) => value + 1)
                }}
              >
                Thử lại chi tiết hóa đơn
              </Button>
            </Notification>
          )}
          {state.data && (
            <>
              {!printable && (
                <p className='mb-3 text-sm text-clinical-muted'>
                  Chỉ in hóa đơn đã phát hành. Nội dung dưới đây để đối chiếu.
                </p>
              )}
              <InvoiceContent detail={state.data} qrImage={qrImage} qrError={state.qrError} qrExpired={Date.parse(state.data.payment?.expiresAt) <= now} allowMomo={allowMomo} />
            </>
          )}
        </div>
        <footer className={styles.modalFooter}>
          {actionError && <Notification as='p' type='error' inline role='alert' className='w-full text-sm text-clinical-danger'>{actionError}</Notification>}
          {allowMomo && printable && (!sepayStatus || sepayStatus === 'DISABLED') && !['PAID', 'NOT_PAYABLE'].includes(state.data?.payment?.qrStatus) && !qrImage && <Button onClick={prepareQr} disabled={printing || preparing}>
            {preparing ? 'Đang chuẩn bị QR…' : 'Chuẩn bị QR MoMo'}
          </Button>}
          <Button onClick={close} disabled={printing || preparing}>
            Đóng
          </Button>
          <Button
            variant='primary'
            onClick={print}
            disabled={!printable || printing || preparing}
            title={
              !printable ? 'Chỉ in hóa đơn đã phát hành' : 'In hóa đơn khổ A4'
            }
          >
            <FontAwesomeIcon icon={faPrint} />
            {printing ? 'Đang mở hộp thoại in...' : 'In hóa đơn'}
          </Button>
        </footer>
      </dialog>
      {printable && (
        <div data-suncare-invoice-paper className={styles.printRoot}>
          <InvoiceContent detail={state.data} qrImage={qrImage} qrError={state.qrError} qrExpired={Date.parse(state.data.payment?.expiresAt) <= now} allowMomo={allowMomo} />
        </div>
      )}
    </>,
    document.body
  )
}
