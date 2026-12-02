import { useEffect, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faClock, faTrashCan } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { getToken } from '../../services/accountApi'
import { cancelOnlineAppointment, getOnlineCancellation } from '../../services/appointmentScheduleApi'
import BookingRefundRequests from './BookingRefundRequests'

const cancellationWindow = 24 * 60 * 60 * 1000

export default function OnlineAppointmentCancellation({ appointment, formatMoney, onCancelled, onRefresh, onSessionExpired }) {
  const { appointmentId, appointmentCode, appointmentStatus, encounterStatus, startsAt } = appointment
  const [now, setNow] = useState(() => Date.now())
  const [dialogOpen, setDialogOpen] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [refunds, setRefunds] = useState(null)
  const [refundError, setRefundError] = useState('')
  const [reload, setReload] = useState(0)
  const dialog = useRef(null)
  const cancelButton = useRef(null)
  const heading = useRef(null)
  const mounted = useRef(true)
  const inFlight = useRef(false)
  const cancelled = appointmentStatus === 'CANCELLED'
  const deadline = Date.parse(startsAt) - cancellationWindow
  const planned = appointmentStatus === 'BOOKED' && encounterStatus === 'PLANNED'
  const canCancel = planned && now <= deadline

  useEffect(() => {
    mounted.current = true
    return () => { mounted.current = false }
  }, [])

  useEffect(() => {
    if (!canCancel) return
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [canCancel])

  useEffect(() => {
    const element = dialog.current
    if (dialogOpen) {
      if (!element.open) element.showModal()
      return
    }
    if (!element.open) return
    const duration = window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 160
    const timer = window.setTimeout(() => element.close(), duration)
    return () => window.clearTimeout(timer)
  }, [dialogOpen])

  useEffect(() => {
    if (!cancelled) return
    let active = true
    getOnlineCancellation(getToken(), appointmentId).then((result) => {
      if (!active) return
      setRefunds(result.refunds)
      setRefundError('')
    }).catch((failure) => {
      if (!active) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else setRefundError(failure.message)
    })
    return () => { active = false }
  }, [appointmentId, cancelled, onSessionExpired, reload])

  function openDialog() {
    const current = Date.now()
    setNow(current)
    if (planned && current <= deadline) setDialogOpen(true)
  }

  async function confirm() {
    if (inFlight.current) return
    inFlight.current = true
    setBusy(true)
    setError('')
    try {
      const result = await cancelOnlineAppointment(getToken(), appointmentId)
      if (!mounted.current) return
      setRefunds(result.refunds)
      onCancelled(appointmentId, result.status)
    } catch (failure) {
      if (!mounted.current) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else setError(!failure.status || failure.status >= 500
        ? 'Chưa xác nhận được kết quả hủy. Hãy tải lại lịch hẹn để kiểm tra.'
        : failure.message)
    } finally {
      inFlight.current = false
      if (mounted.current) {
        setDialogOpen(false)
        setBusy(false)
      }
    }
  }

  return <section className='space-y-4 rounded-2xl border border-clinical-border bg-white p-4 sm:p-5' aria-labelledby='online-cancel-heading'>
    <h2 ref={heading} tabIndex={-1} id='online-cancel-heading' className='text-lg font-bold'>
      {cancelled ? 'Hoàn tiền lịch khám' : 'Hủy lịch khám online'}
    </h2>
    {cancelled ? <div className='space-y-3 text-sm' aria-live='polite'>
      {refunds === null && !refundError && <p role='status'>Đang tải thông tin hoàn tiền…</p>}
      {refunds?.length === 0 && <p className='text-clinical-muted'>Chưa có yêu cầu hoàn tiền.</p>}
      {refunds?.length > 0 && <BookingRefundRequests refunds={refunds} formatMoney={formatMoney} />}
      {refundError && <div className='space-y-2'>
        <p role='alert' className='text-clinical-danger'>{refundError}</p>
        <Button onClick={() => { setRefundError(''); setReload((value) => value + 1) }}>Thử tải lại yêu cầu hoàn</Button>
      </div>}
    </div> : <>
      <p id='online-cancel-policy' className={`rounded-xl p-3 text-sm ${canCancel ? 'bg-clinical-leaf-soft text-clinical-success' : 'bg-suncare-100 text-suncare-800'}`}>
        <FontAwesomeIcon icon={faClock} className='mr-2' aria-hidden='true' />
        {canCancel ? 'Bạn có thể hủy trước giờ hẹn ít nhất 24 giờ.'
          : planned && Number.isFinite(deadline) ? 'Còn dưới 24 giờ trước giờ hẹn nên không thể hủy online.'
            : 'Lịch hẹn hiện không đủ điều kiện hủy online.'}
      </p>
      <Button ref={cancelButton} variant='danger' disabled={!canCancel || busy || Boolean(error)}
        aria-describedby='online-cancel-policy' onClick={openDialog}>
        <FontAwesomeIcon icon={faTrashCan} aria-hidden='true' />Hủy lịch khám
      </Button>
      {error && <div className='space-y-2'>
        <p role='alert' className='text-sm text-clinical-danger'>{error}</p>
        <Button onClick={onRefresh}>Tải lại lịch hẹn</Button>
      </div>}
    </>}
    <dialog ref={dialog} data-visible={dialogOpen} aria-labelledby='online-cancel-title' aria-describedby='online-cancel-description'
      onCancel={(event) => { event.preventDefault(); if (!busy) setDialogOpen(false) }}
      onClose={() => {
        const target = cancelButton.current
        if (target && !target.disabled) target.focus()
        else heading.current?.focus()
      }}
      className='fixed inset-0 m-auto max-h-[90dvh] w-[calc(100%-2rem)] max-w-md translate-y-1 rounded-2xl border border-clinical-border bg-white p-5 text-clinical-ink opacity-0 shadow-xl transition-[opacity,transform] duration-150 backdrop:bg-slate-950/40 data-[visible=true]:translate-y-0 data-[visible=true]:opacity-100 motion-reduce:transition-none sm:p-6'>
      <h2 id='online-cancel-title' className='text-lg font-bold'>Xác nhận hủy lịch khám</h2>
      <p id='online-cancel-description' className='mt-3 break-words text-sm'>
        Hủy lịch <strong>{appointmentCode}</strong> sẽ giải phóng giờ khám. Hệ thống sẽ ghi nhận yêu cầu hoàn phí khám đã thanh toán.
      </p>
      <div className='mt-5 flex flex-wrap justify-end gap-2'>
        <Button variant='primary' autoFocus disabled={busy} onClick={() => setDialogOpen(false)}>Giữ lịch hẹn</Button>
        <Button variant='danger' disabled={busy} onClick={confirm}>{busy ? 'Đang hủy…' : 'Xác nhận hủy'}</Button>
      </div>
    </dialog>
  </section>
}
