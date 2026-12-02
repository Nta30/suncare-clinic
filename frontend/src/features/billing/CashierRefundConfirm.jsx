import { useEffect, useRef } from 'react'
import Button from '../../components/ui/Button'

export default function CashierRefundConfirm({ open, amount, reference, onCancel, onConfirm }) {
  const dialog = useRef(null)
  useEffect(() => {
    const element = dialog.current
    if (open) { if (!element.open) element.showModal(); return undefined }
    const timer = window.setTimeout(() => element.close(), window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 160)
    return () => window.clearTimeout(timer)
  }, [open])
  return <dialog ref={dialog} data-visible={open} onCancel={(event) => { event.preventDefault(); onCancel() }} aria-labelledby='refund-confirm-title' className='fixed inset-0 m-auto max-h-[90dvh] w-[calc(100%-2rem)] max-w-md overflow-y-auto translate-y-1 rounded-2xl border border-clinical-border bg-white p-5 text-clinical-ink opacity-0 shadow-xl transition-[opacity,transform] duration-150 backdrop:bg-slate-950/40 data-[visible=true]:translate-y-0 data-[visible=true]:opacity-100 motion-reduce:transition-none'>
    <h2 id='refund-confirm-title' className='text-lg font-bold'>Ghi nhận khoản hoàn đã chi</h2>
    <p className='mt-3 text-sm'>Xác nhận đã giao <strong>{amount}</strong> tiền mặt cho người bệnh và có phiếu ký nhận?</p>
    <p className='mt-2 break-words text-sm'>Mã biên nhận: <strong>{reference}</strong></p>
    <p className='mt-2 text-sm text-clinical-muted'>Thao tác này ghi nhận khoản tiền đã chi. Nếu mất phản hồi, hãy xác minh yêu cầu; không giao tiền lần nữa.</p>
    <div className='mt-5 flex flex-wrap justify-end gap-2'><Button onClick={onCancel}>Quay lại</Button><Button variant='primary' onClick={onConfirm}>Ghi nhận đã chi</Button></div>
  </dialog>
}
