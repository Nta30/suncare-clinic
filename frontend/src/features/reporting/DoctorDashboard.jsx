import Notification from '../../components/ui/Notification'
import { useEffect, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faCalendarCheck, faClipboard, faFlask, faRotateRight, faUserClock } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { getDoctorDashboard } from '../../services/doctorDashboardApi'

const statuses = { PLANNED: 'Chờ tiếp nhận', IN_PROGRESS: 'Đang khám', WAITING_CLS: 'Chờ CLS', COMPLETED: 'Đã hoàn tất', CANCELLED: 'Đã hủy', NO_SHOW: 'Vắng mặt' }
const date = value => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'medium' }).format(new Date(`${value}T00:00:00+07:00`))
const time = value => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', hour: '2-digit', minute: '2-digit' }).format(new Date(value))
const panel = 'min-w-0 rounded-2xl border border-clinical-border bg-white p-4 sm:p-5'

function Visits({ title, items, onOpen, children }) {
  return <section className={panel}>
    <h2 className='text-lg font-bold'>{title}</h2>
    <p className='mt-1 text-xs text-clinical-muted'>{children}</p>
    {items.length > 0 && <p className='mt-2 text-xs text-clinical-muted sm:hidden'>Vuốt ngang bảng để xem trạng thái và mở hồ sơ.</p>}
    {items.length === 0 ? <p className='py-8 text-sm text-clinical-muted'>Không có lượt khám trong danh sách này.</p> : <div className='mt-3 overflow-x-auto' role='region' aria-label={`Bảng ${title}`} tabIndex={0}>
      <table className='w-full min-w-[560px] text-left text-sm'>
        <thead className='border-b border-clinical-border text-xs text-clinical-muted'><tr>{['Ngày / ca', 'Bệnh nhân', 'Trạng thái', 'Thao tác'].map(label => <th key={label} scope='col' className='p-3'>{label}</th>)}</tr></thead>
        <tbody className='divide-y divide-clinical-border'>{items.map(item => <tr key={item.id}>
          <td className='p-3'><p>{date(item.date)}</p><p className='text-xs text-clinical-muted'>{time(item.startsAt)} · {item.room || 'Chưa có phòng'}</p></td>
          <td className='p-3'><p className='font-semibold'>{item.patientName}</p><p className='text-xs text-clinical-muted'>{item.patientCode} · {item.code}</p></td>
          <td className='p-3'><span className='rounded-lg bg-clinical-canvas px-2 py-1 font-medium'>{statuses[item.status] || item.status}</span>{item.pendingReviews > 0 && <p className='mt-2 text-xs font-semibold text-clinical-warning'>{item.pendingReviews} kết quả chờ review</p>}</td>
          <td className='p-3'><Button onClick={() => onOpen(item)} aria-label={`Mở lượt khám ${item.code}`}>Mở hồ sơ</Button></td>
        </tr>)}</tbody>
      </table>
    </div>}
  </section>
}

export default function DoctorDashboard({ onSessionExpired, onNavigate }) {
  const [revision, setRevision] = useState(0)
  const [state, setState] = useState({ loading: true })
  useEffect(() => {
    const controller = new AbortController()
    getDoctorDashboard(controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ data })
    }).catch(error => {
      if (controller.signal.aborted) return
      if (error.status === 401) onSessionExpired(error.message)
      else setState({ error: error.message })
    })
    return () => controller.abort()
  }, [revision, onSessionExpired])
  const refresh = () => { setState({ loading: true }); setRevision(value => value + 1) }
  const data = state.data
  const open = item => onNavigate('doctor-encounters', { id: item.id, date: item.date, section: item.pendingReviews > 0 ? 'orders' : undefined })
  return <section className='w-full min-w-0 space-y-5' aria-labelledby='doctor-dashboard-title'>
    <header className='flex flex-wrap items-end justify-between gap-4'>
      <div><p className='text-xs font-semibold text-suncare-700'>Bác sĩ · Công việc của tôi</p><h1 id='doctor-dashboard-title' className='mt-1 text-2xl font-bold'>Dashboard bác sĩ</h1><p className='mt-2 text-sm text-clinical-muted'>Lịch làm việc và các lượt khám thuộc phạm vi phụ trách.</p></div>
      <div className='flex flex-wrap items-center gap-3'>{data && <span className='text-sm text-clinical-leaf'>{date(data.today)}</span>}<Button onClick={refresh} disabled={state.loading}><FontAwesomeIcon icon={faRotateRight} aria-hidden='true' />Làm mới</Button></div>
    </header>
    {state.loading && <p role='status' className={panel}>Đang tải công việc của bác sĩ...</p>}
    {state.error && <Notification as='div' type='error' inline role='alert' className={panel}><p className='mb-3 text-clinical-danger'>{state.error}</p><Button onClick={refresh}>Thử lại</Button></Notification>}
    {data && <>
      <div className='grid grid-cols-1 gap-3 min-[375px]:grid-cols-2 xl:grid-cols-4'>
        {[
          ['Lịch khám hôm nay', data.todayCount, 'Mọi trạng thái trong ngày VN', faCalendarCheck],
          ['Chờ tiếp nhận', data.waitingCount, 'Đã đặt · chưa bắt đầu, mọi ngày', faUserClock],
          ['Đang khám', data.inProgressCount, 'Lượt đang thực hiện · mọi ngày', faClipboard],
          ['CLS chờ review', data.reviewCount, 'Kết quả đã phát hành hiện hành chưa review', faFlask],
        ].map(([label, count, description, icon], index) => <article key={label} className={panel}><div className='flex items-start justify-between gap-2'><h2 className='text-sm text-clinical-muted'>{label}</h2><FontAwesomeIcon icon={icon} aria-hidden='true' className='rounded-lg bg-suncare-100 p-2 text-suncare-700' /></div><p data-testid={`doctor-kpi-${index}`} className='my-2 text-3xl font-bold'>{count}</p><p className='text-xs text-clinical-muted'>{description}</p></article>)}
      </div>
      <div className='flex flex-wrap gap-x-8 gap-y-3 rounded-xl border border-clinical-border bg-white p-4 text-sm'>
        <p>Tổng lượt được giao: <strong data-testid='doctor-assigned'>{data.assignedCount}</strong> <span className='text-clinical-muted'>(mọi ngày, mọi trạng thái)</span></p>
        <p>Đang chờ CLS: <strong data-testid='doctor-waiting-cls'>{data.waitingClsCount}</strong></p>
        <p>Cần hoàn thiện: <strong data-testid='doctor-unfinished'>{data.unfinishedCount}</strong> <span className='text-clinical-muted'>(đang khám + chờ CLS)</span></p>
      </div>
      <div className='grid items-start gap-5 xl:grid-cols-[minmax(0,1.7fr)_minmax(0,1fr)]'>
        <div className='min-w-0 space-y-5'>
          <Visits title='Lịch khám hôm nay' items={data.todayVisits} onOpen={open}>Tối đa 8 lượt theo giờ bắt đầu ca. Xem đầy đủ tại Lịch khám / Khám bệnh.</Visits>
          <Visits title='Lượt khám cần hoàn thiện' items={data.pendingVisits} onOpen={open}>Mọi ngày · ưu tiên có kết quả chờ review, tối đa 8 lượt. Chưa đồng nghĩa đủ điều kiện hoàn tất.</Visits>
        </div>
        <aside className='min-w-0 space-y-5'>
          <section className={panel}><h2 className='text-lg font-bold'>Thao tác nhanh</h2><div className='mt-3 grid gap-2 sm:grid-cols-2 xl:grid-cols-1'>
            {[
              ['Lịch khám', 'Lịch phân công đã công bố', 'doctor-appointments', null],
              ['Hàng chờ khám', 'Chưa tiếp nhận hôm nay', 'doctor-encounters', { date: data.today, status: 'PLANNED' }],
              ['Khám bệnh', 'Lượt đang khám hôm nay', 'doctor-encounters', { date: data.today, status: 'IN_PROGRESS' }],
              ['Review CLS', 'Mở lượt có kết quả chờ review đầu tiên; nếu rỗng mở danh sách chờ CLS', 'doctor-encounters', data.pendingVisits.some(item => item.pendingReviews > 0) ? { id: data.pendingVisits[0].id, date: data.pendingVisits[0].date, section: 'orders' } : { date: data.today, status: 'WAITING_CLS' }],
              ['Hồ sơ khám', 'Danh sách lượt khám, có thể lọc ngày và trạng thái', 'doctor-encounters', { date: data.today, status: 'ALL' }],
            ].map(([label, description, target, entry]) => <button key={label} onClick={() => onNavigate(target, entry)} className='min-w-0 rounded-xl border border-clinical-border px-4 py-3 text-left hover:border-suncare-400 hover:bg-suncare-50 focus-visible:outline-2 focus-visible:outline-suncare-700'><span className='block font-semibold'>{label}</span><span className='mt-1 block text-xs text-clinical-muted'>{description}</span></button>)}
          </div></section>
          <section className={panel}><h2 className='text-lg font-bold'>Lịch làm việc sắp tới</h2><p className='mt-1 text-xs text-clinical-muted'>5 ca khám trực tiếp gần nhất chưa kết thúc, gồm ca đang diễn ra.</p>
            {data.upcomingShifts.length === 0 ? <p className='py-6 text-sm text-clinical-muted'>Chưa có ca đã công bố sắp tới.</p> : <ul className='mt-3 divide-y divide-clinical-border'>{data.upcomingShifts.map(shift => <li key={shift.id} className='py-3'><p className='text-sm font-semibold'>{date(shift.date)} · {time(shift.startsAt)}–{time(shift.endsAt)}</p><p className='mt-1 break-words border-l-2 border-suncare-400 pl-3 text-sm text-clinical-muted'>{shift.specialty || 'Khám trực tiếp'} · {shift.room || 'Chưa có phòng'}</p></li>)}</ul>}
            <Button className='mt-3' onClick={() => onNavigate('doctor-appointments')}>Xem lịch làm việc</Button>
          </section>
        </aside>
      </div>
      <p className='text-xs text-clinical-muted'>Số liệu tại lần tải gần nhất; chọn Làm mới để cập nhật. Dashboard không hiển thị chẩn đoán, ghi chú khám hoặc nội dung kết quả CLS.</p>
    </>}
  </section>
}
