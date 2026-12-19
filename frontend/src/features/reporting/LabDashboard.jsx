import Notification from '../../components/ui/Notification'
import { useEffect, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faFlask, faUserCheck, faClock, faClipboardCheck, faRotateRight } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { getLabDashboard } from '../../services/labDashboardApi'

const panel = 'min-w-0 rounded-2xl border border-clinical-border bg-white p-4 sm:p-5'
const orderLabels = { READY: 'Chờ tiếp nhận', QUEUED: 'Đã tự xếp hàng', ACCEPTED: 'Đã tiếp nhận', IN_PROGRESS: 'Đang thực hiện', COMPLETED: 'Hoàn thành' }
const resultLabels = { DRAFT: 'Nháp', CONFIRMED: 'Đã xác nhận · chờ phát hành', PUBLISHED: 'Đã phát hành' }
const time = value => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', hour: '2-digit', minute: '2-digit' }).format(new Date(value))
const date = value => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'medium' }).format(new Date(`${value}T00:00:00+07:00`))

function Orders({ title, items, onOpen, description }) {
  return <section className={panel}><h2 className='text-lg font-bold'>{title}</h2><p className='mt-1 text-xs text-clinical-muted'>{description}</p>
    {items.length === 0 ? <p className='py-7 text-sm text-clinical-muted'>Không có chỉ định trong danh sách này.</p> : <>
      <p className='mt-2 text-xs text-clinical-muted sm:hidden'>Vuốt ngang để xem đầy đủ và mở chỉ định.</p>
      <div className='mt-3 overflow-x-auto' role='region' tabIndex={0} aria-label={`Bảng ${title}`}><table className='w-full min-w-[640px] text-left text-sm'>
        <thead className='border-b border-clinical-border text-xs text-clinical-muted'><tr>{['Bệnh nhân', 'Dịch vụ / phòng', 'Chỉ định', 'Kết quả', 'Thao tác'].map(label => <th key={label} scope='col' className='p-3'>{label}</th>)}</tr></thead>
        <tbody className='divide-y divide-clinical-border'>{items.map(item => <tr key={item.id}>
          <td className='p-3'><p className='font-semibold'>{item.patientName}</p><p className='mt-1 text-xs text-clinical-muted'>{item.patientCode}</p></td>
          <td className='p-3'><p>{item.serviceName}</p><p className='mt-1 text-xs text-clinical-muted'>{item.roomName}</p></td>
          <td className='p-3'><p>{orderLabels[item.orderStatus]} <span className='text-xs text-clinical-muted'>({item.orderStatus})</span></p><p className='mt-1 text-xs text-clinical-muted'>{item.code}</p></td>
          <td className='p-3 text-xs'>{item.resultStatus ? `${resultLabels[item.resultStatus] || item.resultStatus} (${item.resultStatus})` : 'Chưa có kết quả'}</td>
          <td className='p-3'><Button aria-label={`Mở chỉ định ${item.code}`} onClick={() => onOpen(item)}>Mở</Button></td>
        </tr>)}</tbody>
      </table></div>
    </>}
  </section>
}

export default function LabDashboard({ onSessionExpired, onNavigate }) {
  const [revision, setRevision] = useState(0)
  const [state, setState] = useState({ loading: true })
  useEffect(() => {
    const controller = new AbortController()
    getLabDashboard(controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ data })
    }).catch(error => {
      if (controller.signal.aborted) return
      if (error.status === 401) onSessionExpired(error.message)
      else setState({ error: error.message })
    })
    return () => controller.abort()
  }, [revision, onSessionExpired])
  function refresh() { setState({ loading: true }); setRevision(value => value + 1) }
  const data = state.data
  const firstResult = data?.work.find(item => item.orderStatus === 'IN_PROGRESS')
  const open = item => onNavigate('lab-workspace', { id: item.id, roomId: item.roomId, result: item.orderStatus === 'IN_PROGRESS' })
  return <section className='w-full min-w-0 space-y-5' aria-labelledby='lab-dashboard-title'>
    <header className='flex flex-wrap items-end justify-between gap-4'><div><p className='text-xs font-semibold text-suncare-700'>Cận lâm sàng · Công việc của tôi</p><h1 id='lab-dashboard-title' className='mt-1 text-2xl font-bold'>Dashboard cận lâm sàng</h1><p className='mt-2 text-sm text-clinical-muted'>Theo dõi ca trực, chỉ định và tiến độ kết quả trong phạm vi phụ trách.</p></div><Button onClick={refresh} disabled={state.loading}><FontAwesomeIcon icon={faRotateRight} aria-hidden='true' />Làm mới</Button></header>
    {state.loading && <p className={panel} role='status'>Đang tải Dashboard LAB...</p>}
    {state.error && <Notification as='div' type='error' inline className={panel} role='alert'><p className='mb-3 text-clinical-danger'>{state.error}</p><Button onClick={refresh}>Thử lại</Button></Notification>}
    {data && <>
      <div className='grid gap-3 min-[375px]:grid-cols-2 xl:grid-cols-4'>{[
        ['Chờ tiếp nhận', data.readyCount, 'Đủ điều kiện tại phòng đang trực', faClock],
        ['Bệnh nhân đã tiếp nhận', data.acceptedPatientsToday, 'Bạn tiếp nhận hôm nay · không đếm trùng bệnh nhân', faUserCheck],
        ['Đang thực hiện', data.inProgressCount, 'Chỉ định do bạn tiếp nhận, mọi ngày', faFlask],
        ['Kết quả cần hoàn thiện', data.pendingResultCount, 'Đang thực hiện · chưa có, nháp hoặc chờ phát hành', faClipboardCheck],
      ].map(([label, count, description, icon], index) => <article key={label} className={panel}><div className='flex items-start justify-between gap-2'><h2 className='text-sm text-clinical-muted'>{label}</h2><FontAwesomeIcon icon={icon} aria-hidden='true' className='rounded-lg bg-suncare-100 p-2 text-suncare-700' /></div><p className='my-2 text-3xl font-bold' data-testid={`lab-kpi-${index}`}>{count}</p><p className='text-xs text-clinical-muted'>{description}</p></article>)}</div>
      <div className='flex flex-wrap gap-5 rounded-xl border border-clinical-border bg-white p-4 text-sm'><p>Đã tiếp nhận, chưa bắt đầu: <strong data-testid='lab-accepted'>{data.acceptedCount}</strong></p><p>Kết quả hoàn thành hôm nay: <strong data-testid='lab-completed'>{data.completedToday}</strong> <span className='text-clinical-muted'>(chỉ định COMPLETED, kết quả đã phát hành)</span></p></div>
      <div className='grid items-start gap-5 xl:grid-cols-[minmax(0,1.7fr)_minmax(0,1fr)]'><div className='min-w-0 space-y-5'>
        <Orders title='Chỉ định đủ điều kiện chờ tiếp nhận' items={data.ready} onOpen={open} description='Tối đa 8 chỉ định READY đã trả đủ toàn lượt khám, còn hạn, đúng phòng/dịch vụ và ca đang trực. Mở để kiểm tra, xác nhận bệnh nhân có mặt.' />
        <Orders title='Công việc đang phụ trách' items={data.work} onOpen={open} description='Tối đa 8 chỉ định ACCEPTED / IN_PROGRESS do bạn tiếp nhận. Trạng thái kết quả được trình bày riêng; xác nhận kết quả chưa đồng nghĩa đã phát hành.' />
      </div><aside className='min-w-0 space-y-5'>
        <section className={panel}><h2 className='text-lg font-bold'>Ca trực và phòng hôm nay</h2><p className='mt-1 text-xs text-clinical-muted'>{date(data.today)} · ngày Việt Nam</p>
          {data.shifts.length === 0 ? <p className='py-6 text-sm text-clinical-muted'>Hôm nay chưa có ca trực hợp lệ được công bố.</p> : <ul className='mt-3 divide-y divide-clinical-border'>{data.shifts.map(shift => <li key={shift.id} className='py-3'><p className='font-semibold'>{shift.roomName}</p><p className='mt-1 text-sm text-clinical-muted'>{shift.departmentName} · {time(shift.startsAt)}–{time(shift.endsAt)}</p></li>)}</ul>}
        </section>
        <section className={panel}><h2 className='text-lg font-bold'>Thao tác nhanh</h2><div className='mt-3 grid gap-2'>{[
          ['Tiếp nhận', 'lab-workspace', { status: 'READY' }],
          ['Hàng đợi', 'lab-workspace', { status: 'ACCEPTED' }],
          ['Đang thực hiện', 'lab-workspace', { status: 'IN_PROGRESS' }],
          ['Quản lý kết quả', 'lab-workspace', firstResult ? { id: firstResult.id, roomId: firstResult.roomId, result: true } : { status: 'IN_PROGRESS' }],
          ['Lịch trực', 'lab-timetable', null],
        ].map(([label, target, entry]) => <button key={label} onClick={() => onNavigate(target, entry)} className='min-h-11 rounded-xl border border-clinical-border px-4 py-3 text-left font-semibold hover:border-suncare-400 hover:bg-suncare-50 focus-visible:outline-2 focus-visible:outline-suncare-700'>{label}</button>)}</div></section>
        <section className={panel}><h2 className='text-lg font-bold'>Lưu ý thực hiện</h2><p className='mt-2 text-sm text-clinical-muted'>Công việc do bạn đã tiếp nhận vẫn có thể xem ngoài ca. Quyền thao tác, thanh toán, thời hạn và trạng thái được kiểm tra lại tại màn nghiệp vụ. Dữ liệu tại lần tải gần nhất; chọn Làm mới để cập nhật.</p></section>
      </aside></div>
    </>}
  </section>
}
