import { useEffect, useRef } from 'react'
import { createPortal } from 'react-dom'
import Button from './Button'

const focusable = 'button:not(:disabled), input:not(:disabled):not([readonly]), select:not(:disabled), textarea:not(:disabled), [tabindex="0"]'

export default function FormDialog({ titleId, busy, onClose, children }) {
  const panel = useRef(null)
  useEffect(() => {
    const previous = document.activeElement
    const overflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    const first = panel.current.querySelector('input:not(:disabled):not([readonly]), select:not(:disabled), textarea:not(:disabled)')
    const target = first || panel.current
    target.focus()
    return () => {
      document.body.style.overflow = overflow
      if (previous?.isConnected) previous.focus()
    }
  }, [])

  function keyDown(event) {
    if (event.key === 'Escape') {
      event.preventDefault()
      event.stopPropagation()
      if (!busy) onClose()
    }
    if (event.key !== 'Tab') return
    const controls = [...panel.current.querySelectorAll(focusable)]
    const first = controls[0]
    const last = controls[controls.length - 1]
    if (!first) {
      event.preventDefault()
      panel.current.focus()
    }
    else if (event.shiftKey && (document.activeElement === first || document.activeElement === panel.current)) {
      event.preventDefault()
      last.focus()
    } else if (!event.shiftKey && (document.activeElement === last || document.activeElement === panel.current)) {
      event.preventDefault()
      first.focus()
    }
  }

  return createPortal(<div className='fixed inset-0 z-[80] flex items-center justify-center bg-slate-950/55 p-4' onKeyDown={keyDown}>
    <div ref={panel} role='dialog' aria-modal='true' aria-labelledby={titleId} aria-busy={busy} tabIndex={-1}
      className='relative max-h-[90dvh] w-full max-w-xl overflow-y-auto rounded-2xl border border-clinical-border bg-white p-5 shadow-2xl sm:p-6'>
      <Button className='absolute right-3 top-3 px-3' disabled={busy} onClick={onClose} aria-label='Đóng biểu mẫu'>×</Button>
      {children}
    </div>
  </div>, document.body)
}
