import { useEffect, useRef, useState } from 'react'
import Button from '../../components/ui/Button'
import CashierRefundConfirm from './CashierRefundConfirm'
import { getRefundDetail, getRefundRequests, sendRefundCommand } from '../../services/refundApi'

const money = (value) => value == null ? '—' : new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND' }).format(BigInt(value))
const time = (value) => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'short', timeStyle: 'short' }).format(new Date(value))
const statuses = { ALL: 'Tất cả', REQUESTED: 'Chưa xử lý', PROCESSING: 'Đang xử lý', COMPLETED: 'Đã hoàn đủ' }
const reasons = { LINE_CANCELLED: 'Hủy dịch vụ', OVERPAYMENT: 'Thu thừa', LATE_PAYMENT: 'Thanh toán đến muộn' }
const panel = 'min-w-0 rounded-xl border border-clinical-border bg-white p-4 sm:p-5'
const input = 'min-h-11 w-full min-w-0 rounded-xl border border-clinical-border-strong bg-white px-3 py-2 disabled:opacity-60'

function restore(key) {
  try {
    const command = JSON.parse(sessionStorage.getItem(key))
    if (Number.isSafeInteger(command?.id) && command.id > 0 && ['start', 'refunds'].includes(command.action)
      && /^[\w-]{1,100}$/.test(command.key) && typeof command.body?.version === 'string'
      && (command.action === 'start' || (/^[0-9]{1,19}$/.test(command.body.amount) && BigInt(command.body.amount) > 0n
        && command.body.method === 'CASH' && command.body.paidConfirmed === true
        && typeof command.body.externalReference === 'string' && command.body.externalReference.trim().length > 0
        && command.body.externalReference.length <= 150))) return command
  } catch { /* Only restore a complete command belonging to the signed-in account. */ }
  return null
}

export default function CashierRefunds({ accountId, onSessionExpired }) {
  const storageKey = `suncare.refund.pending.${accountId}`
  const [pending, setPending] = useState(() => restore(storageKey))
  const [query, setQuery] = useState({ search: '', status: 'REQUESTED', page: 1, pageSize: 10 })
  const [search, setSearch] = useState('')
  const [list, setList] = useState({ loading: true })
  const [revision, setRevision] = useState(0)
  const [view, setView] = useState({})
  const [amount, setAmount] = useState('')
  const [reference, setReference] = useState('')
  const [paid, setPaid] = useState(false)
  const [busy, setBusy] = useState(false)
  const [confirm, setConfirm] = useState(false)
  const [error, setError] = useState(null)
  const [success, setSuccess] = useState('')
  const initial = useRef(pending)
  const mounted = useRef(true)
  const commandBusy = useRef(false)
  const readGeneration = useRef(0)
  const confirmButton = useRef(null)
  const detailHeading = useRef(null)
  const locked = busy || Boolean(pending) || confirm
  const request = view.data?.request

  useEffect(() => {
    mounted.current = true
    if (initial.current) {
      const id = initial.current.id
      const generation = ++readGeneration.current
      getRefundDetail(id).then((data) => { if (mounted.current && generation === readGeneration.current) setView({ data }) }).catch((failure) => {
        if (!mounted.current || generation !== readGeneration.current) return
        if (failure.status === 401) onSessionExpired(failure.message)
        else setView({ error: failure.message, id })
      })
    }
    return () => { mounted.current = false; readGeneration.current += 1 }
  }, [onSessionExpired])

  useEffect(() => {
    let current = true
    getRefundRequests(query).then((data) => { if (current) setList({ data }) }).catch((failure) => {
      if (!current) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else { setList({ error: failure.message }); if (failure.status === 403) setView({}) }
    })
    return () => { current = false }
  }, [query, revision, onSessionExpired])

  useEffect(() => { if (request?.id) detailHeading.current?.focus({ preventScroll: true }) }, [request?.id])

  function refreshList() { setList({ loading: true }); setRevision((value) => value + 1) }
  function changeQuery(changes) {
    if (locked) return
    setList({ loading: true })
    setQuery((value) => ({ ...value, ...changes }))
  }
  async function loadDetail(id, keepInput = false) {
    if (commandBusy.current || confirm || pending) return
    const generation = ++readGeneration.current
    setView({ loading: true, id })
    setError(null)
    if (!keepInput) { setAmount(''); setReference(''); setSuccess('') }
    setPaid(false)
    try {
      const data = await getRefundDetail(id)
      if (mounted.current && generation === readGeneration.current) setView({ data })
    } catch (failure) {
      if (!mounted.current || generation !== readGeneration.current) return
      if (failure.status === 401) onSessionExpired(failure.message)
      else setView({ error: failure.message, id })
    }
  }
  function closeConfirm() { setConfirm(false); confirmButton.current?.focus() }
  async function execute(action) {
    if (commandBusy.current) return
    if (!pending && action === 'refunds' && (!confirm || !valid)) return
    const command = pending || (request && !view.stale ? {
      id: request.id, action, key: crypto.randomUUID(),
      body: action === 'start' ? { version: request.version } : {
        version: request.version, amount: BigInt(amount).toString(), method: 'CASH', externalReference: reference.trim(), paidConfirmed: true,
      },
    } : null)
    if (!command || (!pending && action === 'refunds' && (!confirm || !valid))) return
    try { sessionStorage.setItem(storageKey, JSON.stringify(command)) }
    catch { setError('Không lưu được yêu cầu để xác minh khi mất phản hồi. Hãy cho phép lưu trữ phiên trước khi ghi nhận.'); setConfirm(false); return }
    commandBusy.current = true
    readGeneration.current += 1
    setBusy(true); setPending(command); setConfirm(false); setError(null); setSuccess('')
    try {
      const result = await sendRefundCommand(command)
      if (!mounted.current) return
      sessionStorage.removeItem(storageKey)
      setPending(null)
      setView({ data: command.action === 'start' ? result : result.detail })
      setPaid(false)
      if (command.action === 'refunds') { setAmount(''); setReference('') }
      setSuccess(command.action === 'start' ? 'Đã bắt đầu xử lý. Chưa ghi nhận khoản chi.'
        : `${result.replayed ? 'Đã xác minh khoản hoàn đã ghi nhận' : 'Đã ghi nhận hoàn tiền'}: ${money(result.refund.amount)} · ${result.refund.code}`)
      refreshList()
    } catch (failure) {
      if (!mounted.current) return
      // A response lost after commit must keep the exact key/body, including across reload.
      if ([400, 409, 422].includes(failure.status) && failure.code !== 'IDEMPOTENCY_CONFLICT') {
        sessionStorage.removeItem(storageKey); setPending(null)
        setView((previous) => ({ ...previous, stale: true }))
        setPaid(false)
      }
      if (failure.status === 401) onSessionExpired(failure.message)
      else setError(failure.message)
    } finally {
      commandBusy.current = false
      if (mounted.current) setBusy(false)
    }
  }

  const amountError = !amount ? 'Nhập số tiền đã chi.' : !/^[0-9]{1,19}$/.test(amount) || BigInt(amount) < 1n
    ? 'Nhập số nguyên dương, tối đa 19 chữ số.' : request && BigInt(amount) > BigInt(request.remainingAmount)
      ? 'Số tiền vượt quá khoản còn phải hoàn.' : ''
  const referenceError = !reference.trim() ? 'Nhập mã phiếu biên nhận có ký nhận.' : reference.trim().length > 150 ? 'Mã biên nhận tối đa 150 ký tự.' : ''
  const valid = !amountError && !referenceError && paid && request?.status === 'PROCESSING' && !view.stale

  return <section className='min-w-0 space-y-4 text-clinical-ink' aria-labelledby='refund-heading'>
    <header className='flex flex-wrap items-center justify-between gap-3'><div><h1 id='refund-heading' className='text-xl font-bold sm:text-2xl'>Hoàn tiền mặt</h1><p className='mt-1 text-sm text-clinical-muted'>Theo dõi yêu cầu và ghi nhận các khoản hoàn đã chi cho người bệnh.</p></div><Button disabled={locked || list.loading} onClick={refreshList}>Tải lại danh sách</Button></header>
    {pending && <div role='status' className={`${panel} space-y-2 border-clinical-warning text-sm`}><p className='font-semibold'>Yêu cầu cần xác minh</p><p>{pending.action === 'refunds' ? `Khoản hoàn ${money(pending.body.amount)} · ${pending.body.externalReference}` : 'Bắt đầu xử lý yêu cầu hoàn tiền'}</p><p>Chưa nhận được kết quả chắc chắn. Thử lại nguyên yêu cầu để xác minh; không giao tiền lần nữa.</p><Button disabled={busy} onClick={() => execute(pending.action)}>{busy ? 'Đang xác minh…' : 'Xác minh yêu cầu'}</Button></div>}
    {error && <div role='alert' className={`${panel} space-y-2 text-sm text-clinical-danger`}><p>{error}</p>{view.stale && <Button disabled={locked} onClick={() => { refreshList(); loadDetail(request?.id || view.id, true) }}>Tải lại trạng thái</Button>}</div>}
    {success && <p role='status' className={`${panel} break-words text-sm font-semibold text-clinical-success`}>{success}</p>}
    <form role='search' onSubmit={(event) => { event.preventDefault(); changeQuery({ search: search.trim(), page: 1 }) }} className='flex flex-wrap items-end gap-3'>
      <div className='min-w-0 flex-1 basis-64'><label htmlFor='refund-search' className='mb-1 block text-sm font-medium'>Tìm yêu cầu hoàn</label><input id='refund-search' type='search' className={input} maxLength={100} value={search} disabled={locked} onChange={(event) => setSearch(event.target.value)} placeholder='Mã yêu cầu, hóa đơn, mã hoặc tên người bệnh' /></div>
      <div><label htmlFor='refund-status' className='mb-1 block text-sm font-medium'>Trạng thái</label><select id='refund-status' className={input} value={query.status} disabled={locked} onChange={(event) => changeQuery({ status: event.target.value, page: 1 })}>{Object.entries(statuses).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></div><Button type='submit' disabled={locked}>Tìm</Button>
    </form>
    <div className={panel} aria-busy={Boolean(list.loading)}>
      {list.loading && <p role='status'>Đang tải yêu cầu hoàn tiền…</p>}
      {list.error && <div role='alert'><p>{list.error}</p><Button className='mt-2' onClick={refreshList}>Thử lại danh sách</Button></div>}
      {list.data && <>{!list.data.items.length ? <p role='status' className='py-4 text-sm text-clinical-muted'>Không có yêu cầu hoàn phù hợp.</p> : <div role='region' aria-label='Danh sách yêu cầu hoàn' tabIndex={0} className='overflow-x-auto'><table className='w-full min-w-[48rem] text-left text-sm'><thead><tr>{['Yêu cầu / hóa đơn', 'Người bệnh', 'Trạng thái', 'Cần hoàn', 'Đã hoàn', 'Còn lại', 'Thao tác'].map((label) => <th key={label} className='px-2 pb-3 font-medium text-clinical-muted'>{label}</th>)}</tr></thead><tbody>{list.data.items.map((item) => <tr key={item.id} className='border-t border-clinical-border'><td className='max-w-48 break-all px-2 py-3'><p className='font-semibold'>{item.code}</p><p className='mt-1 text-xs text-clinical-muted'>{item.invoiceCode}</p></td><td className='px-2 py-3'><p>{item.patientName}</p><p className='text-xs text-clinical-muted'>{item.patientCode}</p></td><td className='px-2 py-3'>{statuses[item.status]}</td>{[item.amount, item.refundedAmount, item.remainingAmount].map((value, index) => <td key={index} className='whitespace-nowrap px-2 py-3 tabular-nums'>{money(value)}</td>)}<td className='px-2 py-3'><Button disabled={locked} onClick={() => loadDetail(item.id)} aria-label={`Xem yêu cầu ${item.code}`}>Chi tiết</Button></td></tr>)}</tbody></table></div>}
        <div className='mt-4 flex flex-wrap items-center justify-between gap-3 border-t border-clinical-border pt-3 text-sm'><span>{list.data.totalElements} yêu cầu · Trang {list.data.page}/{Math.max(1, list.data.totalPages)}</span><div className='flex gap-2'><Button disabled={locked || list.data.page <= 1} onClick={() => changeQuery({ page: list.data.page - 1 })}>Trước</Button><Button disabled={locked || list.data.page >= list.data.totalPages} onClick={() => changeQuery({ page: list.data.page + 1 })}>Sau</Button></div></div>
      </>}
    </div>
    {view.loading && <p role='status'>Đang tải chi tiết hoàn tiền…</p>}
    {view.error && <div role='alert' className={panel}><p>{view.error}</p><Button className='mt-2' disabled={locked} onClick={() => loadDetail(view.id)}>Thử lại chi tiết</Button></div>}
    {request && <section className={`${panel} space-y-4`} aria-labelledby='refund-detail-heading'>
      <div className='flex flex-wrap items-center justify-between gap-2'><h2 ref={detailHeading} tabIndex={-1} id='refund-detail-heading' className='min-w-0 break-all text-lg font-bold'>Yêu cầu {request.code}</h2><span className='rounded-full bg-suncare-100 px-3 py-1 text-sm font-semibold'>{statuses[request.status]}</span></div>
      <dl className='grid gap-3 text-sm sm:grid-cols-2'><div><dt className='text-clinical-muted'>Người bệnh</dt><dd className='break-words font-semibold'>{request.patientName} · {request.patientCode}</dd></div><div><dt className='text-clinical-muted'>Lý do</dt><dd>{reasons[request.reason] || request.reason}</dd></div><div><dt className='text-clinical-muted'>Hóa đơn</dt><dd className='break-all'>{request.invoiceCode}</dd></div><div><dt className='text-clinical-muted'>Khoản thu nguồn</dt><dd className='break-all'>{request.paymentCode} · {money(request.paymentAmount)}</dd></div></dl>
      <dl className='grid gap-3 border-y border-clinical-border py-4 sm:grid-cols-3'>{[['Cần hoàn', request.amount], ['Đã hoàn', request.refundedAmount], ['Còn phải hoàn', request.remainingAmount]].map(([label, value]) => <div key={label}><dt className='text-sm text-clinical-muted'>{label}</dt><dd className='mt-1 break-words text-xl font-bold tabular-nums'>{money(value)}</dd></div>)}</dl>
      {request.status === 'REQUESTED' && <div><p className='mb-3 text-sm'>Bắt đầu xử lý để kiểm tra khoản hoàn. Thao tác này chưa ghi nhận chi tiền.</p><Button variant='primary' disabled={locked || view.stale} onClick={() => execute('start')}>Bắt đầu xử lý</Button></div>}
      {request.status === 'PROCESSING' && <form className='space-y-4' onSubmit={(event) => { event.preventDefault(); if (valid && !locked) setConfirm(true) }}>
        <p className='text-sm'>Phương thức: <strong>Tiền mặt</strong>. Chỉ ghi nhận sau khi đã giao tiền và có biên nhận ký nhận.</p>
        <div className='grid gap-4 sm:grid-cols-2'><div><label htmlFor='refund-amount' className='mb-1 block text-sm font-medium'>Số tiền đã chi (VND) *</label><input id='refund-amount' inputMode='numeric' autoComplete='off' className={input} value={amount} maxLength={19} disabled={locked || view.stale} aria-invalid={Boolean(amount && amountError)} aria-describedby='refund-amount-help' onChange={(event) => { setAmount(event.target.value); setPaid(false) }} /><p id='refund-amount-help' className={`mt-1 text-xs ${amount && amountError ? 'text-clinical-danger' : 'text-clinical-muted'}`}>{amount ? amountError || money(amount) : 'Có thể ghi nhận từng phần, không vượt số còn phải hoàn.'}</p></div><div><label htmlFor='refund-reference' className='mb-1 block text-sm font-medium'>Mã phiếu biên nhận có ký nhận *</label><input id='refund-reference' className={input} value={reference} maxLength={150} disabled={locked || view.stale} onChange={(event) => { setReference(event.target.value); setPaid(false) }} autoComplete='off' /><p className='mt-1 text-xs text-clinical-muted'>Tối đa 150 ký tự. Giữ phiếu ký nhận để đối soát.</p></div></div>
        <label className='flex items-start gap-3 text-sm'><input type='checkbox' checked={paid} disabled={locked || view.stale} onChange={(event) => setPaid(event.target.checked)} className='mt-1 size-5 shrink-0 accent-suncare-600' /><span>Tôi xác nhận đã giao đúng số tiền mặt trên và có biên nhận ký nhận.</span></label>
        <Button ref={confirmButton} type='submit' variant='primary' disabled={locked || !valid}>Kiểm tra khoản chi</Button>
      </form>}
      {request.status === 'COMPLETED' && <p className='text-sm font-semibold text-clinical-success'>Đã hoàn đủ. Lịch sử chi chỉ được xem.</p>}
      <div className='border-t border-clinical-border pt-4'><h3 className='font-semibold'>Lịch sử chi hoàn</h3>{!view.data.refunds.length ? <p className='mt-2 text-sm text-clinical-muted'>Chưa có khoản chi được ghi nhận.</p> : <ul className='mt-2 divide-y divide-clinical-border'>{view.data.refunds.map((refund) => <li key={refund.id} className='space-y-1 py-3 text-sm'><p className='break-words font-semibold'>{money(refund.amount)} · {refund.code}</p><p className='break-words'>Biên nhận: {refund.externalReference}</p><p>{time(refund.refundedAt)} · {refund.processedByName || 'Thu ngân'} · Tiền mặt</p></li>)}</ul>}</div>
    </section>}
    <CashierRefundConfirm open={confirm} amount={!amountError && amount ? money(amount) : ''} reference={reference.trim()} onCancel={closeConfirm} onConfirm={() => execute('refunds')} />
  </section>
}
