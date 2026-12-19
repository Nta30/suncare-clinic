import Notification from '../../components/ui/Notification'
import { useEffect, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faMoneyBill, faFileInvoice, faRotateRight } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { getCashierDashboard } from '../../services/cashierDashboardApi'

const money = value => new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }).format(BigInt(value))
const time = value => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'short', timeStyle: 'short' }).format(new Date(value))
const date = value => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'short' }).format(new Date(`${value}T00:00:00+07:00`))
const panel = 'min-w-0 rounded-2xl border border-clinical-border bg-white p-4 sm:p-5'
const input = 'min-h-11 rounded-lg border border-clinical-border-strong bg-white px-3 py-2 text-sm'
const today = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Saigon', year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date())
const methodLabel = method => ({ CASH: 'Tiền mặt', MOMO: 'MoMo', SEPAY: 'Chuyển khoản SePay' }[method] || method)

export default function CashierDashboard({ onSessionExpired, onNavigate }) {
  const [form, setForm] = useState(() => ({ from: today(), to: today() }))
  const [query, setQuery] = useState(() => ({ from: today(), to: today(), page: 1 }))
  const [revision, setRevision] = useState(0)
  const [state, setState] = useState({ loading: true })
  const history = useRef(null)
  useEffect(() => {
    const controller = new AbortController()
    getCashierDashboard(query, controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ data })
    }).catch(error => {
      if (controller.signal.aborted) return
      if (error.status === 401) onSessionExpired(error.message)
      else setState({ error: error.message })
    })
    return () => controller.abort()
  }, [query, revision, onSessionExpired])
  function refresh() { setState({ loading: true }); setRevision(value => value + 1) }
  function apply(next) { setState({ loading: true }); setQuery(next) }
  const data = state.data
  function showHistory() { history.current?.focus(); history.current?.scrollIntoView({ block: 'start' }) }
  return <section className='w-full min-w-0 space-y-5' aria-labelledby='cashier-dashboard-title'>
    <header className='flex flex-wrap items-end justify-between gap-4'><div><p className='text-xs font-semibold text-suncare-700'>Thu ngân · Tổng quan thanh toán</p><h1 id='cashier-dashboard-title' className='mt-1 text-2xl font-bold'>Dashboard thu ngân</h1><p className='mt-2 text-sm text-clinical-muted'>Công nợ hiện tại và giao dịch thanh toán đã xác nhận.</p></div><Button onClick={refresh} disabled={state.loading}><FontAwesomeIcon icon={faRotateRight} aria-hidden='true' />Làm mới</Button></header>
    <form className={`${panel} flex flex-wrap items-end gap-3`} onSubmit={event => { event.preventDefault(); apply({ ...form, page: 1 }) }}>
      <label className='grid gap-1 text-sm'>Từ ngày<input type='date' className={input} value={form.from} onChange={event => setForm({ ...form, from: event.target.value })} required /></label>
      <label className='grid gap-1 text-sm'>Đến ngày<input type='date' className={input} value={form.to} onChange={event => setForm({ ...form, to: event.target.value })} required /></label>
      <Button type='submit' disabled={state.loading}>Áp dụng</Button><Button onClick={() => { const next = { from: today(), to: today() }; setForm(next); apply({ ...next, page: 1 }) }} disabled={state.loading}>Hôm nay</Button>
      <p className='w-full text-xs text-clinical-muted'>Tối đa 93 ngày Việt Nam. Lọc giao dịch và thống kê phương thức; công nợ hiện tại tính mọi ngày, thực thu hôm nay giữ nguyên ngày hôm nay.</p>
    </form>
    {state.loading && <p className={panel} role='status'>Đang tải Dashboard thu ngân...</p>}
    {state.error && <Notification as='div' type='error' inline className={panel} role='alert'><p className='mb-3 text-clinical-danger'>{state.error}</p><Button onClick={refresh}>Thử lại</Button></Notification>}
    {data && <>
      <div className='grid gap-3 min-[375px]:grid-cols-2 xl:grid-cols-4'>{[
        ['Hóa đơn chờ thanh toán', String(data.pendingCount), 'Mọi ngày · gồm thanh toán một phần', faFileInvoice],
        ['Thực thu hôm nay', money(data.todayReceived), `Các khoản thu đã xác nhận · ${date(data.today)}`, faMoneyBill],
        ['Thanh toán một phần', String(data.partialCount), 'Còn phải thu và đã có phân bổ ròng', faFileInvoice],
        ['Tổng còn phải thu', money(data.outstanding), 'Dòng còn hiệu lực, hóa đơn đã phát hành · mọi ngày', faMoneyBill],
      ].map(([label, value, description, icon], index) => <article className={panel} key={label}><div className='flex items-start justify-between gap-2'><h2 className='text-sm text-clinical-muted'>{label}</h2><FontAwesomeIcon icon={icon} aria-hidden='true' className='rounded-lg bg-suncare-100 p-2 text-suncare-700' /></div><p data-testid={`cashier-kpi-${index}`} className='my-3 break-words text-2xl font-bold tabular-nums'>{value}</p><p className='text-xs text-clinical-muted'>{description}</p></article>)}</div>
      <div className='grid items-start gap-5 xl:grid-cols-[minmax(0,1.7fr)_minmax(0,1fr)]'><div className='min-w-0 space-y-5'>
        <section className={panel}><h2 className='text-lg font-bold'>Hóa đơn cần xử lý</h2><p className='mt-1 text-xs text-clinical-muted'>Tối đa 8 hóa đơn còn phải thu lâu nhất, mọi ngày. Số đã phân bổ không phải tổng tiền thực thu.</p>
          {data.invoices.length === 0 ? <p className='py-7 text-sm text-clinical-muted'>Không có hóa đơn còn phải thu.</p> : <div className='mt-4 overflow-x-auto' role='region' tabIndex={0} aria-label='Hóa đơn cần xử lý'><table className='w-full min-w-[680px] text-left text-sm'><thead className='text-xs text-clinical-muted'><tr>{['Hóa đơn / bệnh nhân', 'Phải thu', 'Đã phân bổ ròng', 'Còn lại', 'Thao tác'].map(label => <th scope='col' className='p-2' key={label}>{label}</th>)}</tr></thead><tbody className='divide-y divide-clinical-border'>{data.invoices.map(invoice => <tr key={invoice.id}><td className='p-2'><p className='font-semibold'>{invoice.code}</p><p className='mt-1 text-xs text-clinical-muted'>{invoice.patientName}</p></td><td className='p-2 tabular-nums'>{money(invoice.amount)}</td><td className='p-2 tabular-nums'>{money(invoice.paid)}</td><td className='p-2 font-semibold tabular-nums'>{money(invoice.due)}</td><td className='p-2'><Button aria-label={`Mở hóa đơn ${invoice.code}`} onClick={() => onNavigate({ id: invoice.id })}>Mở</Button></td></tr>)}</tbody></table></div>}
        </section>
        <section className={panel} aria-labelledby='cashier-history-title'><h2 id='cashier-history-title' ref={history} tabIndex={-1} className='scroll-mt-4 text-lg font-bold'>Lịch sử giao dịch</h2><p className='mt-1 text-xs text-clinical-muted'>Mới nhất trước · chỉ khoản thu đã xác nhận trong kỳ {date(data.from)}–{date(data.to)}.</p>
          {data.transactions.length === 0 ? <p className='py-7 text-sm text-clinical-muted'>Không có giao dịch đã xác nhận trong kỳ.</p> : <div className='mt-4 overflow-x-auto' role='region' tabIndex={0} aria-label='Giao dịch gần đây'><table className='w-full min-w-[680px] text-left text-sm'><thead className='text-xs text-clinical-muted'><tr>{['Giao dịch / thời gian', 'Hóa đơn', 'Phương thức', 'Thực thu', 'Đã phân bổ'].map(label => <th scope='col' key={label} className='p-2'>{label}</th>)}</tr></thead><tbody className='divide-y divide-clinical-border'>{data.transactions.map(receipt => <tr key={receipt.id}><td className='p-2'><p>{receipt.code}</p><p className='mt-1 text-xs text-clinical-muted'>{time(receipt.paidAt)}</p></td><td className='p-2'><button className='min-h-11 text-suncare-700 underline' onClick={() => onNavigate({ id: receipt.invoiceId })}>{receipt.invoiceCode}</button></td><td className='p-2'>{methodLabel(receipt.method)}</td><td className='p-2 tabular-nums'>{money(receipt.amount)}</td><td className='p-2 tabular-nums'>{money(receipt.allocated)}</td></tr>)}</tbody></table></div>}
          <div className='mt-4 flex flex-wrap items-center justify-between gap-2 text-sm'><Button disabled={data.page <= 1} onClick={() => apply({ ...query, page: data.page - 1 })}>Trang trước</Button><span>{data.transactionCount} giao dịch · Trang {data.page}</span><Button disabled={data.page * 10 >= data.transactionCount} onClick={() => apply({ ...query, page: data.page + 1 })}>Trang sau</Button></div>
        </section>
      </div><aside className='min-w-0 space-y-5'>
        <section className={panel}><h2 className='text-lg font-bold'>Thao tác nhanh</h2><div className='mt-3 grid gap-2'>{[['Tra cứu hóa đơn', 'ALL'], ['Thu tiền', 'PENDING'], ['In hóa đơn', 'ALL']].map(([label, status]) => <button key={label} className='min-h-11 rounded-xl border border-clinical-border p-3 text-left font-semibold hover:bg-suncare-50' onClick={() => onNavigate({ status })}>{label}</button>)}<Button onClick={showHistory}>Lịch sử giao dịch</Button></div><p className='mt-3 text-xs text-clinical-muted'>In hóa đơn mở tra cứu để chọn chứng từ và dùng chức năng in hiện có. Không tự tạo QR hoặc ghi nhận khoản thu.</p></section>
        <section className={panel}><h2 className='text-lg font-bold'>Thực thu theo phương thức</h2><p className='mt-1 text-xs text-clinical-muted'>Trong kỳ đã áp dụng · VND</p>{data.methods.length === 0 ? <p className='py-6 text-sm text-clinical-muted'>Chưa có khoản thu trong kỳ.</p> : <ul className='mt-3 divide-y divide-clinical-border'>{data.methods.map(method => <li key={method.method} className='space-y-1 py-3'><p className='font-semibold'>{methodLabel(method.method)} · {method.count} giao dịch</p><p className='break-words text-lg font-bold tabular-nums'>{money(method.received)}</p><p className='text-xs text-clinical-muted'>Đã phân bổ: {money(method.allocated)}</p></li>)}</ul>}
          <dl className='mt-3 space-y-2 border-t border-clinical-border pt-3 text-sm'><div><dt>Thực thu trong kỳ</dt><dd data-testid='cashier-period-received' className='font-bold'>{money(data.received)}</dd></div><div><dt>Đã phân bổ từ khoản thu trong kỳ</dt><dd data-testid='cashier-period-allocated'>{money(data.allocated)}</dd></div><div><dt>Chưa phân bổ</dt><dd>{money((BigInt(data.received) - BigInt(data.allocated)).toString())}</dd></div></dl>
          <p className='mt-3 text-xs text-clinical-muted'>Thực thu là tiền đã xác nhận, không thay bằng giá trị hóa đơn hay xem tiền chưa phân bổ là doanh thu dịch vụ. Số liệu tại lần tải gần nhất.</p>
        </section>
      </aside></div>
    </>}
  </section>
}
