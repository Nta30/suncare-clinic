import { useEffect, useId, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faClipboardCheck, faPaperPlane } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { getToken } from '../../services/accountApi'
import { getOnlinePrevisit, submitOnlinePrevisit } from '../../services/appointmentScheduleApi'

const fields = [
  { name: 'symptoms', label: 'Triệu chứng hiện tại', required: true },
  { name: 'symptomProgression', label: 'Diễn tiến', required: true },
  { name: 'currentMedications', label: 'Thuốc đang sử dụng' },
  { name: 'otherNotes', label: 'Tiền sử hoặc dị ứng cần lưu ý' },
]
const fieldLimit = 500
const submittedTime = new Intl.DateTimeFormat('vi-VN', {
  dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Saigon',
})

export default function OnlinePrevisit({ appointmentId, isDoctor = false, canSubmit = false, onSessionExpired }) {
  const id = useId()
  const [view, setView] = useState({ loading: true })
  const [draft, setDraft] = useState({})
  const [fieldErrors, setFieldErrors] = useState({})
  const [submitError, setSubmitError] = useState(null)
  const [submitting, setSubmitting] = useState(false)
  const [reload, setReload] = useState(0)
  const inFlight = useRef(false)
  const mounted = useRef(true)

  useEffect(() => {
    mounted.current = true
    return () => { mounted.current = false }
  }, [])

  useEffect(() => {
    let active = true
    getOnlinePrevisit(getToken(), appointmentId, isDoctor).then((data) => {
      if (active) setView({ data })
    }).catch((failure) => {
      if (!active) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else if (failure.status === 404 && failure.code === 'PREVISIT_NOT_FOUND') setView({ empty: true })
      else setView({ error: failure.message })
    })
    return () => { active = false }
  }, [appointmentId, isDoctor, onSessionExpired, reload])

  function refresh() {
    setView({ loading: true })
    setSubmitError(null)
    setReload((previous) => previous + 1)
  }

  async function send(event) {
    event.preventDefault()
    if (inFlight.current || !canSubmit) return
    const form = event.currentTarget
    const payload = Object.fromEntries(fields.map(({ name }) => [name, (draft[name] || '').trim()]))
    const missing = fields.filter(({ name, required }) => required && !payload[name])
    if (missing.length) {
      setFieldErrors(Object.fromEntries(missing.map(({ name, label }) => [name, `Vui lòng nhập ${label.toLowerCase()}.`])))
      form.elements.namedItem(missing[0].name)?.focus()
      return
    }

    inFlight.current = true
    setSubmitting(true)
    setSubmitError(null)
    setFieldErrors({})
    try {
      const data = await submitOnlinePrevisit(getToken(), appointmentId, payload)
      if (mounted.current) {
        setView({ data })
        setDraft({})
      }
    } catch (failure) {
      if (!mounted.current) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else {
        setFieldErrors(failure.fieldErrors || {})
        setSubmitError({
          message: failure.message,
          review: failure.code === 'PREVISIT_ALREADY_SUBMITTED',
          closed: failure.code === 'PREVISIT_SUBMISSION_CLOSED',
        })
      }
    } finally {
      inFlight.current = false
      if (mounted.current) setSubmitting(false)
    }
  }

  return <section className='min-w-0 space-y-4 rounded-2xl border border-clinical-border bg-white p-4 sm:p-5'
    aria-labelledby={`${id}-heading`} aria-busy={Boolean(view.loading || submitting)}>
    <div className='flex items-start gap-3'>
      <span className='grid size-10 shrink-0 place-items-center rounded-xl bg-clinical-leaf-soft text-clinical-success'>
        <FontAwesomeIcon icon={faClipboardCheck} aria-hidden='true' />
      </span>
      <div>
        <h2 id={`${id}-heading`} className='text-lg font-bold'>Bảng khai trước khám trực tuyến</h2>
        {canSubmit && !isDoctor && view.empty && <p className='mt-1 text-sm text-clinical-muted'>Mô tả triệu chứng và diễn tiến để bác sĩ chuẩn bị cho buổi khám.</p>}
      </div>
    </div>
    {view.loading && <p role='status' className='text-sm text-clinical-muted'>Đang tải bảng khai…</p>}
    {view.error && <div className='space-y-2'>
      <p role='alert' className='text-sm text-clinical-danger'>{view.error}</p>
      <Button onClick={refresh}>Thử tải lại bảng khai</Button>
    </div>}
    {view.data && <div className='space-y-4 text-sm'>
      <p role='status' className='rounded-lg bg-clinical-leaf-soft p-3 font-semibold text-clinical-success'>
        <FontAwesomeIcon icon={faClipboardCheck} className='mr-2' aria-hidden='true' />
        Bảng khai đã gửi · <time dateTime={view.data.submittedAt}>{submittedTime.format(new Date(view.data.submittedAt))}</time>
      </p>
      <dl className='grid gap-3 sm:grid-cols-2'>
        {fields.map(({ name, label }) => <div key={name} className='min-w-0 rounded-lg border border-clinical-border p-3'>
          <dt className='font-semibold'>{label}</dt>
          <dd className='mt-1 whitespace-pre-wrap break-words text-clinical-muted'>{view.data[name] || 'Chưa khai báo'}</dd>
        </div>)}
      </dl>
    </div>}
    {view.empty && (canSubmit && !isDoctor ? <form onSubmit={send} className='space-y-4'>
      <div className='grid gap-4 sm:grid-cols-2'>
        {fields.map(({ name, label, required }) => {
          const value = draft[name] || ''
          const fieldId = `${id}-${name}`
          return <div key={name} className='min-w-0 space-y-1.5 rounded-xl bg-clinical-canvas p-3'>
            <label htmlFor={fieldId} className='block text-sm font-semibold'>
              {label}{required && <span className='ml-1 text-clinical-danger' aria-hidden='true'>*</span>}
            </label>
            <textarea id={fieldId} name={name} rows={3} required={required} maxLength={fieldLimit} value={value}
              disabled={submitting || submitError?.closed || submitError?.review}
              aria-invalid={Boolean(fieldErrors[name])}
              aria-describedby={`${fieldId}-count${fieldErrors[name] ? ` ${fieldId}-error` : ''}`}
              className='block w-full min-w-0 resize-y rounded-lg border border-clinical-border-strong bg-white px-3 py-2 text-sm focus-visible:outline-2 focus-visible:outline-suncare-700 disabled:opacity-60'
              onChange={(event) => {
                const next = event.target.value
                setDraft((previous) => ({ ...previous, [name]: next }))
                setFieldErrors((previous) => ({ ...previous, [name]: undefined }))
              }} />
            <p id={`${fieldId}-count`} className='text-right text-xs tabular-nums text-clinical-muted'>{value.length} / {fieldLimit}</p>
            {fieldErrors[name] && <p id={`${fieldId}-error`} className='text-sm text-clinical-danger'>{fieldErrors[name]}</p>}
          </div>
        })}
      </div>
      {submitError && <p role='alert' className='text-sm text-clinical-danger'>{submitError.message}</p>}
      {submitError?.review
        ? <Button onClick={refresh}>Xem bảng khai đã gửi</Button>
        : <Button type='submit' variant='primary' disabled={submitting || submitError?.closed}>
          <FontAwesomeIcon icon={faPaperPlane} aria-hidden='true' />
          {submitting ? 'Đang gửi…' : 'Gửi bảng khai trước khám'}
        </Button>}
    </form> : <p role='status' className='text-sm text-clinical-muted'>
      {isDoctor ? 'Bệnh nhân chưa gửi bảng khai.' : 'Chưa có bảng khai. Lịch này đã đóng nhận bảng khai.'}
    </p>)}
  </section>
}
