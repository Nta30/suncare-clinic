import { useEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import Button from './Button'
import styles from './FormDialog.module.css'

const focusable = 'button:not(:disabled), input:not(:disabled):not([readonly]), select:not(:disabled), textarea:not(:disabled), [tabindex="0"]'

export default function FormDialog({ titleId, busy, onClose, children, maxWidth = 'max-w-xl' }) {
  const panel = useRef(null)
  const closeTimer = useRef(null)
  const [closing, setClosing] = useState(false)
  useEffect(() => () => window.clearTimeout(closeTimer.current), [])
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

  function close() {
    if (busy || closeTimer.current != null) return
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      onClose()
      return
    }
    setClosing(true)
    closeTimer.current = window.setTimeout(() => {
      closeTimer.current = null
      setClosing(false)
      onClose()
    }, 220)
  }

  function keyDown(event) {
    if (closing) {
      event.preventDefault()
      event.stopPropagation()
      return
    }
    if (event.key === 'Escape') {
      event.preventDefault()
      event.stopPropagation()
      close()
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

  return createPortal(<div className={`${styles.backdrop} ${closing ? styles.closing : ''} fixed inset-0 z-[80] flex items-center justify-center bg-slate-950/55 p-4`} onKeyDown={keyDown}
    onClickCapture={(event) => {
      // Footer cancel buttons share the same close callback as the header.
      const button = event.target.closest?.('button')
      if (button?.dataset.dialogClose != null) {
        event.preventDefault()
        event.stopPropagation()
        close()
      }
    }}>
    <div ref={panel} role='dialog' aria-modal='true' aria-labelledby={titleId} aria-busy={busy || closing} tabIndex={-1}
      className={`${styles.panel} relative max-h-[90dvh] w-full ${maxWidth} overflow-y-auto rounded-2xl border border-clinical-border bg-white p-5 shadow-2xl sm:p-6`}>
      <Button className='absolute right-3 top-3 px-3' disabled={busy || closing} onClick={close} aria-label='Đóng biểu mẫu'>×</Button>
      {children}
    </div>
  </div>, document.body)
}
