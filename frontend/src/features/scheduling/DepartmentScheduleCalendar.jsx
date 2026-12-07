import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faChevronLeft, faChevronRight } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { addDays, dateLabel, interval, monday, overlaps, peakStaff, today } from './scheduleWorkspaceUtils'

const weekdays = ['Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy', 'Chủ nhật']
const fullDate = (date) => date.split('-').reverse().join('/')

export default function DepartmentScheduleCalendar({
  view, week, days, resources, shifts, assignments, availability, schedule,
  cell, busy, loading, editable, search, onSearch, onWeekChange, onSelect,
}) {
  return <section className='schedule-calendar rounded-xl border border-clinical-border bg-white' aria-labelledby='schedule-calendar-title'>
    <header className='schedule-calendar-heading'>
      <div className='min-w-0'>
        <h2 id='schedule-calendar-title' className='text-lg font-bold'>Thời khóa biểu</h2>
        <p className='mt-1 text-sm font-semibold text-clinical-ink'>{fullDate(week)} – {fullDate(addDays(week, 6))}</p>
      </div>
      <div className='schedule-week-controls' aria-label='Chọn tuần'>
        <Button aria-label='Tuần trước' disabled={busy} onClick={() => onWeekChange(addDays(week, -7))}><FontAwesomeIcon icon={faChevronLeft} /></Button>
        <Button disabled={busy} onClick={() => onWeekChange(monday(today()))}>Tuần hiện tại</Button>
        <Button aria-label='Tuần sau' disabled={busy} onClick={() => onWeekChange(addDays(week, 7))}><FontAwesomeIcon icon={faChevronRight} /></Button>
      </div>
    </header>
    <div className='schedule-calendar-help'>
      <p>Chọn một ô để xem đầy đủ phân công và chỉnh sửa ở phần chi tiết.</p>
      <p className='font-semibold'>Cuộn dọc để xem các phòng và ca.</p>
    </div>
    {view === 'staff' && <label className='schedule-staff-search'>Tìm nhân viên
      <input value={search} onChange={(event) => onSearch(event.target.value)} placeholder='Tên hoặc mã nhân viên' />
    </label>}
    {loading ? <p role='status' className='p-6'>Đang tải lịch…</p>
      : !schedule ? <p className='p-6'>Chưa có đợt lịch. Chọn hoặc tạo đợt nháp để bắt đầu.</p>
        : !resources.length ? <p className='p-6'>Chưa có phòng/nhân viên phù hợp. Kiểm tra danh mục và phân khoa.</p>
          : <div className='schedule-scroll' tabIndex={0} role='region' aria-label='Thời khóa biểu, có thể cuộn dọc'>
            <table className='schedule-table'>
              <caption className='sr-only'>Phân công theo {view === 'room' ? 'phòng' : 'nhân viên'} và ca từ {fullDate(week)} đến {fullDate(addDays(week, 6))}</caption>
              <colgroup><col className='schedule-resource-column' />{days.map((day) => <col key={day} />)}</colgroup>
              <thead><tr>
                <th scope='col' className='schedule-table-corner'>{view === 'room' ? 'PHÒNG / CA' : 'NHÂN VIÊN / CA'}</th>
                {days.map((day, index) => <th scope='col' key={day} className={day === today() ? 'schedule-today' : ''}>
                  <span className='schedule-weekday'>{weekdays[index]}</span>
                  <span className='schedule-day-number'>{dateLabel(day)}</span>
                </th>)}
              </tr></thead>
              <tbody>{resources.flatMap((resource) => shifts.map((shift) => <tr key={`${resource.id}-${shift.id}`}>
                <th scope='row' className='schedule-resource'>
                  <span className='schedule-resource-name'>{resource.name}</span>
                  <span className='schedule-resource-code'>{resource.code}</span>
                  <span className='schedule-resource-shift'>{shift.name}</span>
                  <span className='schedule-resource-time'>{shift.localStart.slice(0, 5)} – {shift.localEnd.slice(0, 5)}</span>
                </th>
                {days.map((day) => {
                  const [from, to] = interval(day, shift)
                  const rows = assignments.filter((assignment) => (view === 'room' ? assignment.roomId : assignment.staffId) === resource.id && assignment.workDate === day && assignment.shiftId === shift.id)
                  const occupied = availability.filter((assignment) => (view === 'room' ? assignment.roomId : assignment.staffId) === resource.id && overlaps(assignment, from, to))
                  const peak = peakStaff(occupied, from, to)
                  const outside = day < schedule.periodStart || day > schedule.periodEnd
                  const selected = cell?.day === day && cell.shiftId === shift.id && (view === 'room' ? cell.roomId : cell.staffId) === resource.id
                  return <td key={day} data-day-label={`${weekdays[days.indexOf(day)]} · ${dateLabel(day)}`} className={outside ? 'schedule-outside' : ''}>
                    <button type='button' disabled={outside || busy} aria-pressed={selected}
                      aria-label={`${resource.name}, ${resource.code}, ${shift.name}, ${fullDate(day)}, ${rows.length} phân công, ${peak} ${view === 'room' ? 'nhân viên đồng thời' : 'lịch đồng thời'}`}
                      className={`schedule-cell ${selected ? 'schedule-cell-selected' : ''}`}
                      onClick={() => onSelect({ day, shiftId: shift.id, roomId: view === 'room' ? resource.id : null, staffId: view === 'staff' ? resource.id : null })}>
                      <span className={`schedule-cell-count ${view === 'staff' && peak >= 1 ? 'schedule-cell-occupied' : ''}`}>{peak} {view === 'room' ? 'nhân viên' : 'lịch'}</span>
                      {rows.slice(0, 3).map((assignment) => <span key={assignment.id} className={`schedule-assignment ${schedule.status === 'DRAFT' ? 'schedule-assignment-draft' : ''}`}>
                        <span className='schedule-assignment-name'>{view === 'room' ? assignment.staffName : assignment.roomCode}</span>
                        <span className='schedule-assignment-specialty'>{assignment.specialtyName || 'LAB'}</span>
                      </span>)}
                      {rows.length > 3 && <span className='schedule-more-assignments'>+{rows.length - 3} phân công · Chọn để xem</span>}
                      {occupied.length > rows.length && <span className='schedule-other-published'>Có lịch công bố khác</span>}
                      {!rows.length && <span className='schedule-empty-cell'>{outside ? 'Ngoài đợt' : editable ? '+ Thêm phân công' : 'Chọn để xem'}</span>}
                    </button>
                  </td>
                })}
              </tr>))}</tbody>
            </table>
          </div>}
    <footer className='schedule-calendar-footer'>Lịch nháp không giữ chỗ. Máy chủ kiểm tra lại trùng giờ nhân viên và các điều kiện khi lưu hoặc công bố.</footer>
  </section>
}
