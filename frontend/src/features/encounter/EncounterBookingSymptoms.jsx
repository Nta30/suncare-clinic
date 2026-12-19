import Notification from '../../components/ui/Notification'
import { useEffect, useState } from 'react'
import Button from '../../components/ui/Button'
import { getToken } from '../../services/accountApi'
import { getDoctorAppointment } from '../../services/appointmentScheduleApi'

export default function EncounterBookingSymptoms({ appointmentId, onSessionExpired }) {
  const [state, setState] = useState({ loading: true })
  const [reload, setReload] = useState(0)

  useEffect(() => {
    let current = true
    const token = getToken()
    if (!token) {
      onSessionExpired()
      return undefined
    }
    getDoctorAppointment(token, appointmentId)
      .then((data) => {
        if (data.appointmentId !== appointmentId) throw new Error('Dữ liệu lịch hẹn không khớp lượt khám.')
        if (current) setState({ symptoms: data.symptoms })
      })
      .catch((failure) => {
        if (!current) return
        if (failure.status === 401) onSessionExpired(failure.message)
        else setState({ error: failure.message })
      })
    return () => { current = false }
  }, [appointmentId, reload, onSessionExpired])

  return <section className='space-y-2 rounded-xl border border-clinical-border bg-white p-4 text-sm' aria-label='Triệu chứng khai khi đặt lịch' aria-busy={Boolean(state.loading)}>
    <h3 className='font-semibold'>Triệu chứng / lý do đặt khám</h3>
    {state.loading ? <p role='status' className='text-clinical-muted'>Đang tải triệu chứng đặt lịch…</p>
      : state.error ? <>
        <Notification as='p' type='error' inline role='alert' className='text-clinical-danger'>{state.error}</Notification>
        <Button onClick={() => { setState({ loading: true }); setReload(value => value + 1) }}>Thử lại triệu chứng</Button>
      </> : <>
        <p className='whitespace-pre-wrap break-words'>{state.symptoms?.trim() || 'Bệnh nhân chưa khai triệu chứng khi đặt lịch.'}</p>
        <p className='text-xs text-clinical-muted'>Thông tin do bệnh nhân tự khai; bác sĩ cần khai thác và ghi nhận lâm sàng khi khám.</p>
      </>}
  </section>
}
