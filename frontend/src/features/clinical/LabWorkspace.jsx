import Notification from '../../components/ui/Notification'
import { useCallback, useEffect, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faFlask, faCalendarDays, faRotateRight, faClock, faUserCheck, faArrowLeft, faPlay, faCircleCheck } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { actOnLabOrder, getLabAssignments, getLabCounts, getLabOrder, getLabQueue, getLabHistory, getLabHistoryOrder } from '../../services/labApi'
import LabResultForm from './LabResultForm'
import styles from './LabWorkspace.module.css'

const labels = { READY: 'Chờ tiếp nhận', QUEUED: 'Đã tự xếp hàng', ACCEPTED: 'Đã tiếp nhận', IN_PROGRESS: 'Đang thực hiện', COMPLETED: 'Đã phát hành' }
const formatTime = (value) => value ? new Date(value).toLocaleString('vi-VN', { timeZone: 'Asia/Saigon', hour: '2-digit', minute: '2-digit', day: '2-digit', month: '2-digit', year: 'numeric' }) : '—'
function demographics(order) {
  const today = new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Saigon' })
  const age = order.birthDate ? Number(today.slice(0, 4)) - Number(order.birthDate.slice(0, 4)) - (today.slice(5) < order.birthDate.slice(5) ? 1 : 0) : null
  return [age === null ? 'Chưa có ngày sinh' : `${age} tuổi`, { MALE: 'Nam', FEMALE: 'Nữ', OTHER: 'Khác', UNKNOWN: 'Chưa rõ giới tính' }[order.sex] || 'Chưa rõ giới tính'].join(' · ')
}

function OrderFacts({ order, roomName }) {
  const facts = [
    ['Dịch vụ được chỉ định', order.serviceName], ['Mã chỉ định', order.code],
    ['Bác sĩ chỉ định', order.doctorName], ['Thời gian chỉ định', formatTime(order.orderedAt)],
    ['Thanh toán', order.paid ? 'Đã thanh toán đầy đủ' : 'Chưa đủ điều kiện thanh toán'],
    ['Thời gian thanh toán', formatTime(order.fullyPaidAt)], ['Hạn thực hiện', formatTime(order.expiresAt)],
    ['Phòng thực hiện', order.roomName || roomName], ['Nhân viên phụ trách', order.staffName || 'Chưa tiếp nhận'],
    ['Thời gian tiếp nhận', formatTime(order.acceptedAt)]
  ]
  return <dl className={styles.facts}>{facts.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value || '—'}</dd></div>)}</dl>
}

function ReceptionDialog({ order, room, busy, error, onClose, onConfirm }) {
  const dialog = useRef(null)
  const timer = useRef(null)
  const [present, setPresent] = useState(false)
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => { const timer = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(timer) }, [])
  const valid = order.paid && new Date(order.expiresAt).getTime() > now
  useEffect(() => {
    const opener = document.activeElement
    const overflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    dialog.current.showModal()
    return () => { clearTimeout(timer.current); document.body.style.overflow = overflow; opener?.focus?.() }
  }, [])
  function close() {
    if (busy) return
    dialog.current.classList.add('logout-dialog--closing')
    timer.current = setTimeout(onClose, window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 180)
  }
  return <dialog ref={dialog} className={`${styles.dialog} logout-dialog`} aria-labelledby='lab-reception-title'
    onCancel={(event) => { event.preventDefault(); close() }}
    onClick={(event) => { if (event.target === event.currentTarget) close() }}>
    <h2 id='lab-reception-title' className='text-xl font-bold'><FontAwesomeIcon icon={faUserCheck} className='mr-2 text-clinical-leaf' />{order.pending ? 'Xác nhận tiếp nhận lại' : 'Xác nhận tiếp nhận'}</h2>
    <p className='my-3 text-sm text-clinical-muted'>Đối chiếu thông tin bệnh nhân trước khi thực hiện.</p>
    <div className='mb-5 rounded-lg bg-clinical-canvas p-4'><strong>{order.patientName}</strong><p>{order.patientCode} · {demographics(order)}</p></div>
    <OrderFacts order={order} roomName={room.roomName} />
    <p className='mt-4'><strong>Nội dung chỉ định: </strong>{order.indication || 'Bác sĩ không ghi yêu cầu bổ sung.'}</p>
    <ul className={styles.checks}>
      {[[order.paid, 'Đã thanh toán đầy đủ'], [new Date(order.expiresAt).getTime() > now, 'Chỉ định còn hạn'], [true, 'Đúng phòng và ca trực']].map(([ok, label]) =>
        <li key={label} className={ok ? '' : 'text-clinical-danger'}><FontAwesomeIcon icon={faCircleCheck} className='mr-2' />{label}{ok ? '' : ' — chưa đáp ứng'}</li>)}
    </ul>
    {order.status === 'QUEUED' ? <p className='mt-4 text-sm'>Chỉ định đã được hệ thống tự xếp hàng sau thanh toán đủ. Tiếp nhận để phân công nhân viên thực hiện.</p> : <label className={styles.check}><input type='checkbox' checked={present} onChange={(event) => setPresent(event.target.checked)} disabled={busy} />Xác nhận đúng bệnh nhân và bệnh nhân đã có mặt.</label>}
    {error && <Notification as='p' type='error' inline role='alert' className={`${styles.error} mt-4`}>{error}</Notification>}
    <div className={styles.footer}><Button onClick={close} disabled={busy}>Hủy</Button><Button variant='primary' disabled={(order.status !== 'QUEUED' && !present) || !valid || busy} onClick={onConfirm}>{busy ? 'Đang tiếp nhận...' : (order.pending ? 'Xác nhận tiếp nhận lại' : 'Xác nhận tiếp nhận')}</Button></div>
  </dialog>
}

export default function LabWorkspace({ account, onSessionExpired, initialEntry }) {
  const [state, setState] = useState({ loading: true, assignments: [], orders: [] })
  const [roomId, setRoomId] = useState(initialEntry?.roomId || 0)
  const [search, setSearch] = useState('')
  const [tab, setTab] = useState(initialEntry ? 'all' : 'today')
  const [statusFilter, setStatusFilter] = useState(initialEntry?.status || 'ALL')
  const [selected, setSelected] = useState(null)
  const [modal, setModal] = useState(null)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)
  const [revision, setRevision] = useState(0)
  const [resultStep, setResultStep] = useState(1)
  const [resultDirty, setResultDirty] = useState(false)
  const [history, setHistory] = useState({ loading: true, orders: [], total: 0 })
  const [historyPage, setHistoryPage] = useState(0)
  const lock = useRef(false)
  const actionKey = useRef(null)
  const selectionSequence = useRef(0)
  const initialOpened = useRef(false)

  const resultBusy = useCallback((value) => { lock.current = value; setBusy(value) }, [])

  const fail = useCallback((failure) => {
    if (failure.status === 401) onSessionExpired(failure.message)
    else setError(failure.message)
  }, [onSessionExpired])

  useEffect(() => {
    if (!initialEntry?.id || state.loading || initialOpened.current) return undefined
    initialOpened.current = true
    const controller = new AbortController()
    getLabOrder(initialEntry.id, initialEntry.roomId, controller.signal).then(order => {
      if (controller.signal.aborted) return
      if (['READY', 'QUEUED'].includes(order.status)) setModal(order)
      else { setResultStep(initialEntry.result ? 2 : 1); setSelected(order) }
    }).catch(failure => { if (!controller.signal.aborted) fail(failure) })
    return () => controller.abort()
  }, [initialEntry, fail, state.loading])

  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      try {
        const assignments = await getLabAssignments(controller.signal)
        const currentRoom = assignments.find((a) => a.roomId === roomId)?.roomId || assignments[0]?.roomId || 0
        const [orders, counts] = await Promise.all([getLabQueue(currentRoom, controller.signal), getLabCounts(currentRoom, controller.signal)])
        if (controller.signal.aborted) return
        setRoomId(currentRoom)
        setState({ assignments, orders, counts, loading: false })
        // Polling must not close a review or discard a locally held result after a peer publishes.
        setSelected((old) => old?.status === 'ACCEPTED' ? orders.find((order) => order.id === old.id) || old : old)
      } catch (failure) {
        if (!controller.signal.aborted) { setState({ assignments: [], orders: [], loading: false, failed: true }); fail(failure) }
      }
    }
    load()
    return () => controller.abort()
  }, [roomId, revision, fail])

  useEffect(() => {
    const controller = new AbortController()
    getLabHistory(historyPage, controller.signal).then((data) => {
      if (!controller.signal.aborted) setHistory({ ...data, loading: false })
    }).catch((failure) => {
      if (!controller.signal.aborted) { setHistory({ orders: [], total: 0, loading: false, error: failure.message }); if (failure.status === 401) onSessionExpired(failure.message) }
    })
    return () => controller.abort()
  }, [historyPage, revision, onSessionExpired])

  useEffect(() => {
    const timer = setInterval(() => { if (!lock.current) setRevision((old) => old + 1) }, 60000)
    return () => clearInterval(timer)
  }, [])

  const room = state.assignments.find((a) => a.roomId === roomId)
  const historyLoading = history.loading || (!history.error && history.page !== historyPage)
  const tabOrders = state.orders.filter((o) => (statusFilter === 'ALL' || o.status === statusFilter) && (tab === 'all' || (tab === 'pending' ? o.pending : !o.pending)))
  const rows = tabOrders.filter((o) => (tab === 'today' && o.acceptedBy === account.staffId) || `${o.patientName} ${o.patientCode} ${o.code}`.toLocaleLowerCase('vi').includes(search.toLocaleLowerCase('vi')))
  function reload() { setError(''); setState((old) => ({ ...old, loading: true })); setHistory((old) => ({ ...old, loading: true })); setRevision((old) => old + 1) }
  async function open(order, completed = false) {
    if (lock.current || (!completed && state.loading)) return
    lock.current = true
    setBusy(true)
    setError('')
    const sequence = ++selectionSequence.current
    try {
      const detail = await (completed ? getLabHistoryOrder : getLabOrder)(order.id, order.roomId || roomId)
      if (sequence !== selectionSequence.current) return
      if (['READY', 'QUEUED'].includes(detail.status)) { actionKey.current = null; setModal(detail) }
      else { setResultStep(completed ? 2 : 1); setResultDirty(false); setSelected(detail) }
    } catch (failure) { fail(failure); reloadAfterConflict() }
    finally { lock.current = false; setBusy(false) }
  }
  function reloadAfterConflict() { setRevision((old) => old + 1) }
  async function act(action) {
    if (lock.current) return
    const order = action === 'accept' ? modal : selected
    if (!order) return
    lock.current = true
    setBusy(true)
    setError('')
    const data = { roomId: order.roomId || roomId, version: order.version, patientPresent: action === 'accept' && order.status !== 'QUEUED' }
    const signature = JSON.stringify([order.id, action, data])
    if (actionKey.current?.signature !== signature) actionKey.current = { signature, key: crypto.randomUUID() }
    try {
      const result = await actOnLabOrder(order.id, action, data, actionKey.current.key)
      setResultStep(1)
      setResultDirty(false)
      setSelected(result)
      setModal(null)
      setNotice(action === 'accept' ? 'Đã tiếp nhận bệnh nhân.' : 'Đã bắt đầu thực hiện dịch vụ.')
      actionKey.current = null
    } catch (failure) {
      fail(failure)
      if (failure.status === 409) setModal(null)
    } finally { lock.current = false; setBusy(false); reloadAfterConflict() }
  }

  function leaveResult() {
    if (busy) return
    if (resultDirty && !window.confirm('Bạn có thay đổi chưa lưu. Quay lại hàng chờ và bỏ các thay đổi này?')) return
    setSelected(null)
    setResultDirty(false)
    reload()
  }

  function published() {
    setNotice('Đã phát hành kết quả. Bạn có thể xem lại trong Lịch sử thực hiện.')
    setSelected(null)
    setResultDirty(false)
    setHistoryPage(0)
    setTab('today')
    reload()
  }

  return <div className={styles.main}>
      {error && <Notification as='div' type='error' inline role='alert' className={styles.error}>{error} <button className='ml-2 underline' onClick={reload} disabled={busy}>Tải lại dữ liệu</button></Notification>}
      {notice && <Notification as='p' type='success' role='status' className='text-sm text-clinical-success'>{notice}</Notification>}
      {selected ? <>
        <Button className='justify-self-start' disabled={busy} onClick={leaveResult}><FontAwesomeIcon icon={faArrowLeft} />Hàng chờ tiếp nhận</Button>
        <header className={`${styles.card} sticky top-0 z-10`}><div className={styles.toolbar}><div><h1 className='text-xl font-bold'>{selected.patientName}</h1><p className='mt-2 text-sm text-clinical-muted'>{selected.patientCode} · {demographics(selected)} · {selected.code}</p></div><span className={styles.badge}>{labels[selected.status]}</span></div><p className='mt-4 border-t border-clinical-border pt-4 font-semibold'>{selected.serviceName}</p></header>
        <div className={resultStep === 2 ? 'min-w-0' : styles.workspace}>
          {resultStep !== 2 && <aside className={`${styles.card} ${styles.aside}`}><h2 className='mb-5 font-bold'>Thông tin thực hiện</h2><OrderFacts order={selected} /></aside>}
          <div className='min-w-0'><div className={styles.steps}>{['Thông tin chỉ định', 'Thực hiện và nhập kết quả', 'Kiểm tra và phát hành'].map((label, i) => <div key={label} aria-current={(['IN_PROGRESS', 'COMPLETED'].includes(selected.status) ? resultStep : 0) === i ? 'step' : undefined}><span className='mb-2 block font-bold'>{i + 1}</span>{label}</div>)}</div>
            {['IN_PROGRESS', 'COMPLETED'].includes(selected.status) ? <LabResultForm key={selected.id} order={selected} step={resultStep} onStepChange={setResultStep} canSave={!!state.assignments.find((a) => a.roomId === selected.roomId)} onBack={leaveResult} onPublished={published} onBusyChange={resultBusy} onDirtyChange={setResultDirty} onSessionExpired={onSessionExpired} /> : <section className={styles.card}><h2 className='text-xl font-bold'>Thông tin chỉ định</h2><p className='mt-5 font-semibold'>Nội dung yêu cầu của bác sĩ</p><p className='mt-3 whitespace-pre-wrap rounded-lg bg-clinical-canvas p-4'>{selected.indication || 'Bác sĩ không ghi yêu cầu bổ sung.'}</p><p className='mt-5 text-sm text-clinical-success'><FontAwesomeIcon icon={faCircleCheck} className='mr-2' />Đã xác nhận bệnh nhân có mặt và tiếp nhận.</p></section>}
            {selected.status === 'ACCEPTED' && <footer className={`${styles.card} ${styles.footer}`}><Button disabled={busy} onClick={leaveResult}>Quay lại hàng chờ</Button><span className='text-sm text-clinical-muted'>1 / 3</span><Button variant='primary' disabled={busy || state.loading || !room || selected.roomId !== roomId || new Date(selected.expiresAt) <= new Date()} onClick={() => act('start')}><FontAwesomeIcon icon={faPlay} />{busy ? 'Đang xử lý...' : 'Bắt đầu thực hiện'}</Button></footer>}
            {!room && <p className={`${styles.message} mt-3`}>Không có ca trực hợp lệ. Bạn vẫn có thể xem công việc đang phụ trách.</p>}
          </div>
        </div>
      </> : <>
        <header className={styles.toolbar}><div><h1 className='text-2xl font-bold'>Tiếp nhận cận lâm sàng</h1><p className='mt-2 text-sm text-clinical-muted'>Quản lý và thực hiện các chỉ định đã thanh toán.</p></div><Button onClick={reload} disabled={state.loading || busy}><FontAwesomeIcon icon={faRotateRight} />Tải lại</Button></header>
        <section className={styles.card}><label htmlFor='lab-room' className='text-sm font-semibold'>Phòng thực hiện</label><select id='lab-room' className={styles.control} value={roomId} disabled={busy || state.loading || !state.assignments.length} onChange={(event) => { setRoomId(Number(event.target.value)); setState((old) => ({ ...old, orders: [], loading: true })); setError('') }}>
          {!state.assignments.length && <option value='0'>Không có ca trực hợp lệ</option>}{state.assignments.filter((a, i, all) => all.findIndex((b) => b.roomId === a.roomId) === i).map((a) => <option key={a.roomId} value={a.roomId}>{a.roomName} · {a.departmentName}</option>)}</select>
          {room ? <div className={`${styles.toolbar} mt-4 text-sm`}><span><FontAwesomeIcon icon={faCalendarDays} className='mr-2 text-clinical-leaf' />{room.staffName} · {formatTime(room.startsAt)} – {formatTime(room.endsAt)}</span><span className='text-clinical-success'>Đang trực</span></div> : !state.loading && <p className={`${styles.message} mt-4`}>Không có ca trực hợp lệ. Thao tác tiếp nhận và bắt đầu đang bị khóa.</p>}
        </section>
        <div className={styles.stats}>{[['READY', 'Chờ tiếp nhận', faClock], ['ACCEPTED', 'Đã tiếp nhận', faUserCheck], ['IN_PROGRESS', 'Đang thực hiện', faFlask]].map(([status, label, icon]) => <article className={styles.card} key={status}><FontAwesomeIcon icon={icon} className='mb-2 text-clinical-leaf' /><p>{label}</p><strong>{state.loading || state.failed ? '—' : (state.counts?.[status] || 0).toString().padStart(2, '0')}</strong></article>)}</div>
        <section className={styles.card}><div className={styles.toolbar}><h2 className='text-lg font-bold'>Hàng chờ tiếp nhận</h2><span className='text-sm text-clinical-muted'>{!state.loading && !state.failed ? `${rows.length} chỉ định` : ''}</span></div>
          <div className='mt-4 flex flex-wrap gap-2' role='group' aria-label='Nhóm chỉ định'>
            {[['all', 'Tất cả'], ['today', 'Hàng chờ hôm nay'], ['pending', 'Chưa thực hiện']].map(([value, label]) => <Button key={value} aria-pressed={tab === value} variant={tab === value ? 'primary' : 'outline'} disabled={busy} onClick={() => setTab(value)}>{label} ({state.loading || state.failed ? '—' : state.orders.filter((o) => value === 'all' || (value === 'pending' ? o.pending : !o.pending)).length})</Button>)}
          </div>
          <label className='mt-3 block text-sm' htmlFor='lab-status'>Trạng thái chỉ định</label><select id='lab-status' className={styles.control} value={statusFilter} onChange={event => setStatusFilter(event.target.value)} disabled={busy}><option value='ALL'>Tất cả trạng thái</option>{['READY', 'QUEUED', 'ACCEPTED', 'IN_PROGRESS'].map(status => <option key={status} value={status}>{labels[status]}</option>)}</select>
          {tab === 'pending' && <p className='mt-3 text-sm text-clinical-muted'>Chỉ định từ ngày trước đã đủ tiền, chưa bắt đầu và còn hạn. Tiếp nhận lại khi bệnh nhân có mặt; giữ nguyên thời hạn thực hiện.</p>}
          <label className='mt-4 block text-sm' htmlFor='lab-search'>Tìm bệnh nhân hoặc chỉ định</label><input id='lab-search' type='search' className={styles.control} value={search} maxLength={100} onChange={(event) => setSearch(event.target.value)} placeholder='Tên, mã bệnh nhân hoặc mã chỉ định...' />
          {state.loading ? <p role='status' className='py-10'>Đang tải hàng chờ...</p> : state.failed ? <p className='py-10'>Chưa tải được hàng chờ. Hãy thử tải lại dữ liệu.</p> : rows.length ? <div className={styles.scroll}><table className={styles.table}><thead><tr>{['STT', 'Bệnh nhân', 'Mã chỉ định', 'Dịch vụ CLS', 'Thanh toán lúc', 'Hạn thực hiện', 'Trạng thái', 'Thao tác'].map((title) => <th key={title} scope='col'>{title}</th>)}</tr></thead><tbody>{rows.map((order, index) => <tr key={order.id} className={order.acceptedBy === account.staffId ? styles.owned : ''}><td>{index + 1}</td><td><strong>{order.patientName}</strong><small>{order.patientCode}</small></td><td>{order.code}</td><td>{order.serviceName}<small className='text-clinical-success'>{order.paid ? 'Đã thanh toán' : 'Cần kiểm tra thanh toán'}</small></td><td>{formatTime(order.fullyPaidAt)}</td><td>{formatTime(order.expiresAt)}</td><td><span className={styles.badge}>{labels[order.status]}</span>{order.acceptedBy === account.staffId && <small>Bạn đang phụ trách{order.roomName ? ` · ${order.roomName}` : ''}</small>}</td><td><Button variant={['READY', 'QUEUED'].includes(order.status) ? 'primary' : 'outline'} onClick={() => open(order)} disabled={busy || (['READY', 'QUEUED'].includes(order.status) && !room)}>{['READY', 'QUEUED'].includes(order.status) ? (order.pending ? 'Tiếp nhận lại' : 'Tiếp nhận') : 'Tiếp tục thực hiện'}</Button></td></tr>)}</tbody></table></div> : <p className='py-10 text-clinical-muted'>{search ? 'Không tìm thấy chỉ định phù hợp.' : 'Chưa có chỉ định đủ điều kiện tiếp nhận tại phòng này.'}</p>}
        </section>
        <section className={styles.card} aria-labelledby='lab-history-title'><div className={styles.toolbar}><h2 id='lab-history-title' className='text-lg font-bold'>Lịch sử thực hiện</h2><span className='text-sm text-clinical-muted'>Kết quả đã phát hành do bạn phụ trách</span></div>
          {historyLoading ? <p role='status' className='py-6'>Đang tải lịch sử...</p> : history.error ? <Notification as='div' type='error' inline role='alert' className='py-6'><p>{history.error}</p><Button onClick={() => setRevision((old) => old + 1)}>Thử tải lại lịch sử</Button></Notification> : history.orders.length ? <><div className={styles.scroll}><table className={styles.table}><thead><tr>{['Bệnh nhân', 'Mã chỉ định', 'Dịch vụ', 'Phòng thực hiện', 'Thao tác'].map((title) => <th key={title} scope='col'>{title}</th>)}</tr></thead><tbody>{history.orders.map((order) => <tr key={order.id}><td>{order.patientName}<small>{order.patientCode}</small></td><td>{order.code}</td><td>{order.serviceName}</td><td>{order.roomName}</td><td><Button disabled={busy} onClick={() => open(order, true)}>Xem kết quả</Button></td></tr>)}</tbody></table></div><div className={styles.footer}><Button disabled={busy || historyPage === 0} onClick={() => setHistoryPage((old) => old - 1)}>Trang trước</Button><span>Trang {historyPage + 1} · {history.total} kết quả</span><Button disabled={busy || (historyPage + 1) * history.size >= history.total} onClick={() => setHistoryPage((old) => old + 1)}>Trang sau</Button></div></> : <p className='py-6 text-clinical-muted'>Chưa có kết quả đã phát hành.</p>}
        </section>
      </>}
    {modal && room && <ReceptionDialog key={modal.id} order={modal} room={room} busy={busy} error={error} onClose={() => setModal(null)} onConfirm={() => act('accept')} />}
  </div>
}
