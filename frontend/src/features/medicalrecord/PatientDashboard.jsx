import Notification from '../../components/ui/Notification'
import { useEffect, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faCalendarCheck, faCheck, faFileMedical, faPrescription, faUser, faPlus, faRotateRight } from '@fortawesome/free-solid-svg-icons'
import { getPatientDashboard } from '../../services/patientDashboardApi'

const card = 'min-w-0 rounded-2xl border border-clinical-border bg-white p-4 shadow-sm sm:p-5'
const action = 'min-h-11 rounded-lg px-3 py-2 text-sm font-semibold text-suncare-700 hover:bg-suncare-100 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-suncare-700'
const dateTime = value => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value))
const day = value => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'medium' }).format(new Date(value))
const number = value => new Intl.NumberFormat('vi-VN').format(value)
const labels = { BOOKED: 'Đã đặt', COMPLETED: 'Hoàn tất', CANCELLED: 'Đã hủy', NO_SHOW: 'Vắng mặt' }

function Icon({ icon }) { return <span className='grid h-9 w-9 shrink-0 place-items-center rounded-xl bg-suncare-100 text-suncare-700'><FontAwesomeIcon icon={icon} /></span> }
function Empty({ children }) { return <p className='rounded-xl border border-dashed border-clinical-border p-5 text-sm text-clinical-muted'>{children}</p> }
function AppointmentCard({ item }) {
  return <article className='flex flex-wrap items-start justify-between gap-3 rounded-xl border border-clinical-border bg-clinical-canvas p-4'>
    <div className='flex min-w-0 flex-1 gap-3'><Icon icon={faCalendarCheck} /><div className='min-w-0 text-sm'>
      <h3 className='break-words font-bold'>{item.specialtyName}</h3>
      <p className='mt-1'>{dateTime(item.startsAt)} – {new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', timeStyle: 'short' }).format(new Date(item.endsAt))}</p>
      <p className='mt-1 text-clinical-muted'>Bác sĩ: {item.doctorName}</p><p className='text-clinical-muted'>Trực tiếp · {item.roomName}</p>
      <p className='mt-1 break-all text-xs text-clinical-muted'>{item.code}</p>
    </div></div>
    <span className='rounded-full border border-clinical-border bg-white px-3 py-1 text-xs font-semibold'>{labels[item.status] || item.status}</span>
  </article>
}

export default function PatientDashboard({ onSessionExpired, onNavigate, onOpenRecord }) {
  const [revision, setRevision] = useState(0)
  const [state, setState] = useState({ loading: true })
  useEffect(() => {
    const controller = new AbortController()
    getPatientDashboard(controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ data })
    }).catch(error => {
      if (controller.signal.aborted) return
      if (error.status === 401) onSessionExpired()
      setState({ error: error.message })
    })
    return () => controller.abort()
  }, [revision, onSessionExpired])
  function refresh() { setState({ loading: true }); setRevision(value => value + 1) }
  const data = state.data
  const quickLinks = [
    ['Tìm lịch khám', 'Chọn bác sĩ và thời gian', faPlus, 'onsite-search'],
    ['Lịch hẹn của tôi', 'Xem các buổi hẹn', faCalendarCheck, 'patient-appointments'],
    ['Lịch sử khám', 'Tra cứu hồ sơ EMR', faFileMedical, 'patient-medical-records'],
    ['Hồ sơ cá nhân', 'Xem và cập nhật thông tin', faUser, 'account']
  ]
  const stats = data ? [
    ['Lịch hẹn sắp tới', data.upcomingCount, 'Gồm ca hôm nay còn thời gian', faCalendarCheck],
    ['Lượt khám đã hoàn tất', data.completedCount, 'Được phép xem trong EMR', faCheck],
    ['Kết quả đã công bố', data.publishedResultCount, 'Bản công bố mới nhất mỗi chỉ định', faFileMedical],
    ['Đơn thuốc đã phát hành', data.issuedPrescriptionCount, 'Trong hồ sơ khám đã hoàn tất', faPrescription]
  ] : []
  return <section aria-labelledby='patient-dashboard-title' className='space-y-5'>
    <div className='flex flex-wrap items-end justify-between gap-4'>
      <div className='min-w-0'><p className='text-xs font-bold text-suncare-700'>BỆNH NHÂN · KHÔNG GIAN SỨC KHỎE CÁ NHÂN</p>
        <h1 id='patient-dashboard-title' className='mt-2 break-words text-2xl font-extrabold sm:text-3xl'>{data ? `Xin chào, ${data.patient.fullName}` : 'Trang chủ bệnh nhân'}</h1>
        <p className='mt-2 text-sm text-clinical-muted'>Quản lý lịch khám và theo dõi thông tin sức khỏe của bạn tại Suncare Clinic.</p>
        {data && <p className='mt-2 break-words text-xs text-clinical-muted' data-testid='patient-summary'>Mã bệnh nhân: {data.patient.code} · {({ MALE: 'Nam', FEMALE: 'Nữ', OTHER: 'Khác', UNKNOWN: 'Chưa ghi nhận giới tính' })[data.patient.sex] || 'Chưa ghi nhận giới tính'}{data.patient.birthDate ? ` · Sinh ngày ${day(`${data.patient.birthDate}T00:00:00+07:00`)}` : ''}</p>}
      </div>
      <div className='flex flex-wrap gap-2'><button className={`${action} flex items-center gap-2 border border-clinical-border-strong bg-white disabled:opacity-50`} disabled={state.loading} onClick={refresh}><FontAwesomeIcon icon={faRotateRight} />Làm mới</button><button className={`${action} bg-suncare-400 text-clinical-ink hover:bg-suncare-500`} onClick={() => onNavigate('onsite-search')}>＋ Đặt lịch khám</button></div>
    </div>
    {state.loading && <p role='status' className={card}>Đang tải thông tin cá nhân...</p>}
    {state.error && <Notification as='div' type='error' inline role='alert' className={`${card} text-clinical-danger`}><p>{state.error}</p><button className={`${action} mt-3 border border-clinical-border-strong`} onClick={refresh}>Thử lại</button></Notification>}
    {data && <>
      <div className='grid grid-cols-1 gap-3 min-[375px]:grid-cols-2 xl:grid-cols-4'>{stats.map(([label, count, caption, icon], index) => <article key={label} className={card}><div className='flex items-center justify-between gap-2'><h2 className='text-sm text-clinical-muted'>{label}</h2><Icon icon={icon} /></div><strong className='mt-3 block text-3xl' data-testid={`patient-kpi-${index}`}>{number(count)}</strong><p className='mt-1 text-xs text-clinical-muted'>{caption}</p></article>)}</div>
      <div className='grid items-start gap-4 xl:grid-cols-[1.55fr_1fr]'>
        <div className='space-y-4'>
          <section className={card}><div className='mb-4 flex flex-wrap items-center justify-between gap-2'><div><h2 className='font-bold'>Lịch khám sắp tới</h2><p className='mt-1 text-xs text-clinical-muted'>Tối đa 3 lịch chưa bắt đầu khám, ca chưa kết thúc</p></div><button className={action} onClick={() => onNavigate('patient-appointments')}>Tất cả lịch hẹn →</button></div><div className='space-y-3'>{data.upcoming.length ? data.upcoming.map(item => <AppointmentCard key={item.id} item={item} />) : <Empty>Chưa có lịch khám sắp tới. Bạn có thể tìm lịch phù hợp để đặt khám.</Empty>}</div></section>
          <section className={card}><div className='mb-4 flex flex-wrap items-center justify-between gap-2'><h2 className='font-bold'>Lịch hẹn đặt gần nhất</h2><button className={action} onClick={() => onNavigate('patient-appointments')}>Mở lịch hẹn</button></div>{data.latestAppointment ? <AppointmentCard item={data.latestAppointment} /> : <Empty>Bạn chưa có lịch hẹn trực tiếp.</Empty>}</section>
          <section className={card}><div className='mb-3 flex flex-wrap items-center justify-between gap-2'><div><h2 className='font-bold'>Lịch sử khám gần đây</h2><p className='mt-1 text-xs text-clinical-muted'>Các lượt khám đã hoàn tất và được phép công bố</p></div><button className={action} onClick={() => onNavigate('patient-medical-records')}>Xem tất cả →</button></div>
            {data.recentRecords.length ? <ul className='divide-y divide-clinical-border'>{data.recentRecords.map(record => <li key={record.encounterId} className='flex flex-wrap gap-3 py-3'><time className='text-xs font-semibold text-suncare-700' dateTime={record.completedAt}>{day(record.completedAt)}</time><div className='min-w-0 flex-1 border-l-2 border-suncare-300 pl-3'><h3 className='font-semibold'>{record.specialtyName}</h3><p className='text-xs text-clinical-muted'>{record.doctorName} · Hoàn tất</p>{record.primaryDiagnosis && <p className='mt-1 text-sm'>Chẩn đoán: {record.primaryDiagnosis}</p>}<button className={`${action} mt-1 break-all px-0 text-left`} onClick={() => onOpenRecord(record.encounterId, 'overview')}>Xem hồ sơ {record.encounterCode}</button></div></li>)}</ul> : <Empty>Chưa có lượt khám đã hoàn tất trong hồ sơ cá nhân.</Empty>}
          </section>
        </div>
        <div className='space-y-4'>
          <section className={card}><h2 className='mb-4 font-bold'>Truy cập nhanh</h2><div className='grid gap-3 sm:grid-cols-2 xl:grid-cols-1 2xl:grid-cols-2'>{quickLinks.map(([title, caption, icon, target]) => <button key={target} onClick={() => onNavigate(target)} className='flex min-w-0 items-center gap-3 rounded-xl border border-clinical-border p-3 text-left hover:border-suncare-400 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-suncare-700'><Icon icon={icon} /><span className='min-w-0'><strong className='block text-sm'>{title}</strong><span className='mt-1 block text-xs text-clinical-muted'>{caption}</span></span></button>)}</div></section>
          <section className={card}><div className='mb-4 flex flex-wrap items-center justify-between gap-2'><h2 className='font-bold'>Thông tin sức khỏe mới</h2><button className={action} onClick={() => onNavigate('patient-medical-records')}>Xem hồ sơ →</button></div>
            <p className='mb-3 text-xs text-clinical-muted'>Công bố gần nhất trong hồ sơ hoàn tất; không biểu thị trạng thái đã đọc.</p>
            {data.updates.length ? <ul className='space-y-3'>{data.updates.map((item, index) => <li key={`${item.type}-${item.encounterId}-${index}`} className='flex gap-3 rounded-xl border border-clinical-border p-3'><Icon icon={item.type === 'RESULT' ? faFileMedical : faPrescription} /><div className='min-w-0'><h3 className='text-sm font-semibold'>{item.type === 'RESULT' ? 'Kết quả CLS đã công bố' : 'Đơn thuốc đã phát hành'}</h3><p className='mt-1 break-words text-sm'>{item.title}</p><time className='text-xs text-clinical-muted' dateTime={item.publishedAt}>{dateTime(item.publishedAt)}</time><button className={`${action} block break-all px-0 text-left`} onClick={() => onOpenRecord(item.encounterId, item.type === 'RESULT' ? 'results' : 'rx')}>Xem trong hồ sơ {item.encounterCode}</button></div></li>)}</ul> : <Empty>Chưa có kết quả CLS hoặc đơn thuốc được công bố trong hồ sơ hoàn tất.</Empty>}
          </section>
        </div>
      </div>
      <p className='text-center text-xs text-clinical-muted'>Suncare Clinic · Cập nhật {dateTime(data.generatedAt)} · Giờ Việt Nam</p>
    </>}
  </section>
}
