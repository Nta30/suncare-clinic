import Notification from '../../components/ui/Notification'
import './schedulingWorkspace.css'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faChevronLeft, faChevronRight, faPlus, faRotateRight } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import Badge from '../../components/ui/Badge'
import * as api from '../../services/headScheduleApi'
import ScheduleDialog, { scheduleField as field } from './ScheduleDialog'
import { today, addDays, monday, dateLabel, statusLabel, interval, overlaps, peakStaff } from './scheduleWorkspaceUtils'

const empty = { departments: [], staff: [], rooms: [], specialties: [], shifts: [] }
const panel = 'rounded-xl border border-clinical-border bg-white'
const weekdays = ['Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy', 'Chủ nhật']

export default function DepartmentScheduleManagement({ onSessionExpired, initialEntry }) {
  const [base, setBase] = useState(empty)
  const [options, setOptions] = useState(empty)
  const [department, setDepartment] = useState(initialEntry?.departmentId ? String(initialEntry.departmentId) : '')
  const [catalog, setCatalog] = useState({ items: [], totalElements: 0 })
  const [page, setPage] = useState(0)
  const [filter, setFilter] = useState(initialEntry?.status || '')
  const [id, setId] = useState(initialEntry?.scheduleId ? String(initialEntry.scheduleId) : '')
  const [schedule, setSchedule] = useState(null)
  const [assignments, setAssignments] = useState([])
  const [history, setHistory] = useState([])
  const [constraints, setConstraints] = useState({ dependencies: [], canEditPeriod: false, canEditAssignments: false })
  const [availability, setAvailability] = useState([])
  const [week, setWeek] = useState(monday(today()))
  const [view, setView] = useState(initialEntry?.view || 'room')
  const [roomFilter, setRoomFilter] = useState('')
  const [search, setSearch] = useState('')
  const [cell, setCell] = useState(null)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const [success, setSuccess] = useState('')
  const [retryCommand, setRetryCommand] = useState(null)
  const [modal, setModal] = useState(initialEntry?.modal || null)
  const [confirmation, setConfirmation] = useState(null)
  const [form, setForm] = useState(() => initialEntry?.modal === 'CREATE' ? { departmentId: String(initialEntry.departmentId), periodStart: today(), periodEnd: addDays(today(), 6) } : {})
  const [staffId, setStaffId] = useState('')
  const [specialtyId, setSpecialtyId] = useState('')
  const [capacity, setCapacity] = useState('')
  const [edit, setEdit] = useState(null)
  const [reason, setReason] = useState('')
  const [selectedDays, setSelectedDays] = useState([])
  const pending = useRef(null)
  const listSequence = useRef(0)
  const detailSequence = useRef(0)
  const saving = useRef(false)
  const editable = constraints.canEditAssignments && !loading && !busy
  const draftEditable = constraints.canEditPeriod && !loading && !busy
  const lab = base.departments.find(d => String(d.id) === department)?.departmentType === 'LAB'
  const days = useMemo(() => Array.from({ length: 7 }, (_, n) => addDays(week, n)), [week])
  const fail = useCallback(failure => {
    setError(failure)
    if (failure.status === 401) onSessionExpired?.()
  }, [onSessionExpired])
  const invalidateDetail = useCallback(() => { ++detailSequence.current }, [])
  const loadList = useCallback(async () => {
    if (!department) return
    const sequence = ++listSequence.current
    const data = await api.pageHeadSchedules({ departmentId: department, page, size: 20, ...(filter ? { status: filter } : {}) })
    if (sequence !== listSequence.current) return
    setCatalog(data)
    if (!id && data.items.length) setWeek(monday(data.items[0].periodStart))
    setId(current => current || String(data.items[0]?.id || ''))
  }, [department, page, filter, id])
  const loadDetail = useCallback(async () => {
    const sequence = ++detailSequence.current
    if (!id) { setSchedule(null); setAssignments([]); setHistory([]); setConstraints({ dependencies: [] }); setAvailability([]); setLoading(false); return }
    setLoading(true)
    try {
      const current = await api.getHeadSchedule(id)
      const [allRows, opts, occupied, limits] = await Promise.all([
        api.getHeadScheduleAssignments(id, true),
        api.getHeadScheduleOptions(current.departmentId, current.periodStart, current.periodEnd),
        api.getHeadAvailability(id, week, addDays(week, 6)),
        api.getHeadConstraints(id),
      ])
      if (sequence !== detailSequence.current) return
      const rows = allRows.filter(a => a.status === 'ACTIVE')
      setSchedule(current); setAssignments(rows); setHistory(allRows.filter(a => a.status !== 'ACTIVE')); setConstraints(limits)
      const rooms = [...opts.rooms]
      const staff = [...opts.staff]
      const shifts = [...opts.shifts]
      for (const a of rows) {
        if (!rooms.some(r => r.id === a.roomId)) rooms.push({ id: a.roomId, code: a.roomCode, name: a.roomName, maxConcurrentStaff: null, historical: true })
        if (!staff.some(r => r.id === a.staffId)) staff.push({ id: a.staffId, code: a.staffCode, name: a.staffName, specialties: [], roles: [], historical: true })
        if (!shifts.some(r => r.id === a.shiftId)) shifts.push({ id: a.shiftId, code: a.shiftCode, name: a.shiftName, localStart: a.localStart, localEnd: a.localEnd, historical: true })
      }
      setOptions({ ...opts, rooms, staff, shifts }); setAvailability(occupied)
    } finally { if (sequence === detailSequence.current) setLoading(false) }
  }, [id, week])
  useEffect(() => {
    let active = true
    api.getHeadScheduleOptions().then(data => {
      if (active) { setBase(data); setDepartment(current => data.departments.some(d => String(d.id) === current) ? current : String(data.departments[0]?.id || '')); setLoading(false) }
    }).catch(failure => { if (active) { fail(failure); setLoading(false) } })
    return () => { active = false }
  }, [fail])
  useEffect(() => { let active = true; Promise.resolve().then(() => active && loadList()).catch(fail); return () => { active = false } }, [loadList, fail])
  useEffect(() => { let active = true; Promise.resolve().then(() => active && loadDetail()).catch(fail); return () => { active = false; invalidateDetail() } }, [loadDetail, fail, invalidateDetail])
  async function refresh() {
    setError(null)
    try { await Promise.all([loadList(), loadDetail()]) } catch (failure) { fail(failure) }
  }
  async function write(action, payload = {}, confirmed = false) {
    if (saving.current) return
    saving.current = true
    setBusy(true); setError(null); setSuccess(''); setRetryCommand(null)
    const signature = JSON.stringify([action, action === 'CREATE' ? null : id, payload, action === 'EDIT' ? reason : null, action === 'EDIT' ? edit?.id : null, confirmed])
    if (pending.current?.signature !== signature) pending.current = { signature, key: crypto.randomUUID(), version: schedule?.version }
    const command = { key: pending.current.key, version: pending.current.version }
    pending.current.retry = () => write(action, payload, confirmed)
    let committed = false
    try {
      let result
      const data = { ...payload, confirmNonFuture: confirmed }
      if (action === 'CREATE') result = await api.createHeadSchedule(data, command)
      if (action === 'UPDATE') result = await api.updateHeadSchedule(id, data, command)
      if (action === 'CANCEL') result = await api.cancelHeadSchedule(id, payload.reason, confirmed, command)
      if (action === 'ADD') result = await api.addHeadScheduleAssignment(id, data, command)
      if (action === 'EDIT') result = await api.editHeadScheduleAssignment(id, edit.id, { assignment: payload, reason, confirmNonFuture: confirmed }, command)
      if (action === 'REMOVE') result = await api.removeHeadScheduleAssignment(id, payload.assignmentId, payload.reason, confirmed, command)
      if (action === 'BATCH') result = await api.changeHeadAssignments(id, data, command)
      if (action === 'PUBLISH') result = await api.publishHeadSchedule(id, data, command)
      committed = true
      pending.current = null
      setModal(null); setConfirmation(null); setEdit(null); setReason('')
      setSuccess(({ CREATE: 'Đã tạo đợt nháp.', UPDATE: 'Đã sửa đợt nháp.', CANCEL: 'Đã bỏ đợt và giữ lịch sử.', ADD: 'Đã thêm phân công.', EDIT: 'Đã sửa phân công.', REMOVE: 'Đã gỡ phân công và giữ lịch sử.', BATCH: 'Đã lưu toàn bộ phân công hàng loạt.', PUBLISH: 'Đã công bố lịch.' })[action])
      if (action === 'CREATE') { setId(String(result.id)); setWeek(monday(result.periodStart)) }
      else await loadDetail()
      await loadList()
    } catch (failure) {
      if (failure.code === 'SCHEDULE_CONFIRMATION_REQUIRED') setConfirmation({ title: 'Xác nhận thời gian G2', message: failure.message, warnings: failure.details?.warnings, accept: () => write(action, payload, true) })
      else {
        if (committed) { failure.message = 'L\u1ec7nh \u0111\u00e3 l\u01b0u th\u00e0nh c\u00f4ng. T\u1ea3i l\u1ea1i d\u1eef li\u1ec7u tr\u01b0\u1edbc khi \u0111\u1ed5i ti\u1ebfp. ' + failure.message; failure.code = 'REFRESH_AFTER_COMMIT' }
        if (failure.status && failure.status < 500) pending.current = null
        if (!committed && (!failure.status || failure.status >= 500)) setRetryCommand(() => pending.current?.retry || null)
        fail(failure)
      }
    } finally { saving.current = false; setBusy(false) }
  }
  function openPeriod(mode) {
    setError(null); setReason('')
    setForm(mode === 'UPDATE' ? { departmentId: schedule.departmentId, periodStart: schedule.periodStart, periodEnd: schedule.periodEnd }
      : { departmentId: department, periodStart: today(), periodEnd: addDays(today(), 6) })
    setModal(mode)
  }
  function chooseCell(next) {
    setCell(next); setEdit(null); setReason(''); setStaffId(next.staffId ? String(next.staffId) : '')
    setSpecialtyId(''); setSelectedDays([next.day]); setError(null)
  }
  const shift = options.shifts.find(s => s.id === cell?.shiftId)
  const room = options.rooms.find(r => r.id === cell?.roomId)
  const selectedStaff = options.staff.find(s => s.id === Number(staffId))
  const [start, end] = cell && shift ? interval(cell.day, shift) : [0, 0]
  const occupants = cell ? assignments.filter(a => a.workDate === cell.day && a.shiftId === cell.shiftId && (view === 'room' ? a.roomId === cell.roomId : a.staffId === cell.staffId)) : []
  const roomPeak = room ? peakStaff(availability.filter(a => a.roomId === room.id), start, end) : 0
  const specialtyChoices = selectedStaff?.specialties.filter(s => options.specialties.some(o => o.id === s.id)) || []
  const resources = view === 'room' ? options.rooms.filter(r => !roomFilter || String(r.id) === roomFilter)
    : options.staff.filter(s => `${s.code} ${s.name}`.toLocaleLowerCase('vi').includes(search.toLocaleLowerCase('vi')))
  function assignmentBody(dayList = selectedDays) {
    return { staffId: Number(staffId), roomId: Number(cell.roomId), mode: lab ? 'LAB' : 'ONSITE',
      ...(!lab ? { specialtyId: Number(specialtyId), capacity: Number(capacity) } : {}), ...(schedule.status === 'PUBLISHED' ? { reason } : {}), workSlots: dayList.map(day => ({ workDate: day, shiftId: cell.shiftId })) }
  }
  function saveAssignment(event) {
    event.preventDefault()
    if (edit) write('EDIT', assignmentBody([cell.day]))
    else if (selectedDays.length > 1) write('BATCH', { operations: [{ operation: 'ADD', clientRef: 'calendar-add', assignment: assignmentBody(), reason: schedule.status === 'PUBLISHED' ? reason : undefined }] })
    else write('ADD', assignmentBody())
  }
  async function preview() {
    setBusy(true); setError(null)
    try {
      const result = await api.previewHeadSchedule(id, { version: schedule.version })
      setConfirmation({ title: 'Công bố lịch', message: 'Điều kiện công bố hiện hợp lệ. Máy chủ sẽ kiểm tra lại khi xác nhận.', warnings: result.warnings, accept: () => write('PUBLISH', {}, result.warnings.length > 0) })
    } catch (failure) { fail(failure) } finally { setBusy(false) }
  }
  const errorBox = error && <Notification as='div' type='error' inline role='alert' className='rounded-lg border border-clinical-danger bg-rose-50 p-3 text-sm text-clinical-danger'>
    <strong>{error.message}</strong>{Object.entries(error.fieldErrors || {}).map(([key, value]) => <p key={key}>{key}: {value}</p>)}
    {error.details?.conflicts?.slice(0, 5).map((c, n) => <p key={n}>Xung đột #{c.assignmentId || c.id || '—'} · {c.resourceCode || c.roomId || ''} · {c.startsAt || c.starts_at || ''} – {c.endsAt || c.ends_at || ''}</p>)}
    <p className='mt-1'>Giữ lại dữ liệu đã nhập. {error.code === 'NETWORK_ERROR' ? 'Thử lưu lại cùng nội dung để kiểm tra kết quả, không tạo lệnh mới.' : 'Sửa dữ liệu đang vướng hoặc tải lại trước khi thử lại.'}</p>
    {retryCommand && (!error.status || error.status >= 500) && <button type='button' disabled={busy} className='mr-3 mt-2 underline' onClick={retryCommand}>{'Th\u1eed l\u1ea1i l\u1ec7nh tr\u01b0\u1edbc'}</button>}
    <button type='button' disabled={busy} className='mt-2 underline' onClick={refresh}>Tải lại dữ liệu</button>
  </Notification>
  return <section aria-labelledby='schedule-title' className='schedule-workspace min-w-0 space-y-3 text-clinical-ink'>
    <header className='flex flex-wrap items-center justify-between gap-3'><div><p className='text-xs font-bold uppercase tracking-wider text-suncare-700'>Điều phối khoa / Lịch làm việc</p><h1 id='schedule-title' className='text-2xl font-bold'>Phân lịch làm việc</h1><p className='text-sm text-clinical-muted'>Lập lịch theo phòng, cân đối nhân sự và theo dõi lịch công bố.</p></div><div className='flex gap-2'><Button disabled={busy} onClick={() => setModal('HISTORY')}>Quản lý đợt lịch</Button><Button variant='primary' disabled={!department || busy} onClick={() => openPeriod('CREATE')}><FontAwesomeIcon icon={faPlus} /> Tạo đợt lịch</Button></div></header>
    {errorBox}{success && <Notification as='p' type='success' role='status' className='rounded-lg bg-emerald-50 p-3 text-sm text-clinical-success'>{success}</Notification>}
    <section className={panel} aria-label='Bộ lọc lịch'><div className='flex flex-wrap items-end gap-3 p-3'>
      <label className='text-xs font-semibold'>Khoa<select className={field} value={department} disabled={busy} onChange={e => { ++detailSequence.current; setDepartment(e.target.value); setId(''); setSchedule(null); setPage(0); setCell(null); setRoomFilter('') }}>{base.departments.map(d => <option key={d.id} value={d.id}>{d.name}</option>)}</select></label>
      <label className='min-w-0 flex-1 text-xs font-semibold'>Đợt lịch đang mở<select className={field} value={id} disabled={busy} onChange={e => { setId(e.target.value); setSchedule(null); setCell(null); const item = catalog.items.find(s => String(s.id) === e.target.value); if (item) setWeek(monday(item.periodStart)) }}><option value=''>Chọn đợt lịch</option>{schedule && !catalog.items.some(s => s.id === schedule.id) && <option value={schedule.id}>#{schedule.id} · {statusLabel[schedule.status]}</option>}{catalog.items.map(s => <option key={s.id} value={s.id}>#{s.id} · {s.periodStart} – {s.periodEnd} · {statusLabel[s.status]}</option>)}</select></label>
      <label className='text-xs font-semibold'>Lọc phòng<select className={field} value={roomFilter} disabled={view === 'staff'} onChange={e => setRoomFilter(e.target.value)}><option value=''>Tất cả phòng</option>{options.rooms.map(r => <option key={r.id} value={r.id}>{r.code}</option>)}</select></label>
      <div aria-label='Chế độ xem' className='flex gap-1'><Button variant={view === 'room' ? 'success' : 'outline'} aria-pressed={view === 'room'} onClick={() => { setView('room'); setCell(null) }}>Theo phòng</Button><Button variant={view === 'staff' ? 'success' : 'outline'} aria-pressed={view === 'staff'} onClick={() => { setView('staff'); setRoomFilter(''); setCell(null) }}>Theo nhân viên</Button></div><Button aria-label='Tải lại lịch' disabled={busy} onClick={refresh}><FontAwesomeIcon icon={faRotateRight} /></Button>
    </div><div className='flex flex-wrap items-center justify-between gap-2 border-t border-clinical-border p-3'><div className='flex items-center gap-2'><Badge tone={schedule?.status === 'PUBLISHED' ? 'success' : 'neutral'}>{statusLabel[schedule?.status] || 'Chưa chọn đợt'}</Badge>{schedule && <span className='text-xs text-clinical-muted'>#{schedule.id} · {schedule.periodStart} – {schedule.periodEnd}{schedule.periodEnd < today() ? ' · Đã kết thúc theo thời gian' : ''}</span>}</div><div className='flex gap-2'><Button disabled={!draftEditable} onClick={() => openPeriod('UPDATE')}>Sửa đợt</Button><Button variant='danger' disabled={!draftEditable} onClick={() => { setReason(''); setModal('CANCEL') }}>Bỏ đợt</Button><Button disabled={!draftEditable || !assignments.length} variant='success' onClick={preview}>✓ Công bố lịch</Button></div></div></section>
    {!base.departments.length && !loading && <p className={`${panel} p-5`}>Chưa có khoa thuộc nhiệm kỳ hiện tại. Nhờ quản trị viên kiểm tra quyền và phân công trưởng khoa.</p>}
    <div className='grid grid-cols-3 gap-3'>{[[assignments.length, 'Phân công trong đợt'], [new Set(assignments.map(a => a.staffId)).size, 'Nhân viên đã xếp'], [options.rooms.length, 'Phòng làm việc']].map(([number, label]) => <div key={label} className={`${panel} p-3`}><p className='text-xs text-clinical-muted'>{label}</p><strong className='text-xl'>{number}</strong></div>)}</div>
    <div className='schedule-body grid min-w-0 items-start gap-3 xl:grid-cols-[minmax(0,1fr)_310px]'><section className={`${panel} schedule-calendar min-w-0 overflow-hidden`} aria-label='Calendar phân lịch'>
      <div className='flex flex-wrap items-center justify-between gap-2 border-b border-clinical-border p-3'><div><h2 className='font-bold'>{dateLabel(week)} – {dateLabel(addDays(week, 6))}</h2><p className='text-xs text-clinical-muted'>Chọn ô để xem hoặc chỉnh sửa. Một phòng có thể có nhiều nhân viên trong cùng ca.</p></div><div className='flex gap-1'><Button aria-label='Tuần trước' disabled={busy} onClick={() => { setWeek(addDays(week, -7)); setCell(null) }}><FontAwesomeIcon icon={faChevronLeft} /></Button><Button onClick={() => { setWeek(monday(today())); setCell(null) }}>Tuần hiện tại</Button><Button aria-label='Tuần sau' disabled={busy} onClick={() => { setWeek(addDays(week, 7)); setCell(null) }}><FontAwesomeIcon icon={faChevronRight} /></Button></div></div>
      {view === 'staff' && <label className='block px-3 py-2 text-xs'>Tìm nhân viên<input className={field} value={search} onChange={e => setSearch(e.target.value)} placeholder='Tên hoặc mã nhân viên' /></label>}
      {loading ? <p role='status' className='p-8'>Đang tải lịch…</p> : !schedule ? <p className='p-8'>Chưa có đợt lịch. Chọn hoặc tạo đợt nháp để bắt đầu.</p> : !resources.length ? <p className='p-8'>Chưa có phòng/nhân viên phù hợp. Kiểm tra danh mục và phân khoa.</p> : <div className='schedule-scroll max-h-[62dvh] overflow-auto' tabIndex={0} aria-label='Vùng cuộn calendar'><table className='w-full min-w-[780px] table-fixed border-collapse text-xs'><thead className='sticky top-0 z-20 bg-suncare-50'><tr><th className='w-32 border-b border-clinical-border p-2 text-left'>{view === 'room' ? 'PHÒNG / CA' : 'NHÂN VIÊN / CA'}</th>{days.map((day, n) => <th key={day} className='border-b border-l border-clinical-border p-2'><span className='font-normal text-clinical-muted'>{weekdays[n]}</span><br />{dateLabel(day)}</th>)}</tr></thead><tbody>
        {resources.flatMap(resource => options.shifts.map(s => <tr key={`${resource.id}-${s.id}`}><th className='sticky left-0 z-10 border-b border-clinical-border bg-suncare-50 p-2 text-left'><b className='break-all'>{resource.code}</b><p className='font-normal'>{resource.name}</p><p className='mt-1 text-clinical-leaf'>{s.name} · {s.localStart.slice(0, 5)}–{s.localEnd.slice(0, 5)}</p></th>{days.map(day => {
          const [from, to] = interval(day, s)
          const rows = assignments.filter(a => (view === 'room' ? a.roomId : a.staffId) === resource.id && a.workDate === day && a.shiftId === s.id)
          const occupied = availability.filter(a => (view === 'room' ? a.roomId : a.staffId) === resource.id && overlaps(a, from, to))
          const peak = peakStaff(occupied, from, to)
          const limit = view === 'staff' ? 1 : null
          const outside = day < schedule.periodStart || day > schedule.periodEnd
          const selected = cell?.day === day && cell.shiftId === s.id && (view === 'room' ? cell.roomId : cell.staffId) === resource.id
          return <td key={day} className='border-b border-l border-clinical-border p-0 align-top'><button disabled={outside || busy} aria-label={`${resource.code} ${s.name} ${day}, ${peak} nhân viên đồng thời`} aria-pressed={selected} className={`flex min-h-24 w-full flex-col gap-1 p-1.5 text-left transition hover:bg-emerald-50 focus-visible:outline-2 focus-visible:outline-suncare-700 disabled:bg-slate-50 disabled:text-clinical-muted ${selected ? 'bg-suncare-100 ring-2 ring-inset ring-suncare-500' : ''}`} onClick={() => chooseCell({ day, shiftId: s.id, roomId: view === 'room' ? resource.id : options.rooms[0]?.id, staffId: view === 'staff' ? resource.id : null })}><span className={`self-end rounded px-1 font-semibold ${limit != null && peak >= limit ? 'bg-suncare-100 text-suncare-800' : 'bg-emerald-50 text-clinical-success'}`}>{peak} {view === 'room' ? 'nhân viên' : 'lịch'}</span>{rows.map(a => <span key={a.id} className='w-full truncate rounded border-l-2 border-clinical-leaf bg-emerald-50 p-1 text-clinical-success'>{view === 'room' ? a.staffName : `${a.roomCode} · ${a.specialtyName || 'LAB'}`}</span>)}{occupied.length > rows.length && <span className='text-clinical-warning'>Có lịch công bố khác</span>}{!rows.length && <span className='m-auto'>{outside ? 'Ngoài đợt' : editable ? '+ Thêm' : 'Xem lịch'}</span>}</button></td>
        })}</tr>))}</tbody></table></div>}
      <p className='p-3 text-xs text-clinical-muted'>Lịch nháp không giữ chỗ. Khi lưu/công bố, máy chủ kiểm lại trùng giờ nhân viên và điều kiện nghiệp vụ.</p>
    </section><aside className={`${panel} schedule-detail min-w-0 p-4 xl:sticky xl:top-3`} aria-label='Chi tiết ô lịch'>
      {!cell || !shift ? <><h2 className='font-bold'>Chi tiết ô lịch</h2><p className='mt-2 text-sm text-clinical-muted'>Chọn ô trên calendar để xem phân công và thao tác tại chỗ.</p></> : <>
        <div className='sticky top-0 z-10 bg-white pb-1'><h2 className='text-lg font-bold'>{view === 'room' ? room?.name : options.staff.find(s => s.id === cell.staffId)?.name}</h2><p className='text-xs text-clinical-muted'>{cell.day} · {shift.name} · {shift.localStart.slice(0, 5)}–{shift.localEnd.slice(0, 5)}</p>
        <div className='my-4 border-y border-clinical-border py-3'><p className='text-sm font-semibold'>{roomPeak} nhân viên đồng thời trong phòng</p><p className='text-xs text-clinical-muted'>Không giới hạn số nhân viên trong một phòng. Mỗi nhân viên vẫn phải không trùng giờ phân công.</p></div></div>
        {start <= Date.now() && <p className='mb-3 rounded bg-suncare-100 p-2 text-xs text-suncare-800'>Ca đã bắt đầu hoặc kết thúc. Vẫn được thao tác khi xác nhận G2; máy chủ kiểm đầy đủ điều kiện.</p>}
        {schedule?.status !== 'DRAFT' && <p className='mb-3 rounded bg-suncare-50 p-2 text-sm'>{schedule?.status === 'PUBLISHED' ? 'Lịch đã công bố. Điều chỉnh cần lý do; chỉ đổi phân công chưa có dữ liệu phụ thuộc. Bản cũ được giữ trong lịch sử.' : 'Đợt đã bỏ, chỉ xem lịch sử.'}</p>}
        <h3 className='text-sm font-bold'>Đã phân công · {occupants.length}</h3>{occupants.map(a => <div key={a.id} className='my-2 rounded-lg border border-clinical-border p-2 text-sm'><b>{a.staffName}</b><p className='text-xs text-clinical-muted'>{a.localStart.slice(0, 5)}–{a.localEnd.slice(0, 5)} · {a.roomCode} · {a.specialtyName || 'LAB'}{a.capacity != null ? ` · ${a.capacity} bệnh nhân/ca` : ''}</p><div className='mt-2 flex gap-2'>{constraints.dependencies.some(d => d.assignmentId === a.id) && <p className='text-xs text-clinical-danger'>Khóa: {constraints.dependencies.find(d => d.assignmentId === a.id).dependencyType}. Giữ nguyên phân công, không chuyển bệnh nhân/queue.</p>}<button disabled={!editable || constraints.dependencies.some(d => d.assignmentId === a.id)} className='rounded border border-clinical-border px-2 py-1 disabled:opacity-40' onClick={() => { setEdit(a); setCell(c => ({ ...c, roomId: a.roomId })); setStaffId(String(a.staffId)); setSpecialtyId(String(a.specialtyId || '')); setCapacity(String(a.capacity || '')); setReason(''); setSelectedDays([cell.day]) }}>Sửa / thay nhân viên</button><button disabled={!editable || constraints.dependencies.some(d => d.assignmentId === a.id)} className='text-clinical-danger disabled:opacity-40' onClick={() => { setForm({ assignmentId: a.id }); setReason(''); setModal('REMOVE') }}>Gỡ</button></div></div>)}
        <form className='mt-4 space-y-3' onSubmit={saveAssignment}><h3 className='font-bold'>{edit ? `Sửa phân công #${edit.id}` : 'Thêm nhân viên'}</h3>
          {edit && <div className='grid grid-cols-2 gap-2'><label className='text-xs'>Ngày phân công<input required type='date' min={schedule.periodStart} max={schedule.periodEnd} className={field} value={cell.day} onChange={e => { setCell(c => ({ ...c, day: e.target.value })); setSelectedDays([e.target.value]) }} /></label><label className='text-xs'>Ca làm việc<select required aria-label='Ca làm việc' className={field} value={cell.shiftId} onChange={e => setCell(c => ({ ...c, shiftId: Number(e.target.value) }))}>{options.shifts.map(s => <option key={s.id} value={s.id} disabled={s.historical}>{s.name}</option>)}</select></label></div>}
          <label className='block text-xs'>Phòng<select required className={field} disabled={!editable} aria-label='Phòng' value={cell.roomId || ''} onChange={e => setCell(c => ({ ...c, roomId: Number(e.target.value) }))}>{options.rooms.map(r => <option key={r.id} value={r.id}>{r.code}</option>)}</select></label>
          <label className='block text-xs'>Nhân viên<select required className={field} disabled={!editable} aria-label='Nhân viên' value={staffId} onChange={e => { setStaffId(e.target.value); setSpecialtyId('') }}><option value=''>Chọn nhân viên</option>{options.staff.map(s => <option key={s.id} value={s.id}>{s.name} · {s.code}{availability.some(a => a.staffId === s.id && a.assignmentId !== edit?.id && overlaps(a, start, end)) ? ' · Có lịch giao giờ' : ''}</option>)}</select></label>
          {!lab && <><label className='block text-xs'>Chuyên khoa<select required className={field} disabled={!editable} aria-label='Chuyên khoa' value={specialtyId} onChange={e => setSpecialtyId(e.target.value)}><option value=''>Chọn chuyên khoa</option>{specialtyChoices.map(s => <option key={s.id} value={s.id}>{s.name}</option>)}</select></label><label className='block text-xs'>Sức chứa bệnh nhân / ca<input required type='number' min='1' step='1' className={field} disabled={!editable} value={capacity} onChange={e => setCapacity(e.target.value)} /></label></>}
          {!edit && <fieldset disabled={!editable}><legend className='text-xs font-semibold'>Phân công hàng loạt — chọn ngày trong tuần</legend><div className='mt-2 flex flex-wrap gap-2'>{days.filter(day => day >= schedule.periodStart && day <= schedule.periodEnd).map(day => <label key={day} className='flex min-h-9 items-center gap-1 text-xs'><input type='checkbox' checked={selectedDays.includes(day)} onChange={e => setSelectedDays(current => e.target.checked ? [...current, day].sort() : current.filter(d => d !== day))} />{dateLabel(day)}</label>)}</div><p className='mt-1 text-xs text-clinical-muted'>Một ngày lỗi → toàn bộ yêu cầu không được lưu.</p></fieldset>}
          {(edit || schedule?.status === 'PUBLISHED') && <label className='block text-xs'>Lý do chỉnh sửa<input required maxLength={500} className={field} value={reason} onChange={e => setReason(e.target.value)} /></label>}<Button type='submit' variant='primary' disabled={!editable || !selectedDays.length}>{busy ? 'Đang lưu…' : edit ? 'Lưu chỉnh sửa' : `Thêm ${selectedDays.length} phân công`}</Button>{edit && <button type='button' className='ml-2 text-sm underline' onClick={() => setEdit(null)}>Thôi sửa</button>}
        </form>
      </>}
    </aside></div>
    {history.length > 0 && <details className={`${panel} p-3 text-sm`}><summary className='cursor-pointer font-semibold'>Lịch sử phân công ({history.length})</summary><div className='mt-2 max-h-48 overflow-auto'>{history.map(a => <p key={a.id} className='border-t border-clinical-border py-2'>#{a.id} · {a.staffName} · {a.roomCode} · {a.workDate} {a.localStart}–{a.localEnd} · Đã bỏ · {a.cancelReason}{a.replacesAssignmentId ? ` · Kế tiếp #${a.replacesAssignmentId}` : ''}</p>)}</div></details>}
    {modal && <ScheduleDialog title={({ CREATE: 'Tạo đợt lịch', UPDATE: 'Sửa đợt nháp', CANCEL: 'Bỏ đợt nháp', REMOVE: 'Gỡ phân công', HISTORY: 'Quản lý đợt lịch' })[modal]} busy={busy} onClose={() => { setModal(null); setError(null) }}>{errorBox}
      {['CREATE', 'UPDATE'].includes(modal) && <form className='space-y-4' onSubmit={e => { e.preventDefault(); write(modal, { ...form, departmentId: Number(form.departmentId) }) }}><label className='block text-sm'>Khoa<select required className={field} value={form.departmentId} onChange={e => setForm(f => ({ ...f, departmentId: e.target.value }))}>{base.departments.map(d => <option key={d.id} value={d.id}>{d.name}</option>)}</select></label><div className='grid grid-cols-2 gap-3'>{[['periodStart', 'Ngày bắt đầu'], ['periodEnd', 'Ngày kết thúc']].map(([key, label]) => <label key={key} className='text-sm'>{label}<input required type='date' className={field} value={form[key]} onChange={e => setForm(f => ({ ...f, [key]: e.target.value }))} /></label>)}</div><p className='text-xs text-clinical-muted'>Cho phép lịch quá khứ/hiện tại/tương lai. Nhiệm kỳ và phân khoa vẫn phải phủ ngày.</p><Button type='submit' variant='primary' disabled={busy}>Lưu đợt nháp</Button></form>}
      {['CANCEL', 'REMOVE'].includes(modal) && <form className='space-y-3' onSubmit={e => { e.preventDefault(); write(modal, { ...form, reason }) }}><p className='text-sm'>Thao tác giữ lịch sử; không xóa dữ liệu nghiệp vụ phụ thuộc.</p><label className='block text-sm'>Lý do<input required maxLength={500} className={field} value={reason} onChange={e => setReason(e.target.value)} /></label><Button type='submit' variant='danger' disabled={busy}>Xác nhận {modal === 'CANCEL' ? 'bỏ đợt' : 'gỡ phân công'}</Button></form>}
      {modal === 'HISTORY' && <div className='space-y-3'><label className='block text-sm'>Trạng thái<select className={field} value={filter} onChange={e => { setFilter(e.target.value); setPage(0) }}><option value=''>Tất cả</option>{Object.entries(statusLabel).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select></label>{catalog.items.map(s => <button key={s.id} className='block w-full rounded-lg border border-clinical-border p-3 text-left hover:bg-suncare-50' onClick={() => { setId(String(s.id)); setWeek(monday(s.periodStart)); setCell(null); setModal(null) }}>#{s.id} · {s.periodStart} – {s.periodEnd}<br /><span className='text-xs'>{statusLabel[s.status]} · {s.assignmentCount} phân công</span></button>)}{!catalog.items.length && <p>Không có đợt phù hợp.</p>}<div className='flex items-center justify-between'><Button disabled={!page} onClick={() => setPage(p => p - 1)}>Trang trước</Button><span className='text-xs'>Trang {page + 1} · {catalog.totalElements} đợt</span><Button disabled={(page + 1) * 20 >= catalog.totalElements} onClick={() => setPage(p => p + 1)}>Trang sau</Button></div></div>}
    </ScheduleDialog>}
    {confirmation && <ScheduleDialog title={confirmation.title} busy={busy} onClose={() => setConfirmation(null)}><p className='text-sm'>{confirmation.message}</p>{confirmation.warnings?.length > 0 && <div className='my-3 rounded-lg bg-suncare-100 p-3 text-sm text-suncare-800'><b>Cảnh báo G2: có lịch quá khứ hoặc ca đã bắt đầu/kết thúc.</b>{confirmation.warnings.slice(0, 6).map((w, n) => <p key={n}>{typeof w === 'string' ? w : `${w.workDate || ''} · ${w.startsAt || ''} – ${w.endsAt || ''}`}</p>)}<p>Xác nhận không bỏ qua quyền, nhiệm kỳ, xung đột hoặc dữ liệu phụ thuộc.</p></div>}<div className='mt-4 flex justify-end gap-2'><Button disabled={busy} onClick={() => setConfirmation(null)}>Quay lại</Button><Button variant='primary' disabled={busy} onClick={confirmation.accept}>Xác nhận thực hiện</Button></div></ScheduleDialog>}
  </section>
}
