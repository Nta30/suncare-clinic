import { useCallback, useEffect, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faArrowLeft, faCalendarDay, faClock, faRotateRight, faStethoscope, faVideo } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import MomoCheckoutDialog from '../billing/MomoCheckoutDialog'
import { getToken } from '../../services/accountApi'
import { getOnsiteAppointmentOptions } from '../../services/onsiteAppointmentApi'
import { createOnlineHold, findOnlineSlots, getOnlineHoldStatus, openOnlineMomo, reconcileOnlineHold, scanOnlineDemo } from '../../services/onlineAppointmentApi'
import { onlineBookingStorageKey, readOnlineBooking } from './onlineBookingSession'
import OnlineBookingStatus from './OnlineBookingStatus'

const vietnamZone = 'Asia/Saigon'
const clock = new Intl.DateTimeFormat('vi-VN', { timeZone: vietnamZone, hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })
const dateField = new Intl.DateTimeFormat('sv-SE', { timeZone: vietnamZone, dateStyle: 'short' })
const displayDate = new Intl.DateTimeFormat('vi-VN', { timeZone: vietnamZone, dateStyle: 'short' })
const currency = new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND' })
const money = (amount) => currency.format(BigInt(amount))
const timeRange = (slot) => `${clock.format(new Date(slot.startsAt))} – ${clock.format(new Date(slot.endsAt))}`
const card = 'min-w-0 rounded-2xl border border-clinical-border bg-white p-4 shadow-sm sm:p-5'
const input = 'mt-2 block min-h-11 w-full min-w-0 rounded-lg border border-clinical-border-strong bg-white px-3 text-sm disabled:opacity-60'

function SlotChoices({ slots, auto, selected, onSelect, disabled }) {
  const groups = new Map()
  for (const slot of slots) {
    const key = auto ? slot.startsAt : slot.doctorId
    if (!groups.has(key)) groups.set(key, [])
    groups.get(key).push(slot)
  }
  if (auto) {
    const times = [...groups.values()].sort((first, second) =>
      Date.parse(first[0].startsAt) - Date.parse(second[0].startsAt))
    return <div className='flex flex-wrap gap-2'>{times.map((group) => {
      const slot = group[0]
      const current = selected?.startsAt === slot.startsAt
      return <Button key={slot.startsAt} variant={current ? 'primary' : 'outline'} aria-pressed={current}
        disabled={disabled} onClick={() => onSelect(slot)}>{timeRange(slot)}</Button>
    })}</div>
  }
  return <div className='space-y-3'>{[...groups.values()].map((group) => {
    const first = group[0]
    return <article key={first.doctorId} className={card} aria-label={first.doctorName}>
      <div className='mb-4 flex flex-wrap items-start gap-3'>
        <span className='grid size-11 shrink-0 place-items-center rounded-full bg-suncare-100 text-suncare-800'>
          <FontAwesomeIcon icon={faStethoscope} aria-hidden='true' />
        </span>
        <div className='min-w-0 flex-1'>
          <h3 className='break-words text-lg font-bold'>{first.doctorName}</h3>
          <p className='break-words text-sm text-clinical-muted'>{first.specialtyName} · {first.departmentName}</p>
        </div>
        <span className='rounded-lg bg-clinical-leaf-soft px-2.5 py-1 text-sm font-semibold text-clinical-success'>
          {group.length} giờ còn trống
        </span>
      </div>
      <div className='flex flex-wrap gap-2'>{group.map((slot) => {
        const current = selected?.slotId === slot.slotId
        return <Button key={slot.slotId} variant={current ? 'primary' : 'outline'} aria-pressed={current}
          disabled={disabled} onClick={() => onSelect(slot)}>{timeRange(slot)}</Button>
      })}</div>
    </article>
  })}</div>
}

export default function OnlineAppointmentBooking({ accountId, onBack, onAppointments, onSessionExpired }) {
  const today = dateField.format(new Date())
  const storageKey = onlineBookingStorageKey(accountId)
  const [recovery, setRecovery] = useState(() => readOnlineBooking(accountId))
  const [restoringHold, setRestoringHold] = useState(() => recovery?.hold?.code ?? null)
  const [filters, setFilters] = useState(() => ({
    specialtyId: recovery?.command.booking.specialtyId ?? '', date: recovery?.command.booking.date ?? dateField.format(new Date()),
    shiftId: recovery?.command.booking.shiftId ?? '',
  }))
  const [catalog, setCatalog] = useState({ loading: true })
  const [catalogRetry, setCatalogRetry] = useState(0)
  const [search, setSearch] = useState(null)
  const [auto, setAuto] = useState(() => Boolean(recovery?.command.booking.startsAt))
  const [selected, setSelected] = useState(() => recovery?.selected ?? null)
  const [bookingBusy, setBookingBusy] = useState(false)
  const [bookingError, setBookingError] = useState('')
  const [checkout, setCheckout] = useState(null)
  const [paymentOpen, setPaymentOpen] = useState(false)
  const [expiredCode, setExpiredCode] = useState(null)
  const [status, setStatus] = useState(null)
  const [statusBusy, setStatusBusy] = useState(false)
  const [statusError, setStatusError] = useState('')
  const [lookupCode, setLookupCode] = useState('')
  const busy = useRef(false)
  const mounted = useRef(true)
  const searchGeneration = useRef(0)
  const hold = recovery?.hold
  const currentStatus = hold && status?.holdCode === hold.code ? status : null
  const holdStatus = currentStatus?.holdStatus ?? hold?.status
  const expired = Boolean(hold && (holdStatus === 'EXPIRED' || (holdStatus === 'ACTIVE' && expiredCode === hold.code)))
  const canPay = !restoringHold && !expired && (!hold || (holdStatus === 'ACTIVE' && !['SUCCEEDED', 'FAILED'].includes(currentStatus?.paymentStatus)))
  const holdCode = hold?.code
  const holdExpiresAt = hold?.expiresAt

  const clearRecovery = useCallback((code) => {
    sessionStorage.removeItem(storageKey)
    setRecovery(null)
    setCheckout(null)
    setPaymentOpen(false)
    setSelected(null)
    setSearch(null)
    setBookingError('')
    setStatusError('')
    setLookupCode(code || '')
  }, [storageKey])

  useEffect(() => {
    if (!restoringHold) return
    let current = true
    getOnlineHoldStatus(restoringHold).then((saved) => {
      if (!current) return
      setStatus(saved)
      if (saved.appointment?.status === 'CANCELLED') clearRecovery(restoringHold)
    }).catch((failure) => {
      if (!current) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else setStatusError(failure.message)
    }).finally(() => {
      if (current) setRestoringHold(null)
    })
    return () => { current = false }
  }, [restoringHold, clearRecovery, onSessionExpired])

  useEffect(() => {
    if (!holdCode || holdStatus !== 'ACTIVE') return
    const timeout = window.setTimeout(() => setExpiredCode(holdCode), Math.max(0, Date.parse(holdExpiresAt) - Date.now()))
    return () => window.clearTimeout(timeout)
  }, [holdCode, holdExpiresAt, holdStatus])

  useEffect(() => {
    mounted.current = true
    return () => { mounted.current = false; searchGeneration.current += 1 }
  }, [])

  useEffect(() => {
    let current = true
    getOnsiteAppointmentOptions(getToken()).then((data) => {
      if (current) setCatalog({ data })
    }).catch((failure) => {
      if (!current) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else setCatalog({ error: failure.message })
    })
    return () => { current = false }
  }, [catalogRetry, onSessionExpired])

  function changeFilter(event) {
    const { name, value } = event.target
    searchGeneration.current += 1
    setFilters((previous) => ({ ...previous, [name]: value }))
    setSelected(null)
    setSearch(null)
    setBookingError('')
  }

  async function loadSlots(event) {
    event?.preventDefault()
    if (recovery || busy.current || !filters.specialtyId || !filters.shiftId || !filters.date) return
    const generation = ++searchGeneration.current
    setSelected(null)
    setBookingError('')
    setSearch({ loading: true })
    try {
      const slots = await findOnlineSlots(filters)
      if (mounted.current && generation === searchGeneration.current) setSearch({ slots })
    } catch (failure) {
      if (!mounted.current || generation !== searchGeneration.current) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else setSearch({ error: failure.message })
    }
  }

  function saveRecovery(value) {
    sessionStorage.setItem(storageKey, JSON.stringify(value))
    if (mounted.current) setRecovery(value)
  }

  async function startPayment() {
    if (busy.current || !canPay || (!recovery && !selected)) return
    if (checkout) {
      setPaymentOpen(true)
      return
    }
    busy.current = true
    setBookingBusy(true)
    setBookingError('')
    let currentHold = hold
    try {
      const command = recovery?.command || {
        key: crypto.randomUUID(),
        booking: {
          specialtyId: Number(filters.specialtyId), date: filters.date, shiftId: Number(filters.shiftId),
          ...(auto ? { startsAt: selected.startsAt } : { slotId: selected.slotId }),
        },
      }
      if (!currentHold) {
        if (!recovery) saveRecovery({ command, selected })
        currentHold = await createOnlineHold(command.booking, command.key)
        const chosen = search?.slots?.find((slot) => slot.slotId === currentHold.slotId)
        saveRecovery({ command, selected, hold: currentHold, doctorName: chosen?.doctorName, roomName: chosen?.roomName })
      }
      if (!mounted.current || currentHold.status !== 'ACTIVE' || Date.parse(currentHold.expiresAt) <= Date.now()) return
      const result = await openOnlineMomo(currentHold.code)
      if (mounted.current) {
        if (result.requestKey?.startsWith('DEMO-')) {
          const scanUrl = new URL('/', window.location.origin)
          scanUrl.hash = `demo-scan=${result.requestKey}`
          setCheckout({ ...result, demo: true, scanUrl: scanUrl.href, qrCodeData: scanUrl.href })
        } else {
          setCheckout(result)
        }
        setPaymentOpen(true)
      }
    } catch (failure) {
      if (!mounted.current) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else {
        if (!currentHold && [400, 403, 404, 409, 422].includes(failure.status)) {
          sessionStorage.removeItem(storageKey)
          setRecovery(null)
          setSelected(null)
          if (failure.status === 409) setSearch(null)
        }
        setBookingError(failure.message)
      }
    } finally {
      busy.current = false
      if (mounted.current) setBookingBusy(false)
    }
  }

  const demoHoldCode = checkout?.scanUrl && holdStatus === 'ACTIVE' ? hold?.code : null
  useEffect(() => {
    if (!demoHoldCode || !paymentOpen) return
    let active = true
    let timer
    async function refresh() {
      try {
        const saved = await getOnlineHoldStatus(demoHoldCode)
        if (!active) return
        if (saved.holdStatus !== 'ACTIVE') {
          setStatus(saved)
          if (saved.paymentStatus !== 'SUCCEEDED') setPaymentOpen(false)
          return
        }
      } catch {
        // The manual status check remains available if polling fails.
      }
      if (active) timer = window.setTimeout(refresh, 2000)
    }
    timer = window.setTimeout(refresh, 2000)
    return () => { active = false; window.clearTimeout(timer) }
  }, [demoHoldCode, paymentOpen])

  async function checkStatus(event) {
    event?.preventDefault()
    const code = hold?.code ?? lookupCode.trim()
    if (!code || busy.current) return
    busy.current = true
    setStatusBusy(true)
    setStatusError('')
    if (!hold) setStatus(null)
    try {
      const saved = await getOnlineHoldStatus(code)
      if (!mounted.current) return
      setStatus(saved)
      if (hold && saved.appointment?.status === 'CANCELLED') clearRecovery(code)
      if (['CREATED', 'PENDING', 'EXPIRED'].includes(saved.paymentStatus)) {
        const updated = await reconcileOnlineHold(code)
        if (mounted.current) setStatus(updated)
      }
    } catch (failure) {
      if (!mounted.current) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else setStatusError(failure.message)
    } finally {
      busy.current = false
      if (mounted.current) setStatusBusy(false)
    }
  }

  async function confirmDemoPayment() {
    const requestKey = checkout?.requestKey
    const code = hold?.code
    if (!requestKey || !code || busy.current) return
    busy.current = true
    setStatusBusy(true)
    setStatusError('')
    try {
      await scanOnlineDemo(requestKey)
      const saved = await getOnlineHoldStatus(code)
      if (!mounted.current) return
      setStatus(saved)
    } catch (failure) {
      if (!mounted.current) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else setStatusError(failure.message)
    } finally {
      busy.current = false
      if (mounted.current) setStatusBusy(false)
    }
  }

  function findAnotherTime() {
    clearRecovery(hold?.code)
  }

  const selectable = search?.slots ?? []
  const comparable = selected && auto ? selectable.filter((slot) => slot.startsAt === selected.startsAt) : []
  const fees = [...new Set(comparable.map((slot) => slot.amount))].sort((first, second) =>
    BigInt(first) < BigInt(second) ? -1 : BigInt(first) > BigInt(second) ? 1 : 0)
  const displayedFee = selected && (fees.length > 1
    ? `${money(fees[0])} – ${money(fees.at(-1))}` : money(selected.amount))
  const checkoutDetails = hold && checkout && { ...checkout, expiresAt: hold.expiresAt, amount: hold.amount }
  const paymentSucceeded = currentStatus?.paymentStatus === 'SUCCEEDED'
    || (holdStatus === 'CONFIRMED' && Boolean(currentStatus?.appointment))
  const successDescription = currentStatus?.appointment?.code
    ? `Đã xác nhận lịch hẹn · ${currentStatus.appointment.code}`
    : 'Hệ thống đã ghi nhận giao dịch thanh toán.'

  return <section className='min-w-0 space-y-5' aria-labelledby='online-booking-title'>
    <header className='flex flex-wrap items-start justify-between gap-4 rounded-2xl border border-clinical-border bg-clinical-leaf-soft p-5 sm:p-6'>
      <div>
        <h1 id='online-booking-title' className='text-2xl font-bold sm:text-3xl'>Chọn lịch khám online</h1>
        <p className='mt-2 max-w-xl text-sm leading-relaxed text-clinical-ink'>Chọn giờ phù hợp và thanh toán MoMo trong 5 phút giữ chỗ. Bạn có thể theo dõi kết quả ngay tại đây.</p>
      </div>
      <Button variant='outline' onClick={onBack}><FontAwesomeIcon icon={faArrowLeft} aria-hidden='true' />Khám trực tiếp</Button>
    </header>
    <ol aria-label='Các bước đặt lịch' className='grid grid-cols-3 gap-2'>
      {['Chọn giờ khám', 'Thanh toán', 'Xác nhận lịch'].map((label, index) => {
        const current = status?.appointment && status.appointment.status !== 'CANCELLED' ? 2 : recovery ? 1 : 0
        return <li key={label} aria-current={index === current ? 'step' : undefined}
          className={`flex flex-col items-center gap-1 rounded-xl border p-2 text-center text-xs font-semibold sm:flex-row sm:justify-center sm:gap-2 sm:text-sm ${index === current ? 'border-suncare-400 bg-suncare-100 text-suncare-900' : 'border-clinical-border bg-white text-clinical-muted'}`}>
          <span className='grid size-6 shrink-0 place-items-center rounded-full bg-white' aria-hidden='true'>{index + 1}</span>{label}
        </li>
      })}
    </ol>
    <div className='grid gap-5 xl:grid-cols-[minmax(0,1.6fr)_minmax(0,1fr)] xl:items-start'>
      <div className='min-w-0 space-y-4'>
        <form onSubmit={loadSlots} className={card} aria-label='Tìm giờ khám online'>
          <h2 className='mb-4 text-lg font-bold'>Tìm giờ còn trống</h2>
          {catalog.loading && <p role='status'>Đang tải bộ lọc…</p>}
          {catalog.error && <div className='space-y-2'>
            <p role='alert' className='text-sm text-clinical-danger'>{catalog.error}</p>
            <Button variant='outline' onClick={() => { setCatalog({ loading: true }); setCatalogRetry((count) => count + 1) }}>Thử tải bộ lọc</Button>
          </div>}
          {catalog.data && <fieldset disabled={Boolean(recovery) || bookingBusy} className='min-w-0 space-y-4'>
            <div className='grid gap-3 sm:grid-cols-3'>
              <label className='min-w-0 text-sm font-semibold'>Chuyên khoa
                <select className={input} name='specialtyId' required value={filters.specialtyId} onChange={changeFilter}>
                  <option value=''>Chọn chuyên khoa</option>
                  {catalog.data.specialties.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
                </select>
              </label>
              <label className='min-w-0 text-sm font-semibold'>Ngày khám
                <input className={input} type='date' name='date' min={today} max='9999-12-31' required value={filters.date} onChange={changeFilter} />
              </label>
              <label className='min-w-0 text-sm font-semibold'>Ca khám
                <select className={input} name='shiftId' required value={filters.shiftId} onChange={changeFilter}>
                  <option value=''>Chọn ca</option>
                  {catalog.data.shifts.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
                </select>
              </label>
            </div>
            <fieldset className='min-w-0'>
              <legend className='mb-1 text-sm font-semibold'>Cách phân bác sĩ</legend>
              <div className='flex flex-wrap gap-x-5'>
                <label className='flex min-h-11 items-center gap-2 text-sm'>
                  <input type='radio' name='assignment' checked={!auto} onChange={() => { setAuto(false); setSelected(null) }} />Chọn bác sĩ
                </label>
                <label className='flex min-h-11 items-center gap-2 text-sm'>
                  <input type='radio' name='assignment' checked={auto} onChange={() => { setAuto(true); setSelected(null) }} />Tự phân bác sĩ
                </label>
              </div>
            </fieldset>
            <Button type='submit' variant={search?.slots ? 'outline' : 'primary'} disabled={Boolean(search?.loading)}>
              <FontAwesomeIcon icon={faCalendarDay} aria-hidden='true' />{search?.loading ? 'Đang tìm giờ khám…' : 'Tìm giờ khám'}
            </Button>
          </fieldset>}
        </form>
        {search?.loading && <p role='status' className={card}>Đang tải các giờ khám còn trống…</p>}
        {search?.error && <p role='alert' className={`${card} text-sm text-clinical-danger`}>{search.error}</p>}
        {search?.slots && <section className='space-y-3' aria-label='Giờ khám còn trống'>
          <h2 className='text-xl font-bold'>{auto ? 'Chọn giờ khám' : 'Bác sĩ có lịch phù hợp'}</h2>
          {selectable.length > 0
            ? <SlotChoices slots={selectable} auto={auto} selected={selected} onSelect={setSelected} disabled={Boolean(recovery)} />
            : <p role='status' className={card}>Không còn giờ trống phù hợp. Hãy chọn ngày hoặc ca khác.</p>}
          {selected && !recovery && <a href='#online-booking-summary'
            className='inline-flex min-h-11 items-center rounded-lg px-3 text-sm font-semibold text-suncare-800 underline underline-offset-4 xl:hidden'>
            Xem phí và tiếp tục
          </a>}
        </section>}
      </div>
      <section className={`${card} space-y-4 border-t-4 border-t-suncare-400`} aria-labelledby='online-booking-summary' aria-busy={bookingBusy || statusBusy || Boolean(restoringHold)}>
        <div className='flex flex-wrap items-center justify-between gap-2'>
          <h2 id='online-booking-summary' tabIndex={-1} className='scroll-mt-6 text-xl font-bold'>Tóm tắt lịch khám</h2>
          {holdStatus === 'ACTIVE' && !expired && !restoringHold && <span className='rounded-lg bg-suncare-100 px-2.5 py-1 text-sm font-semibold text-suncare-800'>
            <FontAwesomeIcon icon={faClock} className='mr-1.5' aria-hidden='true' />Đang giữ chỗ
          </span>}
        </div>
        {restoringHold && <p role='status' className='text-sm text-clinical-muted'>Đang kiểm tra lượt giữ chỗ…</p>}
        {(selected || recovery) && <dl className='grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-2 text-sm'>
          <dt className='text-clinical-muted'>Hình thức</dt><dd><FontAwesomeIcon icon={faVideo} className='mr-2' aria-hidden='true' />Khám trực tuyến</dd>
          <dt className='text-clinical-muted'>Ngày khám</dt><dd>{displayDate.format(new Date(`${filters.date}T12:00:00+07:00`))}</dd>
          {selected && <>
            <dt className='text-clinical-muted'>Chuyên khoa</dt><dd>{selected.specialtyName}</dd>
            <dt className='text-clinical-muted'>Bác sĩ</dt><dd className='font-semibold'>
              {auto ? (recovery?.doctorName || (hold ? 'Đã phân công' : 'Hệ thống tự phân'))
                : selected.doctorName}
            </dd>
            <dt className='text-clinical-muted'>Giờ khám</dt><dd>{timeRange(selected)}</dd>
            {(!auto || recovery?.roomName) && <><dt className='text-clinical-muted'>Phòng</dt><dd>{recovery?.roomName || selected.roomName}</dd></>}
          </>}
          {hold && <>
            <dt className='text-clinical-muted'>Mã hóa đơn</dt><dd className='break-all font-semibold'>{hold.invoiceCode}</dd>
            {!currentStatus && <><dt className='text-clinical-muted'>Mã giữ chỗ</dt><dd className='break-all font-semibold'>{hold.code}</dd></>}
          </>}
          {!hold && selected && <><dt className='self-center text-clinical-muted'>Phí dự kiến</dt><dd className='text-xl font-bold tabular-nums text-suncare-800'>{displayedFee}</dd></>}
        </dl>}
        {!selected && !recovery && <p className='text-sm text-clinical-muted'>Chọn một giờ khám để xem thông tin và phí dự kiến.</p>}
        {expired && !currentStatus && <p role='status' className='rounded-lg bg-suncare-100 p-3 text-sm text-suncare-800'>Lượt giữ chỗ đã hết hạn.</p>}
        {checkoutDetails && <MomoCheckoutDialog
          open={paymentOpen && (paymentSucceeded || (holdStatus === 'ACTIVE' && currentStatus?.paymentStatus !== 'FAILED'))}
          checkout={checkoutDetails}
          formatMoney={money}
          succeeded={paymentSucceeded}
          successTitle='Thanh toán thành công'
          successDescription={successDescription}
          onConfirmDemo={checkout?.scanUrl && checkout?.requestKey ? confirmDemoPayment : undefined}
          demoBusy={statusBusy}
          onClose={() => setPaymentOpen(false)}>
          {statusError && <p role='alert' className='text-sm text-clinical-danger'>{statusError}</p>}
          {!paymentSucceeded && currentStatus?.paymentStatus === 'PENDING' && <p role='status' className='text-sm text-clinical-muted'>Đang chờ xác minh thanh toán.</p>}
          {paymentSucceeded
            ? <Button variant='primary' className='w-full' onClick={() => { setPaymentOpen(false); onAppointments() }}>Xem lịch hẹn của tôi</Button>
            : <Button disabled={statusBusy} onClick={checkStatus}>
              <FontAwesomeIcon icon={faRotateRight} aria-hidden='true' />{statusBusy ? 'Đang kiểm tra…' : 'Kiểm tra trạng thái'}
            </Button>}
        </MomoCheckoutDialog>}
        {(currentStatus || (!hold && status)) && <OnlineBookingStatus status={status} formatMoney={money} expired={expired} />}
        {status?.appointment && (currentStatus || !hold) && <Button variant='primary' className='w-full' onClick={onAppointments}>Xem lịch hẹn của tôi</Button>}
        {bookingError && <p role='alert' className='text-sm text-clinical-danger'>{bookingError}</p>}
        {statusError && <p role='alert' className='text-sm text-clinical-danger'>{statusError}</p>}
        {hold && <Button variant='outline' disabled={bookingBusy || statusBusy || Boolean(restoringHold)} onClick={checkStatus}>
          <FontAwesomeIcon icon={faRotateRight} aria-hidden='true' />{statusBusy ? 'Đang kiểm tra…' : 'Kiểm tra trạng thái'}
        </Button>}
        {(expired || holdStatus === 'CONFIRMED') && <Button variant='outline' disabled={bookingBusy || statusBusy} onClick={findAnotherTime}>Tìm giờ khác</Button>}
        {canPay && (selected || recovery) && <Button variant='primary' className='w-full' aria-haspopup='dialog' disabled={bookingBusy || statusBusy} onClick={startPayment}>
          {bookingBusy ? (hold ? 'Đang lấy thông tin MoMo…' : 'Đang giữ chỗ…')
            : hold ? 'Mở thanh toán MoMo' : recovery ? 'Thử lại giữ chỗ' : 'Giữ chỗ và tiếp tục thanh toán'}
        </Button>}
        {!recovery && <details className='border-t border-clinical-border pt-3'>
          <summary className='cursor-pointer rounded text-sm font-semibold text-suncare-800 focus-visible:outline-2'>Tôi đã có mã giữ chỗ</summary>
          <form onSubmit={checkStatus} className='mt-3 space-y-2'>
          <label className='block text-sm font-semibold'>Tra cứu theo mã giữ chỗ
            <input className={input} value={lookupCode} onChange={(event) => setLookupCode(event.target.value)}
              placeholder='Nhập mã giữ chỗ' maxLength={40} required disabled={statusBusy} />
          </label>
          <Button type='submit' variant='outline' disabled={statusBusy}>{statusBusy ? 'Đang kiểm tra…' : 'Tra cứu trạng thái'}</Button>
          </form>
        </details>}
      </section>
    </div>
  </section>
}
