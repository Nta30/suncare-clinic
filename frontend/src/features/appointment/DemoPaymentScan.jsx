import { useEffect, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faCircleCheck } from '@fortawesome/free-solid-svg-icons'
import { scanOnlineDemo } from '../../services/onlineAppointmentApi'

export default function DemoPaymentScan({ scanKey, cashier }) {
  const [result, setResult] = useState(null)

  useEffect(() => {
    let active = true
    scanOnlineDemo(scanKey, cashier).then(() => {
      if (active) setResult({ success: true })
    }).catch((error) => {
      if (active) setResult({ message: error.message })
    })
    return () => { active = false }
  }, [scanKey, cashier])

  return <main className='mx-auto my-12 max-w-lg rounded-2xl border border-clinical-border bg-white p-6 text-center'>
    {result?.success && <span className='mx-auto mb-3 grid size-14 place-items-center rounded-full bg-clinical-leaf-soft text-clinical-success'>
      <FontAwesomeIcon icon={faCircleCheck} className='text-3xl' aria-hidden='true' />
    </span>}
    <h1 className='text-xl font-bold'>Thanh toán mô phỏng</h1>
    <p role={result?.message ? 'alert' : 'status'} className='mt-3 text-sm'>
      {result?.success ? (cashier ? 'Đã thanh toán mô phỏng. Quay lại màn thu ngân để xem hóa đơn.'
        : 'Đã xác nhận thanh toán thành công. Quay lại màn hình đặt lịch để xem chi tiết.')
        : result?.message ?? 'Đang xác nhận mã thanh toán thử…'}
    </p>
  </main>
}
