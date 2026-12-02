import { useEffect, useId, useRef, useState } from 'react'
import Button from '../../components/ui/Button'
import { markEncounterNoShow } from '../../services/encounterApi'

export default function EncounterNoShow({ encounterId, endsAt, disabled, onRecorded, onSessionExpired }) {
  const id = useId()
  const dialog = useRef(null)
  const trigger = useRef(null)
  const pending = useRef(false)
  const slotEnd = Date.parse(endsAt)
  const [now, setNow] = useState(() => Date.now())
  const [reason, setReason] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const ended = now > slotEnd

  useEffect(() => {
    if (!Number.isFinite(slotEnd) || now > slotEnd) return undefined
    const timer = window.setTimeout(() => setNow(Date.now()), Math.min(60000, Math.max(1, slotEnd - Date.now() + 1)))
    return () => window.clearTimeout(timer)
  }, [slotEnd, now])

  function open() {
    setReason('')
    setError('')
    dialog.current.showModal()
  }

  async function submit(event) {
    event.preventDefault()
    if (pending.current || !reason.trim()) return
    pending.current = true
    setBusy(true)
    setError('')
    try {
      const result = await markEncounterNoShow(encounterId, reason.trim())
      if (result.status !== 'NO_SHOW' || result.encounterId !== encounterId) {
        throw new Error('Chưa xác minh được trạng thái vắng mặt. Hãy thử gửi lại.')
      }
      dialog.current.close()
      onRecorded(result)
    } catch (failure) {
      if (failure.status === 401) onSessionExpired(failure.message)
      else setError(failure.fieldErrors?.reason || failure.message)
    } finally {
      pending.current = false
      setBusy(false)
    }
  }

  return (
    <div className='flex flex-wrap items-center gap-2'>
      <Button ref={trigger} variant='danger' disabled={disabled || !ended} onClick={open}
        aria-describedby={!ended ? `${id}-timing` : undefined}>
        Ghi nhận vắng mặt
      </Button>
      {!ended && <p id={`${id}-timing`} className='text-sm text-clinical-muted'>Có thể ghi nhận sau khi khung giờ khám kết thúc.</p>}
      <dialog ref={dialog} aria-labelledby={`${id}-title`} aria-describedby={`${id}-description`}
        onCancel={(event) => { if (pending.current) event.preventDefault() }}
        onClose={() => trigger.current?.focus()}
        className='m-auto max-h-[calc(100dvh-2rem)] w-[calc(100%-2rem)] max-w-lg overflow-y-auto rounded-2xl border border-clinical-border bg-white p-5 text-clinical-ink shadow-xl backdrop:bg-slate-950/55 sm:p-6'>
        <form onSubmit={submit} className='space-y-4'>
          <div className='rounded-xl bg-suncare-50 p-3'>
            <h2 id={`${id}-title`} className='text-xl font-bold'>Xác nhận bệnh nhân vắng mặt</h2>
            <p id={`${id}-description`} className='mt-2 text-sm text-clinical-muted'>Lượt khám sẽ chuyển sang trạng thái Vắng mặt. Khoản phí đã thu được giữ nguyên.</p>
          </div>
          <div>
            <label htmlFor={`${id}-reason`} className='text-sm font-semibold'>Lý do vắng mặt (bắt buộc)</label>
            <textarea id={`${id}-reason`} required maxLength={500} rows={4} disabled={busy} autoFocus
              value={reason} onChange={(event) => setReason(event.target.value)}
              aria-describedby={`${id}-limit`}
              className='mt-1 w-full rounded-lg border border-clinical-border-strong px-3 py-2 text-sm focus-visible:outline-2 focus-visible:outline-suncare-700' />
            <p id={`${id}-limit`} className='text-right text-xs text-clinical-muted'>{reason.length} / 500</p>
            {error && <p role='alert' className='mt-2 text-sm font-semibold text-clinical-danger'>{error}</p>}
          </div>
          <div className='flex flex-wrap justify-end gap-2'>
            <Button disabled={busy} onClick={() => dialog.current.close()}>Hủy</Button>
            <Button type='submit' variant='danger' disabled={busy || !reason.trim()}>{busy ? 'Đang ghi nhận…' : 'Xác nhận vắng mặt'}</Button>
          </div>
        </form>
      </dialog>
    </div>
  )
}
