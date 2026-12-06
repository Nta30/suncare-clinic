import { useEffect, useRef, useState } from 'react'
import Button from '../../components/ui/Button'

export const scheduleField = 'mt-1 min-h-10 w-full rounded-lg border border-clinical-border-strong bg-white px-3 py-2 text-sm focus-visible:outline-suncare-700 disabled:opacity-60'

export default function ScheduleDialog({ title, children, onClose, busy = false }) {
  const ref = useRef(null)
  const timer = useRef(null)
  const [closing, setClosing] = useState(false)
  function close() {
    if (busy || closing) return
    setClosing(true)
    timer.current = window.setTimeout(onClose, window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 120)
  }
  useEffect(() => {
    const previous = document.activeElement
    ref.current.showModal()
    return () => { window.clearTimeout(timer.current); previous?.focus() }
  }, [])
  return <dialog ref={ref} onCancel={event => { event.preventDefault(); close() }} aria-label={title} data-closing={closing}
    className='schedule-dialog m-auto max-h-[90dvh] w-[min(94vw,580px)] overflow-y-auto rounded-xl border border-clinical-border bg-white p-5 text-clinical-ink shadow-xl backdrop:bg-slate-950/40 motion-safe:animate-[schedule-enter_120ms_ease-out]'>
    <header className='mb-4 flex items-center justify-between gap-3'><h2 className='text-lg font-bold'>{title}</h2><Button disabled={busy} aria-label='Đóng hộp thoại' onClick={close}>Đóng</Button></header>
    <fieldset disabled={busy || closing}>{children}</fieldset>
  </dialog>
}
