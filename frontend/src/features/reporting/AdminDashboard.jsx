import Notification from '../../components/ui/Notification'
import { useEffect, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faUsers, faCalendarCheck, faCoins, faClock, faRotateRight } from '@fortawesome/free-solid-svg-icons'
import { getAdminDashboard } from '../../services/adminDashboardApi'

const panel = 'min-w-0 rounded-2xl border border-clinical-border bg-white p-4 shadow-sm sm:p-5'
const input = 'min-h-11 min-w-0 rounded-lg border border-clinical-border-strong bg-white px-3 text-sm'
const statuses = { PLANNED: 'Chờ khám', IN_PROGRESS: 'Đang khám', WAITING_CLS: 'Chờ CLS', COMPLETED: 'Hoàn tất', CANCELLED: 'Đã hủy', NO_SHOW: 'Vắng mặt' }
const tones = ['text-clinical-leaf', 'text-suncare-600', 'text-clinical-info', 'text-clinical-success', 'text-clinical-danger', 'text-clinical-muted']
const activityNames = { PAYMENT: 'Xác nhận thanh toán', ENCOUNTER: 'Tạo lượt khám', INVOICE: 'Phát hành hóa đơn' }
const integer = (value) => new Intl.NumberFormat('vi-VN').format(value)
const money = (value) => `${integer(BigInt(value))} đ`
const shortDate = (date) => `${date.slice(8, 10)}/${date.slice(5, 7)}`
const localDay = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Saigon', year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date())

function rangeDates(range, today) {
  const day = new Date(`${today}T12:00:00Z`)
  if (range === '7days') day.setUTCDate(day.getUTCDate() - 6)
  if (range === 'month') day.setUTCDate(1)
  if (range === 'quarter') { day.setUTCDate(1); day.setUTCMonth(Math.floor(day.getUTCMonth() / 3) * 3) }
  return { from: day.toISOString().slice(0, 10), to: today }
}

function TrendChart({ daily, mode }) {
  const maxMoney = daily.reduce((max, day) => BigInt(day.receivedAmount) > max ? BigInt(day.receivedAmount) : max, 1n)
  const maxVisits = Math.max(1, ...daily.map((day) => day.encounters))
  return <div className='overflow-x-auto pb-2' role='region' aria-label='Biểu đồ theo ngày, cuộn ngang để xem thêm' tabIndex={0}>
    <div className='flex h-56 items-end gap-3 border-b border-clinical-border pt-4' style={{ minWidth: Math.max(240, daily.length * 46) }}>
      {daily.map((day) => <div key={day.date} className='flex h-full min-w-8 flex-1 flex-col items-center justify-end gap-2'>
        <div className='flex h-full w-full items-end justify-center gap-1'>
          {mode !== 'visits' && <div className='w-3 rounded-t bg-suncare-300' style={{ height: `${Number(BigInt(day.receivedAmount) * 10000n / maxMoney) / 100}%` }} title={`${day.date}: ${money(day.receivedAmount)}`} />}
          {mode !== 'revenue' && <div className='w-3 rounded-t bg-clinical-leaf/70' style={{ height: `${day.encounters / maxVisits * 100}%` }} title={`${day.date}: ${integer(day.encounters)} lượt khám`} />}
        </div>
        <span className='whitespace-nowrap text-xs text-clinical-muted'>{shortDate(day.date)}</span>
      </div>)}
    </div>
  </div>
}

export default function AdminDashboard({ onSessionExpired }) {
  const [range, setRange] = useState('7days')
  const [query, setQuery] = useState(() => rangeDates('7days', localDay()))
  const [draft, setDraft] = useState(query)
  const [version, setVersion] = useState(0)
  const [result, setResult] = useState(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(true)
  const [mode, setMode] = useState('both')
  const [showValues, setShowValues] = useState(false)
  useEffect(() => {
    const controller = new AbortController()
    getAdminDashboard(query, controller.signal).then((data) => {
      if (!controller.signal.aborted) { setResult(data); setError(''); setBusy(false) }
    }).catch((failure) => {
      if (controller.signal.aborted) return
      if (failure.status === 401) onSessionExpired()
      setError(failure.message || 'Không kết nối được máy chủ. Hãy thử lại.')
      setBusy(false)
    })
    return () => controller.abort()
  }, [query, version, onSessionExpired])

  function refresh(next = query) { setBusy(true); setError(''); setResult(null); setQuery(next); setVersion((value) => value + 1) }
  function selectRange(value) {
    setRange(value)
    if (value !== 'custom') { const next = rangeDates(value, localDay()); setDraft(next); refresh(next) }
  }
  const data = !busy && !error ? result : null
  const cards = data ? [
    ['Tổng bệnh nhân', integer(data.totalPatients), 'Toàn bộ hồ sơ đã đăng ký', faUsers],
    ['Lượt khám trong kỳ', integer(data.periodEncounters), `Tổng ${integer(data.totalEncounters)} · Hôm nay ${integer(data.todayEncounters)}`, faCalendarCheck],
    ['Thực thu đã xác nhận', money(data.receivedAmount), 'Theo ngày nhận tiền · CASH và MoMo', faCoins],
    ['Còn phải thu', money(data.outstandingAmount), 'Số dư hiện tại của hóa đơn phát hành trong kỳ', faClock]
  ] : []
  const circumference = 2 * Math.PI * 54
  return <section aria-labelledby='admin-dashboard-title' className='space-y-5'>
    <div className='flex flex-wrap items-end justify-between gap-4'>
      <div><p className='text-xs font-bold uppercase tracking-wider text-suncare-700'>Tổng quan vận hành</p><h1 id='admin-dashboard-title' className='mt-1 text-3xl font-extrabold text-clinical-ink'>Dashboard quản trị</h1><p className='mt-2 text-sm text-clinical-muted'>Theo dõi hoạt động và tình hình phòng khám Suncare Clinic.</p></div>
      <div className='flex flex-wrap items-end gap-2'>
        <label className='grid gap-1 text-xs text-clinical-muted'>Khoảng thời gian<select className={input} value={range} onChange={(event) => selectRange(event.target.value)}><option value='today'>Hôm nay</option><option value='7days'>7 ngày gần đây</option><option value='month'>Tháng này</option><option value='quarter'>Quý này</option><option value='custom'>Tùy chọn</option></select></label>
        <button className={`${input} inline-flex items-center gap-2 font-semibold hover:bg-suncare-100 disabled:opacity-60`} disabled={busy} onClick={() => refresh()}><FontAwesomeIcon icon={faRotateRight} />Làm mới</button>
      </div>
    </div>
    {range === 'custom' && <form className='flex flex-wrap items-end gap-3' onSubmit={(event) => { event.preventDefault(); refresh({ ...draft }) }}>
      <label className='grid gap-1 text-sm'>Từ ngày<input className={input} type='date' required value={draft.from} onChange={(event) => setDraft({ ...draft, from: event.target.value })} /></label>
      <label className='grid gap-1 text-sm'>Đến ngày<input className={input} type='date' required min={draft.from} value={draft.to} onChange={(event) => setDraft({ ...draft, to: event.target.value })} /></label>
      <button className={`${input} bg-suncare-400 font-semibold`} type='submit'>Áp dụng</button><span className='text-xs text-clinical-muted'>Tối đa 93 ngày</span>
    </form>}
    {busy && <p role='status' className={panel}>Đang tải số liệu Dashboard...</p>}
    {error && <Notification as='div' type='error' inline role='alert' className={`${panel} text-clinical-danger`}><p>{error}</p><button className={`${input} mt-3 text-clinical-ink`} onClick={() => refresh()}>Thử lại</button></Notification>}
    {data && <>
      <p className='text-xs text-clinical-muted'>Kỳ thống kê: {shortDate(data.from)}/{data.from.slice(0, 4)} – {shortDate(data.to)}/{data.to.slice(0, 4)} · Ngày khám và giờ hiển thị theo Việt Nam.</p>
      <div className='grid grid-cols-1 gap-3 min-[375px]:grid-cols-2 xl:grid-cols-4'>
        {cards.map(([label, value, caption, icon], index) => <article key={label} className={panel}><div className='flex items-center justify-between gap-2'><h2 className='text-sm font-semibold text-clinical-muted'>{label}</h2><span className={`grid h-9 w-9 shrink-0 place-items-center rounded-xl ${index % 2 ? 'bg-clinical-leaf/10 text-clinical-leaf' : 'bg-suncare-100 text-suncare-700'}`}><FontAwesomeIcon icon={icon} /></span></div><p className='mt-3 break-words text-2xl font-extrabold tracking-tight' data-testid={`kpi-${index}`}>{value}</p><p className='mt-2 text-xs text-clinical-muted'>{caption}</p></article>)}
      </div>
      <div className='grid gap-4 xl:grid-cols-[1.65fr_1fr]'>
        <article className={panel}>
          <div className='flex flex-wrap justify-between gap-3'><div><h2 className='font-bold'>Doanh thu & lượt khám</h2><p className='mt-1 text-xs text-clinical-muted'>Thực thu theo ngày nhận tiền; lượt khám theo ngày được phân công.</p></div><div className='flex rounded-lg bg-clinical-canvas p-1' role='group' aria-label='Chọn chỉ số biểu đồ'>{[['both', 'Tổng quan'], ['revenue', 'Thực thu'], ['visits', 'Lượt khám']].map(([key, label]) => <button key={key} aria-pressed={mode === key} onClick={() => setMode(key)} className={`rounded-md px-2 py-2 text-xs ${mode === key ? 'bg-suncare-100 font-bold text-suncare-800' : 'text-clinical-muted'}`}>{label}</button>)}</div></div>
          <p className='mt-4 text-2xl font-bold'>{mode === 'visits' ? `${integer(data.periodEncounters)} lượt` : money(data.receivedAmount)}</p>
          {!data.periodEncounters && BigInt(data.receivedAmount) === 0n && <p role='status' className='mt-3 text-sm text-clinical-muted'>Chưa có lượt khám hoặc khoản thực thu trong kỳ.</p>}
          <TrendChart daily={data.daily} mode={mode} />
          <p className='mt-3 text-xs text-clinical-muted'><span className='mr-1 inline-block h-2 w-2 bg-suncare-300' />Thực thu (đ) · <span className='mr-1 inline-block h-2 w-2 bg-clinical-leaf' />Lượt khám · Hai chuỗi có thang tỷ lệ riêng.</p>
          <details className='mt-3 text-sm' open={showValues} onToggle={(event) => setShowValues(event.currentTarget.open)}><summary className='cursor-pointer text-suncare-700'>Xem số liệu từng ngày</summary><div className='mt-2 overflow-x-auto'><table className='w-full text-left text-xs'><caption className='sr-only'>Số liệu của biểu đồ theo ngày</caption><thead><tr><th className='p-2'>Ngày</th><th className='p-2'>Thực thu</th><th className='p-2'>Lượt khám</th></tr></thead><tbody>{data.daily.map((day) => <tr key={day.date} className='border-t border-clinical-border'><td className='p-2'>{day.date}</td><td className='p-2'>{money(day.receivedAmount)}</td><td className='p-2'>{integer(day.encounters)}</td></tr>)}</tbody></table></div></details>
        </article>
        <article className={panel}><h2 className='font-bold'>Trạng thái lượt khám</h2><p className='mt-1 text-xs text-clinical-muted'>Các lượt có ngày khám trong kỳ</p><div className='mt-5 flex flex-wrap items-center justify-center gap-5'>
          <div className='relative h-40 w-40 shrink-0'><svg viewBox='0 0 128 128' className='h-full w-full -rotate-90' aria-hidden='true'><circle cx='64' cy='64' r='54' fill='none' stroke='currentColor' strokeWidth='15' className='text-clinical-border' />{data.statuses.map((item, index) => {
            const length = data.periodEncounters ? item.count / data.periodEncounters * circumference : 0
            const position = data.periodEncounters ? data.statuses.slice(0, index).reduce((sum, entry) => sum + entry.count, 0) / data.periodEncounters * circumference : 0
            return <circle key={item.status} cx='64' cy='64' r='54' fill='none' stroke='currentColor' strokeWidth='15' className={tones[Math.max(0, Object.keys(statuses).indexOf(item.status))]} strokeDasharray={`${length} ${circumference}`} strokeDashoffset={-position} />
          })}</svg><div className='absolute inset-0 flex flex-col items-center justify-center'><strong className='text-3xl'>{integer(data.periodEncounters)}</strong><span className='text-xs text-clinical-muted'>lượt khám</span></div></div>
          <ul className='min-w-36 flex-1 space-y-3 text-sm'>{data.statuses.map((item) => <li key={item.status} className='flex justify-between gap-3'><span className={tones[Math.max(0, Object.keys(statuses).indexOf(item.status))]}>{statuses[item.status] || item.status}</span><strong>{integer(item.count)}</strong></li>)}{!data.statuses.length && <li className='text-clinical-muted'>Chưa có lượt khám trong kỳ.</li>}</ul>
        </div></article>
      </div>
      <div className='grid gap-4 xl:grid-cols-[1.3fr_1fr]'>
        <article className={panel}><h2 className='font-bold'>Thống kê theo khoa</h2><p className='mt-1 text-xs text-clinical-muted'>Lượt khám trực tiếp theo khoa của lịch hẹn</p><div className='mt-3 overflow-x-auto' role='region' aria-label='Bảng thống kê theo khoa' tabIndex={0}><table className='w-full min-w-[420px] text-left text-sm'><thead className='text-xs uppercase text-clinical-muted'><tr>{['Khoa', 'Lượt khám', 'Hoàn tất', 'Tỷ lệ hoàn tất'].map((label) => <th key={label} scope='col' className='px-2 py-3'>{label}</th>)}</tr></thead><tbody>{data.departments.map((department) => <tr key={department.code} className='border-t border-clinical-border'><th scope='row' className='px-2 py-3 font-semibold'>{department.name}<span className='block text-xs font-normal text-clinical-muted'>{department.code}</span></th><td className='p-2'>{integer(department.encounters)}</td><td className='p-2'>{integer(department.completed)}</td><td className='p-2'><progress max={department.encounters} value={department.completed} className='mr-2 h-2 w-16 accent-clinical-leaf' />{Math.round(department.completed / department.encounters * 100)}%</td></tr>)}</tbody></table></div>{!data.departments.length && <p className='py-5 text-sm text-clinical-muted'>Chưa có lượt khám theo khoa trong kỳ.</p>}</article>
        <article className={panel}><h2 className='font-bold'>Hoạt động gần đây</h2><p className='mt-1 text-xs text-clinical-muted'>8 hoạt động mới nhất trong kỳ · Không bao gồm nội dung bệnh án</p><ul className='mt-3 divide-y divide-clinical-border'>{data.activities.map((activity) => <li key={`${activity.type}-${activity.code}`} className='flex gap-3 py-3'><span className='grid h-8 w-8 shrink-0 place-items-center rounded-lg bg-suncare-100 text-suncare-700'><FontAwesomeIcon icon={activity.type === 'PAYMENT' ? faCoins : faCalendarCheck} /></span><div className='min-w-0 text-sm'><p>{activityNames[activity.type]} <strong className='break-all'>{activity.code}</strong></p><time className='text-xs text-clinical-muted' dateTime={activity.occurredAt}>{new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'short', timeStyle: 'short' }).format(new Date(activity.occurredAt))}</time></div></li>)}</ul>{!data.activities.length && <p className='py-5 text-sm text-clinical-muted'>Chưa có hoạt động phù hợp trong kỳ.</p>}</article>
      </div>
      <p className='rounded-xl border border-clinical-border bg-white p-3 text-xs leading-6 text-clinical-muted'>Thực thu là tổng Payment CONFIRMED, không phải doanh thu dịch vụ sau đối soát. Đã phân bổ từ các khoản thu trong kỳ: <strong>{money(data.allocatedAmount)}</strong>. Có thể bao gồm tiền chưa phân bổ; không trừ chứng từ chi lịch sử khỏi chỉ số thực thu. Khoản phải thu phản ánh số dư hiện tại, không phải số dư tại ngày kết thúc kỳ. Số liệu các khối có thể thay đổi khi đang có giao dịch.</p>
      <p className='text-center text-xs text-clinical-muted'>Cập nhật: {new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'short', timeStyle: 'medium' }).format(new Date(data.generatedAt))}</p>
    </>}
  </section>
}
