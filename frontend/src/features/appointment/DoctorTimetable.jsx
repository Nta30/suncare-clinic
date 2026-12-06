import { useEffect, useState } from 'react'
import Button from '../../components/ui/Button'
import StaffTimetableCalendar from '../../components/scheduling/StaffTimetableCalendar'
import { time, dateLabel, addDays, currentWeek } from '../../utils/timetable'
import { getToken } from '../../services/accountApi'
import { getDoctorTimetable } from '../../services/appointmentScheduleApi'


export default function DoctorTimetable({ account, onSessionExpired }) {
  const [week, setWeek] = useState(currentWeek)
  const [reload, setReload] = useState(0)
  const [calendar, setCalendar] = useState({ loading: true, data: [] })
  const [selected, setSelected] = useState(null)

  useEffect(() => {
    let active = true
    const token = getToken()
    if (!token) { onSessionExpired(); return undefined }
    getDoctorTimetable(token, week, addDays(week, 6)).then((data) => {
      if (active) setCalendar({ data, loading: false })
    }).catch((error) => {
      if (!active) return
      if (error.status === 401) onSessionExpired(error.message)
      else setCalendar({ data: [], error: error.message })
    })
    return () => { active = false }
  }, [account.accountId, week, reload, onSessionExpired])

  function changeWeek(next) {
    if (next === week) { refresh(); return }
    setWeek(next)
    setSelected(null)
    setCalendar({ loading: true, data: [] })
  }
  function refresh() {
    setSelected(null)
    setCalendar({ loading: true, data: [] })
    setReload((value) => value + 1)
  }
  function openShift(shift) {
    setSelected(shift)
  }

  return <section className='w-full min-w-0 space-y-5 text-clinical-ink' aria-label='Lịch được giao'>
    <StaffTimetableCalendar week={week} onWeekChange={changeWeek} onRefresh={refresh}
      state={calendar} selectedId={selected?.assignmentId} onSelect={openShift}
      description='Chọn ca để xem thời gian và địa điểm khám trực tiếp.' />
    {selected && <section className='space-y-4 rounded-xl border border-clinical-border bg-white p-4 sm:p-6' aria-labelledby='shift-detail-title'>
      <div className='flex flex-wrap justify-between gap-3'><h2 id='shift-detail-title' className='text-lg font-bold'>{selected.shiftName} · {dateLabel(selected.workDate)} · {'Trực tiếp'}</h2><Button onClick={() => { setSelected(null) }}>Đóng chi tiết</Button></div>
      <dl className='grid gap-3 text-sm sm:grid-cols-2'>
        <div><dt className='text-clinical-muted'>Thời gian</dt><dd>{time(selected.startsAt)} – {time(selected.endsAt)}</dd></div>
        <div><dt className='text-clinical-muted'>Phòng</dt><dd>{[selected.roomCode, selected.roomName].filter(Boolean).join(' · ') || 'Chưa có phòng'}</dd></div>
        <div><dt className='text-clinical-muted'>Khoa</dt><dd>{selected.departmentName}</dd></div>
        <div><dt className='text-clinical-muted'>Chuyên khoa</dt><dd>{selected.specialtyName || 'Chưa cập nhật'}</dd></div>
      </dl>
    </section>}
  </section>
}
