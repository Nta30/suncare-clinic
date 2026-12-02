import { useEffect, useId, useRef } from 'react'
import Button from '../../components/ui/Button'
import MomoCheckoutDetails from './MomoCheckoutDetails'

export default function MomoCheckoutDialog({
  open,
  checkout,
  formatMoney,
  succeeded = false,
  successTitle,
  successDescription,
  onConfirmDemo,
  demoBusy = false,
  onClose,
  children,
}) {
  const dialog = useRef(null)
  const title = useId()

  useEffect(() => {
    const element = dialog.current
    if (open && !element.open) element.showModal()
    if (!open && element.open) element.close()
  }, [open])

  const heading = succeeded
    ? 'Xác nhận thanh toán'
    : checkout?.demo ? 'QR thanh toán giả lập' : 'Thanh toán MoMo Sandbox'

  return <dialog ref={dialog} aria-labelledby={title}
    onCancel={(event) => { event.preventDefault(); onClose() }}
    className='fixed inset-0 m-auto max-h-[calc(100dvh-2rem)] w-[calc(100%-2rem)] max-w-md overflow-y-auto rounded-2xl border border-clinical-border bg-white p-4 text-clinical-ink shadow-xl backdrop:bg-slate-950/45 sm:p-5'>
    <header className='mb-3 flex flex-wrap items-center justify-between gap-2'>
      <h2 id={title} className='text-lg font-bold'>{heading}</h2>
      <Button autoFocus onClick={onClose}>Đóng</Button>
    </header>
    {checkout && <MomoCheckoutDetails
      key={checkout.expiresAt}
      checkout={checkout}
      formatMoney={formatMoney}
      succeeded={succeeded}
      successTitle={successTitle}
      successDescription={successDescription}
      onConfirmDemo={onConfirmDemo}
      demoBusy={demoBusy}
    />}
    {children && <div className='mt-3 space-y-2'>{children}</div>}
  </dialog>
}
