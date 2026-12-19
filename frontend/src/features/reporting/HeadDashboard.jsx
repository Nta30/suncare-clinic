import Notification from '../../components/ui/Notification'
import { useEffect, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faCalendarCheck, faUsers, faRotateRight } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { getHeadDashboard } from '../../services/headDashboardApi'

const panel = 'min-w-0 rounded-2xl border border-clinical-border bg-white p-4 sm:p-5'
const time = value => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'short', timeStyle: 'short' }).format(new Date(value))
const date = value => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'short' }).format(new Date(`${value}T00:00:00+07:00`))
const statuses = { DRAFT: 'Nháp', PUBLISHED: 'Đã công bố', CANCELLED: 'Đã hủy', PENDING_PAYMENT: 'Chưa đủ tiền', READY: 'Sẵn sàng', QUEUED: 'Trong hàng đợi', ACCEPTED: 'Đã tiếp nhận', IN_PROGRESS: 'Đang thực hiện', COMPLETED: 'Hoàn thành' }

function Assignments({ title, items, onOpen }) {
  return <section className={panel}><h2 className='text-lg font-bold'>{title}</h2><p className='mt-1 text-xs text-clinical-muted'>Tối đa 20 phân công ACTIVE trong lịch đã công bố.</p>{!items.length ? <p className='py-6 text-sm text-clinical-muted'>Chưa có lịch trong khoảng này.</p> : <><p className='mt-2 text-xs text-clinical-muted sm:hidden'>Vuốt ngang để xem đầy đủ lịch và thao tác.</p><div className='mt-3 overflow-x-auto' role='region' tabIndex={0} aria-label={title}><table className='w-full min-w-[580px] text-left text-sm'><thead className='text-xs text-clinical-muted'><tr>{['Nhân sự', 'Phòng', 'Thời gian', 'Loại', 'Thao tác'].map(label => <th key={label} scope='col' className='p-2'>{label}</th>)}</tr></thead><tbody className='divide-y divide-clinical-border'>{items.map(item => <tr key={item.id}><td className='p-2 font-semibold'>{item.staffName}</td><td className='p-2'>{item.roomName}</td><td className='p-2 text-xs'>{time(item.startsAt)}<br />{time(item.endsAt)}</td><td className='p-2'>{item.mode === 'LAB' ? 'CLS' : 'Khám trực tiếp'}</td><td className='p-2'><Button aria-label={`Mở phân công ${item.id}`} onClick={() => onOpen(item.scheduleId)}>Mở lịch</Button></td></tr>)}</tbody></table></div></>}</section>
}

export default function HeadDashboard({ onSessionExpired, onNavigate }) {
  const [departmentId, setDepartmentId] = useState('')
  const [revision, setRevision] = useState(0)
  const [state, setState] = useState({ loading: true })
  useEffect(() => {
    const controller = new AbortController()
    getHeadDashboard(departmentId ? { departmentId } : {}, controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ data })
    }).catch(error => {
      if (controller.signal.aborted) return
      if (error.status === 401) onSessionExpired(error.message)
      else setState({ error: error.message })
    })
    return () => controller.abort()
  }, [departmentId, revision, onSessionExpired])
  function refresh() { setState({ loading: true }); setRevision(value => value + 1) }
  const data = state.data
  const current = data?.departments.find(d => d.id === data.departmentId)
  const open = (entry = {}) => onNavigate({ departmentId: data.departmentId, ...entry })
  return <section className='w-full min-w-0 space-y-5' aria-labelledby='head-dashboard-title'>
    <header className='flex flex-wrap items-end justify-between gap-4'><div><p className='text-xs font-semibold text-suncare-700'>Trưởng khoa · Điều phối hoạt động</p><h1 id='head-dashboard-title' className='mt-1 text-2xl font-bold'>Dashboard trưởng khoa</h1><p className='mt-2 text-sm text-clinical-muted'>Lịch, nhân sự và hoạt động thuộc khoa đang quản lý.</p></div><Button onClick={refresh} disabled={state.loading}><FontAwesomeIcon icon={faRotateRight} aria-hidden='true' />Làm mới</Button></header>
    {state.loading && <p className={panel} role='status'>Đang tải Dashboard trưởng khoa...</p>}
    {state.error && <Notification as='div' type='error' inline className={panel} role='alert'><p className='mb-3 text-clinical-danger'>{state.error}</p><div className='flex flex-wrap gap-2'><Button onClick={refresh}>Thử lại</Button><Button onClick={() => { setState({ loading: true }); setDepartmentId(''); setRevision(value => value + 1) }}>Chọn lại khoa</Button></div></Notification>}
    {data && <>
      <label className={`${panel} flex flex-wrap items-center gap-3 text-sm font-semibold`}>Khoa đang quản lý<select value={data.departmentId || ''} disabled={!data.departments.length} onChange={event => { setState({ loading: true }); setDepartmentId(event.target.value) }} className='min-h-11 min-w-0 rounded-lg border border-clinical-border-strong bg-white px-3'>{data.departments.length ? data.departments.map(d => <option key={d.id} value={d.id}>{d.name}</option>) : <option value=''>Chưa có nhiệm kỳ đang hiệu lực</option>}</select><span className='text-xs font-normal text-clinical-muted'>Hôm nay {date(data.today)}</span></label>
      {!current ? <p className={panel}>Bạn chưa có khoa thuộc nhiệm kỳ quản lý hiện tại. Liên hệ quản trị viên để kiểm tra phân công.</p> : <>
        <div className='grid gap-3 min-[375px]:grid-cols-2 xl:grid-cols-4'>{[
          ['Bác sĩ được phân công hôm nay', data.doctorsToday, faUsers],
          ['Tổng nhân sự được phân công hôm nay', data.staffToday, faUsers],
          ['Lượt khám hôm nay', data.visitsToday, faCalendarCheck],
          ['Đang xử lý hôm nay', data.processingToday, faCalendarCheck],
        ].map(([label, count, icon], index) => <article className={panel} key={label}><div className='flex items-start justify-between gap-2'><h2 className='text-sm text-clinical-muted'>{label}</h2><FontAwesomeIcon icon={icon} aria-hidden='true' className='rounded-lg bg-suncare-100 p-2 text-suncare-700' /></div><p className='mt-3 text-3xl font-bold' data-testid={`head-kpi-${index}`}>{count}</p></article>)}</div>
        <div className='flex flex-wrap gap-5 rounded-xl border border-clinical-border bg-white p-4 text-sm'><p>Tổng lượt khám mọi ngày: <strong data-testid='head-total'>{data.totalVisits}</strong></p><p>Chờ khám hôm nay: <strong>{data.waitingToday}</strong></p><p>Lịch nháp: <strong>{data.draftCount}</strong></p><p>Đã công bố: <strong>{data.publishedCount}</strong></p></div>
        <div className='grid items-start gap-5 xl:grid-cols-[minmax(0,1.7fr)_minmax(0,1fr)]'><div className='min-w-0 space-y-5'>
          <Assignments title='Lịch làm việc hôm nay' items={data.todayAssignments} onOpen={scheduleId => open({ scheduleId })} />
          <Assignments title='Lịch sắp tới trong 7 ngày' items={data.upcoming} onOpen={scheduleId => open({ scheduleId })} />
          <section className={panel}><h2 className='text-lg font-bold'>Lịch nháp và lịch sử các đợt</h2><p className='mt-1 text-xs text-clinical-muted'>Tối đa 8 đợt, ưu tiên nháp rồi đã công bố; số tổng tính mọi ngày.</p>{data.schedules.length ? <ul className='mt-3 divide-y divide-clinical-border'>{data.schedules.map(schedule => <li key={schedule.id} className='flex flex-wrap items-center justify-between gap-2 py-3 text-sm'><span>#{schedule.id} · {date(schedule.from)}–{date(schedule.to)} · {statuses[schedule.status]}</span><Button aria-label={`Mở đợt lịch ${schedule.id}`} onClick={() => open({ scheduleId: schedule.id })}>Xem đợt</Button></li>)}</ul> : <p className='py-6 text-sm text-clinical-muted'>Chưa có đợt lịch.</p>}</section>
        </div><aside className='min-w-0 space-y-5'>
          <section className={panel}><h2 className='text-lg font-bold'>Thao tác nhanh</h2><div className='mt-3 grid gap-2'>{[
            ['Lập lịch', { modal: 'CREATE' }], ['Phân công', {}], ['Nhân sự khoa', { view: 'staff' }], ['Lịch sử lịch', { modal: 'HISTORY' }],
          ].map(([label, entry]) => <button className='min-h-11 rounded-xl border border-clinical-border p-3 text-left font-semibold hover:bg-suncare-50 focus-visible:outline-2 focus-visible:outline-suncare-700' key={label} onClick={() => open(entry)}>{label}</button>)}</div><p className='mt-3 text-xs text-clinical-muted'>Nhân sự khoa mở chế độ xem theo nhân viên trong workspace phân lịch hiện có.</p></section>
          <section className={panel}><h2 className='text-lg font-bold'>Cần chú ý</h2><p className='mt-3 text-sm'>Phân công giao giờ trong hôm nay–30 ngày tới: <strong data-testid='head-conflicts'>{data.conflicts}</strong></p><p className='mt-2 text-sm'>Phân khoa đang hiệu lực kết thúc trong 30 ngày tới: <strong>{data.expiringMemberships}</strong></p>{current.validTo && <p className='mt-2 text-sm'>Nhiệm kỳ trưởng khoa kết thúc: {time(`${current.validTo}Z`)}</p>}<p className='mt-3 text-xs text-clinical-muted'>Giao giờ tính theo nhân viên, gồm lịch nháp cùng đợt và lịch đã công bố; không kiểm đầy phòng. Mở Phân công để xem và xử lý theo kiểm tra hiện có.</p></section>
          <section className={panel}><h2 className='text-lg font-bold'>Tình trạng CLS thuộc khoa</h2><p className='mt-1 text-xs text-clinical-muted'>{current.departmentType === 'LAB' ? 'Chỉ định do khoa thực hiện' : 'Chỉ định từ lượt khám thuộc khoa'} · mọi ngày.</p>{data.clinical.length ? <ul className='mt-3 divide-y divide-clinical-border'>{data.clinical.map(item => <li key={item.status} className='flex justify-between gap-3 py-2 text-sm'><span>{statuses[item.status] || item.status}</span><strong>{item.count}</strong></li>)}</ul> : <p className='py-6 text-sm text-clinical-muted'>Chưa có chỉ định CLS trong phạm vi khoa.</p>}</section>
        </aside></div>
        <p className='text-xs text-clinical-muted'>Đang xử lý gồm đang khám và chờ CLS, chưa hoàn tất. Chỉ thống kê hoạt động, không hiển thị bệnh án hoặc danh tính bệnh nhân. Dữ liệu tại lần tải gần nhất.</p>
      </>}
    </>}
  </section>
}
