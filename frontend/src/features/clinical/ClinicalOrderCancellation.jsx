import Notification from '../../components/ui/Notification'
import { useEffect, useId, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import Button from '../../components/ui/Button'
import { cancelClinicalOrder, getClinicalOrderCancellation, getClinicalOrders } from '../../services/encounterApi'
import { canCancelClinicalOrder, money } from './clinicalOrderState'

const labels = { PENDING_PAYMENT: 'Chờ thanh toán', READY: 'Chờ đến phòng CLS', QUEUED: 'Đang chờ thực hiện', ACCEPTED: 'Đã tiếp nhận', IN_PROGRESS: 'Đang thực hiện', COMPLETED: 'Đã hoàn tất CLS', CANCELLED: 'Đã hủy' }
const reasons = { CLINICAL_DECISION: 'Quyết định chuyên môn', PATIENT_REQUEST: 'Bệnh nhân yêu cầu', EXPIRED: 'Hết hạn thực hiện' }
const input = 'mt-1 min-h-11 w-full rounded-lg border border-clinical-border-strong bg-white px-3 py-2 text-sm disabled:bg-clinical-canvas'

function validate(data, orderId) {
  if (data?.orderId !== orderId || !labels[data.status] || typeof data.version !== 'string' || !data.version) {
    throw new Error('Chưa xác minh được dữ liệu hủy chỉ định. Hãy kiểm tra lại.')
  }
  return data
}

async function readCurrent(encounterId, orderId, signal) {
  const [detail, orders] = await Promise.all([
    getClinicalOrderCancellation(encounterId, orderId, signal),
    getClinicalOrders(encounterId, signal)
  ])
  const order = Array.isArray(orders) && orders.find((item) => item.id === orderId)
  if (!order) throw new Error('Chưa xác minh được dòng thu hiện tại. Hãy kiểm tra lại.')
  return { ...validate(detail, orderId), order: { ...order, status: detail.status } }
}

export default function ClinicalOrderCancellation({ encounterId, order, writable, onSessionExpired, onGuardChange, onChanged, onClose }) {
  const id = useId()
  const dialog = useRef(null)
  const command = useRef(null)
  const sending = useRef(false)
  const mounted = useRef(false)
  const closing = useRef(false)
  const timer = useRef(null)
  const [state, setState] = useState({ loading: true })
  const [reason, setReason] = useState('CLINICAL_DECISION')
  const [note, setNote] = useState('')
  const [confirmed, setConfirmed] = useState(false)
  const [busy, setBusy] = useState(false)
  const [pending, setPending] = useState(false)
  const [blocked, setBlocked] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const noticeRef = useRef(null)

  function verified(data) {
    setState({ data })
    onChanged()
    if (data.status === 'CANCELLED') {
      setError('')
      command.current = null
      setPending(false)
      setNote('')
      setNotice('Chỉ định đã được hủy trên máy chủ. Lượt khám được giữ nguyên.')
      window.requestAnimationFrame(() => noticeRef.current?.focus())
    }
  }
  useEffect(() => {
    mounted.current = true
    dialog.current?.showModal()
    const controller = new AbortController()
    readCurrent(encounterId, order.id, controller.signal).then((data) => {
      if (!controller.signal.aborted) setState({ data: validate(data, order.id) })
    }).catch((failure) => {
      if (!controller.signal.aborted) {
        setState({ error: failure.message })
        if (failure.status === 401) onSessionExpired(failure.message)
      }
    })
    return () => { mounted.current = false; controller.abort(); window.clearTimeout(timer.current) }
  }, [encounterId, order.id, onSessionExpired])
  useEffect(() => {
    onGuardChange?.('clinical-cancel', true)
    return () => onGuardChange?.('clinical-cancel', false)
  }, [onGuardChange])
  useEffect(() => {
    if (!pending && !note) return undefined
    const warn = (event) => { event.preventDefault(); event.returnValue = '' }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [pending, note])

  async function read() {
    if (sending.current || closing.current) return
    sending.current = true
    setBusy(true)
    setError('')
    try {
      const data = await readCurrent(encounterId, order.id)
      if (!mounted.current) return
      verified(data)
      setConfirmed(false)
      if (data.status !== 'CANCELLED') setNotice(pending ? 'Chưa thấy trạng thái đã hủy. Thử lại nguyên yêu cầu để xác minh; nội dung đang được giữ nguyên.' : 'Đã tải trạng thái mới. Kiểm tra và xác nhận lại trước khi hủy.')
    } catch (failure) {
      if (mounted.current) {
        setError(failure.message)
        if (failure.status === 401) onSessionExpired(failure.message)
      }
    } finally { sending.current = false; if (mounted.current) setBusy(false) }
  }
  async function submit(event) {
    event.preventDefault()
    if (sending.current || closing.current || (!pending && (!writable || blocked || !confirmed || !canCancelClinicalOrder(state.data?.order)))) return
    if (!pending) {
      if (!note.trim() || note.length > 1000) { setError('Nhập ghi chú lý do từ 1 đến 1000 ký tự.'); return }
      command.current = { key: crypto.randomUUID(), body: { version: state.data.version, reason, note: note.trim() } }
    }
    if (!command.current) return
    sending.current = true
    setBusy(true)
    setPending(true)
    setError('')
    setNotice('')
    try {
      const data = validate(await cancelClinicalOrder(encounterId, order.id, command.current.body, command.current.key), order.id)
      if (data.status !== 'CANCELLED') throw new Error('Chưa xác minh được trạng thái đã hủy.')
      if (mounted.current) verified(data)
    } catch (failure) {
      if (!mounted.current) return
      const known = [400, 401, 403, 404, 409, 422].includes(failure.status)
      const permissionChangedWhilePending = pending && [401, 403, 404].includes(failure.status)
      if (known && !permissionChangedWhilePending) { setPending(false); command.current = null; setConfirmed(false) }
      if ([403, 404].includes(failure.status) || ['ENCOUNTER_NOT_IN_PROGRESS', 'CLINICAL_ORDER_NOT_CANCELLABLE', 'CLINICAL_INVOICE_INVALID', 'CLINICAL_ORDER_ALREADY_PAID'].includes(failure.code)) setBlocked(true)
      setError(failure.message)
      if (failure.status === 401) onSessionExpired(failure.message)
      // Verify real state after rejection or a lost response; keep the original command if still unknown.
      try {
        const data = await readCurrent(encounterId, order.id)
        if (mounted.current) { verified(data); setConfirmed(false) }
      } catch (readFailure) {
        if (mounted.current) {
          setState((old) => ({ ...old, error: readFailure.message }))
          if (readFailure.status === 401) onSessionExpired(readFailure.message)
        }
      }
    } finally { sending.current = false; if (mounted.current) setBusy(false) }
  }
  function close() {
    if (sending.current || pending || closing.current) return
    if (note && state.data?.status !== 'CANCELLED' && !window.confirm('Bỏ nội dung hủy chỉ định đang soạn?')) return
    closing.current = true
    dialog.current?.classList.add('logout-dialog--closing')
    timer.current = window.setTimeout(() => { dialog.current?.close(); onClose() }, window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 180)
  }
  const data = state.data
  const cancelled = data?.status === 'CANCELLED'
  const canCancel = writable && !blocked && canCancelClinicalOrder(data?.order) && !state.error
  return createPortal(<dialog ref={dialog} onCancel={(event) => { event.preventDefault(); close() }} aria-labelledby={`${id}-title`}
    className='logout-dialog m-auto max-h-[calc(100dvh-2rem)] w-[min(36rem,calc(100%-2rem))] overflow-y-auto rounded-2xl border border-clinical-border bg-white p-0 text-clinical-ink shadow-xl backdrop:bg-clinical-ink/60'>
    <form onSubmit={submit} className='space-y-4 p-4 sm:p-6' aria-busy={busy || state.loading}>
      <h2 id={`${id}-title`} className='text-xl font-bold'>{cancelled ? 'Thông tin hủy chỉ định CLS' : 'Hủy chỉ định CLS'}</h2>
      <div className='min-w-0 text-sm'><p className='break-words font-semibold'>{order.serviceName}</p><p className='mt-1 break-all text-clinical-muted'>Mã chỉ định: {order.code}</p></div>
      {state.loading && <p role='status' className='text-sm'>Đang kiểm tra trạng thái chỉ định…</p>}
      {data && <p className='text-sm'>Trạng thái: <strong>{labels[data.status]}</strong> · Giá gốc: {money(order.amount)}</p>}
      {state.error && <Notification as='p' type='error' inline role='alert' className='text-sm text-clinical-danger'>{state.error} Chưa xác minh lại dữ liệu hiện tại.</Notification>}
      {error && <Notification as='p' type='error' inline role='alert' className='text-sm text-clinical-danger'>{error}</Notification>}
      {notice && <Notification as='p' type='success' ref={noticeRef} tabIndex={-1} role='status' className='text-sm text-clinical-success'>{notice}</Notification>}
      {pending && <Notification as='p' type='warning' inline role='status' className='rounded-lg bg-suncare-100 p-3 text-sm text-clinical-warning'>Chưa xác minh được kết quả gửi. Giữ nguyên nội dung và màn hình; kiểm tra trạng thái hoặc thử lại cùng yêu cầu. Chưa thể đóng hộp thoại.</Notification>}
      {cancelled ? <div className='space-y-3 text-sm'>
        <p>Lý do: <strong>{reasons[data.reason] || 'Chưa xác minh'}</strong></p>
        <p className='whitespace-pre-wrap break-words'>{data.note || 'Không có ghi chú.'}</p>
        {data.reason === 'EXPIRED' && <p>CLS đã hủy do hết hạn. Dòng hóa đơn và lịch sử thanh toán được giữ nguyên.</p>}
      </div> : canCancel || pending ? <>
        <p className='text-sm text-clinical-muted'>Chỉ bác sĩ phụ trách được hủy chỉ định chưa thu tiền, chưa bắt đầu và trước khi Lab tiếp nhận. Máy chủ kiểm tra lại điều kiện khi xác nhận.</p>
        <div><label className='block text-sm font-semibold' htmlFor={`${id}-reason`}>Lý do hủy *</label><select id={`${id}-reason`} className={input} disabled={busy || pending} value={reason} onChange={(event) => setReason(event.target.value)}><option value='CLINICAL_DECISION'>Quyết định chuyên môn</option><option value='PATIENT_REQUEST'>Bệnh nhân yêu cầu</option></select></div>
        <div><label className='block text-sm font-semibold' htmlFor={`${id}-note`}>Ghi chú lý do *</label><textarea id={`${id}-note`} required maxLength={1000} rows={3} className={input} disabled={busy || pending} value={note} onChange={(event) => setNote(event.target.value)} /></div>
        <label className='flex items-start gap-2 text-sm'><input type='checkbox' className='mt-1 size-4 shrink-0' disabled={busy || pending} checked={confirmed} onChange={(event) => setConfirmed(event.target.checked)} /><span>Tôi xác nhận hủy đúng chỉ định trên.</span></label>
      </> : data && <p className='text-sm text-clinical-warning'>Hiện không được phép hủy chỉ định. Chỉ hủy khi chưa thu tiền, chưa bắt đầu, trước khi Lab tiếp nhận và lượt khám còn cho phép.</p>}
      <div className='flex flex-wrap justify-end gap-2 border-t border-clinical-border pt-4'>
        <Button disabled={busy || pending} onClick={close}>Đóng</Button>
        {!state.loading && <Button disabled={busy} onClick={read}>Kiểm tra trạng thái</Button>}
        {(canCancel || pending) && <Button type='submit' variant='primary' disabled={busy || (!pending && (!confirmed || !note.trim()))}>{busy ? 'Đang xử lý…' : pending ? 'Thử lại yêu cầu hủy' : 'Xác nhận hủy chỉ định'}</Button>}
      </div>
    </form>
  </dialog>, document.body)
}
