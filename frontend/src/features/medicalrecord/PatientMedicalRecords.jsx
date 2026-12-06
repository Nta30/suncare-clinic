import Notification from '../../components/ui/Notification'
import { useCallback, useEffect, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faArrowLeft, faChevronRight, faFlask, faFilePrescription, faMagnifyingGlass, faRotateRight } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { ClinicalImageGallery } from '../clinical/ClinicalResultImages'
import { getMedicalRecords, getMedicalRecord, getMedicalRecordImages, readMedicalRecordImage } from '../../services/patientMedicalRecordApi'

const card = 'min-w-0 rounded-2xl border border-clinical-border bg-white p-4 shadow-sm sm:p-5'
const input = 'min-h-11 rounded-xl border border-clinical-border-strong bg-white px-3 py-2 text-sm text-clinical-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-suncare-700'
const tabs = [['overview', 'Tổng quan'], ['diagnosis', 'Chẩn đoán'], ['orders', 'Chỉ định CLS'], ['results', 'Kết quả CLS'], ['rx', 'Đơn thuốc']]
const time = value => value ? new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'short', timeStyle: 'short' }).format(new Date(value)) : 'Chưa ghi nhận'
const orderLabels = { PENDING_PAYMENT: 'Chờ thanh toán', READY: 'Sẵn sàng thực hiện', QUEUED: 'Đang chờ', ACCEPTED: 'Đã tiếp nhận', IN_PROGRESS: 'Đang thực hiện', COMPLETED: 'Hoàn thành', CANCELLED: 'Đã hủy' }

function route() {
  const params = new URLSearchParams(window.location.hash.split('?')[1] || '')
  return { id: params.get('encounter') || '', tab: tabs.some(([key]) => key === params.get('tab')) ? params.get('tab') : 'overview',
    search: params.get('search') || '', filter: params.get('filter') || 'ALL', page: params.get('page') || '1' }
}
function navigate(value) {
  const params = new URLSearchParams({ search: value.search, filter: value.filter, page: String(value.page) })
  if (value.id) { params.set('encounter', value.id); params.set('tab', value.tab) }
  window.location.hash = `medical-records?${params}`
}
function Empty({ children }) { return <p className='rounded-xl border border-dashed border-clinical-border bg-white p-7 text-center text-sm text-clinical-muted'>{children}</p> }
function Text({ children }) { return <p className='whitespace-pre-wrap break-words text-sm leading-6'>{children || 'Chưa ghi nhận.'}</p> }
function Badge({ children, positive = true }) { return <span className={`inline-flex shrink-0 rounded-full border px-3 py-1 text-xs font-semibold ${positive ? 'border-clinical-success/25 bg-clinical-leaf-soft text-clinical-success' : 'border-clinical-border bg-clinical-canvas text-clinical-muted'}`}>{children}</span> }
function ErrorState({ error, onRetry }) { return <Notification as='div' type='error' inline role='alert' className={`${card} space-y-3`}><p className='text-sm text-clinical-danger'>{error}</p><Button onClick={onRetry}>Thử tải lại</Button></Notification> }

function RecordHeader({ item, list = false, onOpen }) {
  return <article className={card}>
    <div className='flex flex-wrap items-center justify-between gap-3'><div className='min-w-0'><p className='text-[11px] font-semibold tracking-wide text-clinical-muted'>MÃ LƯỢT KHÁM</p><p className='break-all text-sm font-bold text-suncare-900'>{item.encounterCode}</p></div><Badge>Đã hoàn tất</Badge></div>
    <div className='mt-3 space-y-1 border-t border-clinical-border pt-3'><h2 className='text-lg font-bold text-suncare-900'>{item.specialtyName}</h2><p className='text-sm'>Ngày khám: {time(item.visitedAt)}</p><p className='text-sm text-clinical-muted'>Bác sĩ: {item.doctorName} · {item.departmentName}</p></div>
    {list && <><p className='mt-3 break-words text-sm'>Chẩn đoán: {item.primaryDiagnosis || 'Chưa ghi nhận chẩn đoán được công bố.'}</p><div className='mt-3 flex flex-wrap items-center justify-between gap-3'><div className='flex flex-wrap gap-4 text-xs text-clinical-muted'><span><FontAwesomeIcon icon={faFlask} className='mr-2' />{item.orderCount} chỉ định CLS</span><span><FontAwesomeIcon icon={faFilePrescription} className='mr-2' />{item.prescriptionCount ? 'Có đơn thuốc' : 'Không có đơn thuốc đã phát hành'}</span></div><button type='button' id={`emr-open-${item.encounterId}`} onClick={onOpen} aria-label={`Xem chi tiết ${item.encounterCode}`} className='inline-flex min-h-11 items-center gap-2 font-semibold text-suncare-700 hover:underline'>Xem chi tiết <FontAwesomeIcon icon={faChevronRight} /></button></div></>}
  </article>
}

function ResultImages({ encounterId, resultId, onSessionExpired }) {
  const [state, setState] = useState({ loading: true })
  const [revision, setRevision] = useState(0)
  const fail = useCallback(error => { if (error.status === 401) onSessionExpired(error.message) }, [onSessionExpired])
  const readImage = useCallback((fileId, signal) => readMedicalRecordImage(encounterId, resultId, fileId, signal), [encounterId, resultId])
  useEffect(() => {
    const controller = new AbortController()
    getMedicalRecordImages(encounterId, resultId, controller.signal).then(files => { if (!controller.signal.aborted) setState({ files }) }).catch(error => {
      if (!controller.signal.aborted) { fail(error); setState({ error: error.message }) }
    })
    return () => controller.abort()
  }, [encounterId, resultId, revision, fail])
  if (state.loading) return <p role='status' className='text-sm text-clinical-muted'>Đang tải danh sách ảnh...</p>
  if (state.error) return <ErrorState error={state.error} onRetry={() => { setState({ loading: true }); setRevision(value => value + 1) }} />
  return <ClinicalImageGallery files={state.files} readImage={readImage} onError={fail} />
}

function DetailPanel({ data, tab, onSessionExpired }) {
  const { encounter, clinical, orders, results, prescriptions } = data
  if (tab === 'overview') return <><h2 className='text-lg font-bold text-suncare-900'>Thông tin khám bệnh</h2><dl className='mt-3 divide-y divide-clinical-border'>{[
    ['Ngày khám', time(encounter.visitedAt)], ['Hoàn tất', time(encounter.completedAt)], ['Bác sĩ phụ trách', encounter.doctorName], ['Chuyên khoa', encounter.specialtyName],
    ['Khoa', encounter.departmentName], ['Hình thức khám', 'Trực tiếp'], ['Chẩn đoán', encounter.primaryDiagnosis || 'Chưa ghi nhận'], ['Lý do khám', clinical.notes.chiefComplaint || 'Chưa ghi nhận']
  ].map(([label, value]) => <div key={label} className='flex flex-col justify-between gap-1 py-3 text-sm sm:flex-row sm:gap-6'><dt className='shrink-0 text-clinical-muted'>{label}</dt><dd className='min-w-0 whitespace-pre-wrap break-words font-semibold sm:text-right'>{value}</dd></div>)}</dl></>
  if (tab === 'diagnosis') return <div className='space-y-5'><h2 className='text-lg font-bold text-suncare-900'>Chẩn đoán và điều trị</h2>{clinical.diagnoses.length ? clinical.diagnoses.filter(item => item.diagnosisType === 'FINAL').map(item => <section key={item.id} className='space-y-2'><p className='text-xs text-clinical-muted'>Chẩn đoán xác định · {item.isPrimary ? 'Bệnh chính' : 'Bệnh kèm theo'}</p><h3 className='break-words font-semibold'>{item.description}</h3><Text>{[item.diagnosisCode, item.diagnosisName].filter(Boolean).join(' · ')}</Text></section>) : <Empty>Chưa có chẩn đoán được công bố.</Empty>}<section className='space-y-2 border-t border-clinical-border pt-4'><h3 className='font-semibold'>Hướng điều trị</h3><Text>{clinical.notes.treatmentPlan}</Text></section><section className='space-y-2'><h3 className='font-semibold'>Lời dặn và hẹn tái khám</h3><Text>{clinical.notes.followupNote}</Text></section></div>
  if (tab === 'orders') return <><h2 className='mb-3 text-lg font-bold text-suncare-900'>Chỉ định cận lâm sàng</h2>{orders.length ? <ul className='divide-y divide-clinical-border'>{orders.map(order => <li key={order.id} className='flex flex-wrap items-center gap-3 py-4'><FontAwesomeIcon icon={faFlask} className='text-suncare-700' /><div className='min-w-0 flex-1 basis-40'><h3 className='break-words font-semibold'>{order.serviceName}</h3><p className='break-all text-xs text-clinical-muted'>{order.code}</p><p className='text-xs text-clinical-muted'>{order.resultType === 'IMAGING' ? 'Chẩn đoán hình ảnh' : 'Xét nghiệm'} · {time(order.orderedAt)}</p></div><Badge positive={order.status === 'COMPLETED'}>{orderLabels[order.status] || 'Chưa xác định'}</Badge></li>)}</ul> : <Empty>Lượt khám này không có chỉ định cận lâm sàng.</Empty>}</>
  if (tab === 'results') return <div className='space-y-6'><h2 className='text-lg font-bold text-suncare-900'>Kết quả cận lâm sàng</h2>{results.length ? results.map(result => <section key={result.id} aria-label={`Kết quả ${result.serviceName}`} className='space-y-3 border-t border-clinical-border pt-4'><div className='flex flex-wrap items-center justify-between gap-3'><h3 className='min-w-0 break-words font-semibold'>{result.serviceName}</h3><Badge>Đã phát hành</Badge></div><p className='text-xs text-clinical-muted'>Phiên bản {result.versionNo} · {time(result.publishedAt)}</p>{result.values.length > 0 && <div role='region' aria-label={`Chỉ số ${result.serviceName}`} tabIndex={0} className='max-w-full overflow-x-auto'><table className='w-full text-left text-sm'><thead className='bg-clinical-canvas text-suncare-900'><tr>{['Chỉ số', 'Kết quả', 'Đơn vị', 'Khoảng tham chiếu', 'Đánh giá'].map(label => <th key={label} className='whitespace-nowrap border-b border-clinical-border p-3 font-semibold'>{label}</th>)}</tr></thead><tbody>{result.values.map((value, index) => <tr key={index}>{[value.analyteName, value.numericValue ?? value.textValue ?? '—', value.unit || '—', value.referenceText || '—', ({ NORMAL: 'Bình thường', LOW: 'Thấp', HIGH: 'Cao', CRITICAL: 'Nguy cấp' })[value.abnormalFlag] || '—'].map((value, cell) => <td key={cell} className='border-b border-clinical-border p-3 align-top'>{value}</td>)}</tr>)}</tbody></table></div>}{result.description && <div><h4 className='text-sm font-semibold'>Mô tả / Báo cáo</h4><Text>{result.description}</Text></div>}{result.conclusion && <div><h4 className='text-sm font-semibold'>Kết luận</h4><Text>{result.conclusion}</Text></div>}<ResultImages encounterId={encounter.encounterId} resultId={result.id} onSessionExpired={onSessionExpired} /></section>) : <Empty>Chưa có kết quả cận lâm sàng được công bố.</Empty>}</div>
  return <div className='space-y-5'><h2 className='text-lg font-bold text-suncare-900'>Đơn thuốc đã phát hành</h2>{prescriptions.length ? prescriptions.map(rx => <section key={rx.id} className='space-y-3 border-t border-clinical-border pt-4'><div className='flex flex-wrap items-center justify-between gap-3'><h3 className='break-all font-semibold'>{rx.code}</h3><Badge>Đã phát hành</Badge></div><p className='text-xs text-clinical-muted'>{time(rx.issuedAt)}</p><ol className='divide-y divide-clinical-border'>{rx.items.map((item, index) => <li key={index} className='space-y-1 py-3'><h4 className='break-words font-semibold'>{index + 1}. {item.drugName} {item.strength}</h4><Text>{[`${item.dose}${item.doseUnit ? ` ${item.doseUnit}` : ''}`, item.route, item.frequency, `${item.durationDays} ngày`].filter(Boolean).join(' · ')}</Text><p className='text-sm'>Số lượng: {item.quantity} {item.dispensingUnit || item.unit}</p>{item.instruction && <Text>{item.instruction}</Text>}</li>)}</ol>{rx.instruction && <div className='rounded-xl bg-clinical-canvas p-3'><h4 className='text-sm font-semibold'>Lời dặn trên đơn</h4><Text>{rx.instruction}</Text></div>}</section>) : <Empty>Không có đơn thuốc đã phát hành trong lượt khám này.</Empty>}</div>
}

export default function PatientMedicalRecords({ onSessionExpired }) {
  const [query, setQuery] = useState(route)
  const [search, setSearch] = useState(query.search)
  const [revision, setRevision] = useState(0)
  const [loaded, setState] = useState({ loading: true })
  const dataKey = JSON.stringify([query.id, query.search, query.filter, query.page])
  const state = loaded.key === dataKey ? loaded : { loading: true }
  const timer = useRef(null)
  const heading = useRef(null)
  const lastOpened = useRef(null)
  useEffect(() => {
    function change() { window.clearTimeout(timer.current); const next = route(); setQuery(next); setSearch(next.search) }
    window.addEventListener('hashchange', change)
    return () => { window.removeEventListener('hashchange', change); window.clearTimeout(timer.current) }
  }, [])
  useEffect(() => {
    const controller = new AbortController()
    const operation = query.id ? getMedicalRecord(query.id, controller.signal) : getMedicalRecords({ search: query.search, filter: query.filter, page: query.page }, controller.signal)
    operation.then(data => {
      if (!controller.signal.aborted) { setState({ key: dataKey, data }); if (query.id) heading.current?.focus({ preventScroll: true }); else lastOpened.current && document.getElementById(`emr-open-${lastOpened.current}`)?.focus({ preventScroll: true }) }
    }).catch(error => {
      if (!controller.signal.aborted) { if (error.status === 401) onSessionExpired(error.message); setState({ key: dataKey, error: error.message }) }
    })
    return () => controller.abort()
  }, [query.id, query.search, query.filter, query.page, dataKey, revision, onSessionExpired])
  function go(next) { navigate({ ...query, ...next }) }
  function refresh() { setState({ loading: true }); setRevision(value => value + 1) }
  function selectTab(tab) { navigate({ ...query, tab }) }
  function tabKeys(event, index) {
    const next = event.key === 'ArrowRight' ? (index + 1) % tabs.length : event.key === 'ArrowLeft' ? (index + tabs.length - 1) % tabs.length : event.key === 'Home' ? 0 : event.key === 'End' ? tabs.length - 1 : null
    if (next == null) return
    event.preventDefault(); selectTab(tabs[next][0]); document.getElementById(`emr-tab-${tabs[next][0]}`)?.focus()
  }
  return <div className='min-w-0 space-y-5'>
    <header className='flex flex-wrap items-end justify-between gap-4 border-b border-clinical-border pb-5'><div><p className='mb-1 text-sm font-semibold text-suncare-700'>Hồ sơ y tế · Thông tin cá nhân</p><h1 ref={heading} tabIndex={-1} className='text-3xl font-bold tracking-tight text-suncare-900'>{query.id ? 'Chi tiết lượt khám' : 'Lịch sử khám bệnh'}</h1><p className='mt-2 text-sm text-clinical-muted'>Tra cứu chẩn đoán, kết quả cận lâm sàng và đơn thuốc của bạn.</p></div><Button onClick={refresh} disabled={state.loading}><FontAwesomeIcon icon={faRotateRight} />Tải lại hồ sơ</Button></header>
    {query.id ? <button type='button' onClick={() => go({ id: '', tab: 'overview' })} className='inline-flex min-h-11 items-center gap-2 font-semibold text-suncare-700 hover:underline'><FontAwesomeIcon icon={faArrowLeft} />Quay lại lịch sử khám</button> : <form aria-label='Tìm và lọc lịch sử khám' className='flex flex-wrap items-end gap-3' onSubmit={event => { event.preventDefault(); window.clearTimeout(timer.current); go({ search: search.trim(), page: '1' }) }}><label className='min-w-0 basis-full sm:max-w-xl sm:flex-1'><span className='mb-1 block text-sm font-semibold'>Tìm lượt khám</span><span className='relative block'><FontAwesomeIcon icon={faMagnifyingGlass} className='absolute top-3.5 left-3 text-clinical-muted' /><input type='search' value={search} maxLength={100} onChange={event => { const value = event.target.value; setSearch(value); window.clearTimeout(timer.current); timer.current = window.setTimeout(() => go({ search: value.trim(), page: '1' }), 350) }} placeholder='Tìm theo bác sĩ, chuyên khoa, mã lượt khám...' className={`${input} w-full pl-10`} /></span></label><label className='w-full sm:w-auto'><span className='mb-1 block text-sm font-semibold'>Lọc lịch sử khám</span><select aria-label='Lọc lịch sử khám' className={`${input} w-full sm:min-w-52`} value={query.filter} onChange={event => { window.clearTimeout(timer.current); go({ search: search.trim(), filter: event.target.value, page: '1' }) }}><option value='ALL'>Tất cả lượt khám</option><option value='WITH_CLS'>Có chỉ định CLS</option><option value='WITHOUT_CLS'>Không có chỉ định CLS</option><option value='WITH_PRESCRIPTION'>Có đơn thuốc đã phát hành</option></select></label><Button type='submit'>Tìm kiếm</Button></form>}
    {state.loading && <p role='status' className={card}>Đang tải hồ sơ y tế...</p>}
    {state.error && <ErrorState error={state.error} onRetry={refresh} />}
    {state.data && (query.id ? <><RecordHeader item={state.data.encounter} /><div role='tablist' aria-label='Nội dung hồ sơ' className='flex max-w-full gap-5 overflow-x-auto border-b border-clinical-border'>{tabs.map(([key, label], index) => <button type='button' role='tab' id={`emr-tab-${key}`} aria-controls={`emr-panel-${query.tab}`} aria-selected={query.tab === key} tabIndex={query.tab === key ? 0 : -1} key={key} onClick={() => selectTab(key)} onKeyDown={event => tabKeys(event, index)} className={`min-h-12 shrink-0 border-b-3 px-1 py-3 text-sm font-semibold ${query.tab === key ? 'border-suncare-400 text-suncare-700' : 'border-transparent text-clinical-muted hover:text-suncare-700'}`}>{label}</button>)}</div><section key={`${query.id}-${revision}`} id={`emr-panel-${query.tab}`} role='tabpanel' aria-labelledby={`emr-tab-${query.tab}`} tabIndex={0} className={`${card} min-h-56`}><DetailPanel data={state.data} tab={query.tab} onSessionExpired={onSessionExpired} /></section></> : <><p role='status' className='text-sm text-clinical-muted'>{state.data.totalElements} lượt khám · Chỉ hiển thị hồ sơ đã hoàn tất.</p>{state.data.items.length ? <div className='grid gap-3'>{state.data.items.map(item => <div key={item.encounterId}><RecordHeader item={item} list onOpen={() => { lastOpened.current = item.encounterId; go({ id: String(item.encounterId), tab: 'overview' }); window.scrollTo(0, 0) }} /></div>)}</div> : <Empty>{query.search || query.filter !== 'ALL' ? 'Không tìm thấy lượt khám phù hợp.' : 'Bạn chưa có hồ sơ khám đã hoàn tất.'}</Empty>}{state.data.totalPages > 1 && <nav aria-label='Phân trang lịch sử khám' className='flex flex-wrap items-center justify-end gap-3'><Button disabled={state.data.page <= 1} onClick={() => go({ page: String(state.data.page - 1) })}>Trang trước</Button><span className='text-sm'>Trang {state.data.page}/{state.data.totalPages}</span><Button disabled={state.data.page >= state.data.totalPages} onClick={() => go({ page: String(state.data.page + 1) })}>Trang sau</Button></nav>}</>)}
  </div>
}
