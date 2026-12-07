import Notification from '../../components/ui/Notification'
import { showToast } from '../../services/toast'
import { cloneElement, useCallback, useEffect, useId, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faArrowLeft, faChevronRight, faCircleCheck, faNotesMedical, faRotateRight } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import EncounterClinical from './EncounterClinical'
import EncounterPatientHeader from './EncounterPatientHeader'
import EncounterInvoices from './EncounterInvoices'
import EncounterCompletion from './EncounterCompletion'
import EncounterPrescriptions from '../prescription/EncounterPrescriptions'
import EncounterClinicalOrders from '../clinical/EncounterClinicalOrders'
import EncounterClinicalResults from '../clinical/EncounterClinicalResults'
import { doctorWorkflow, encounterSteps } from '../clinical/clinicalOrderState'
import PatientEncounterHistory from './PatientEncounterHistory'
import EncounterBookingSymptoms from './EncounterBookingSymptoms'
import { getClinicalOrders, getClinicalResults, getEncounterBillingSummary, getEncounterWorklist, getEncounter, startEncounter, savePatientHistory, savePatientAllergy } from '../../services/encounterApi'

const inputClass = 'mt-1 min-h-11 w-full rounded-lg border border-clinical-border-strong bg-white px-3 py-2 text-sm text-clinical-ink focus-visible:outline-2 focus-visible:outline-suncare-700 disabled:bg-clinical-canvas'
const historyTypes = { PERSONAL: 'Bản thân', FAMILY: 'Gia đình', SURGERY: 'Phẫu thuật' }
const severities = { UNKNOWN: 'Chưa xác định', MILD: 'Nhẹ', MODERATE: 'Vừa', SEVERE: 'Nặng' }
const statuses = { PLANNED: 'Chưa bắt đầu', IN_PROGRESS: 'Đang khám', WAITING_CLS: 'Chờ cận lâm sàng', COMPLETED: 'Đã hoàn tất', CANCELLED: 'Đã hủy', NO_SHOW: 'Vắng mặt' }
const completionBlockLabels = {
  history: 'Tiền sử bệnh lý đang sửa: lưu hoặc bỏ nội dung.',
  allergy: 'Tiền sử dị ứng đang sửa: lưu hoặc bỏ nội dung.',
  notes: 'Ghi chú khám chưa lưu: chọn “Lưu hồ sơ khám”.',
  vitals: 'Sinh hiệu đang soạn: lưu lần đo hoặc bỏ số đo chưa lưu.',
  'diagnosis-PRELIMINARY': 'Chẩn đoán sơ bộ đang soạn: lưu hoặc chọn “Bỏ chỉnh sửa” trong Khám lâm sàng.',
  'diagnosis-FINAL': 'Chẩn đoán xác định đang soạn: lưu hoặc chọn “Bỏ chỉnh sửa” trong Chẩn đoán và điều trị.',
  prescription: 'Đơn thuốc đang soạn hoặc chờ xác minh: kiểm tra mục Đơn thuốc ngoại trú.',
  invoice: 'Hóa đơn đang được xử lý: chờ thao tác kết thúc.',
  'clinical-order': 'Chỉ định CLS đang soạn hoặc chờ xác minh: lưu, bỏ nội dung hoặc thử lại tại mục CLS.',
  'clinical-request': 'Dữ liệu khám đang tải, đang lưu hoặc tải lỗi: kiểm tra thông báo và thử lại dữ liệu khám.',
  'clinical-review': 'Review CLS đang soạn hoặc chờ xác minh: lưu, kiểm tra hoặc bỏ nhận xét tại mục Cận lâm sàng.',
  'clinical-cancel': 'Đang kiểm tra hoặc xác minh hủy CLS. Xử lý trong hộp thoại hủy trước khi tiếp tục.',
}
const today = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Saigon', year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date())
const time = (value) => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', hour: '2-digit', minute: '2-digit' }).format(new Date(value))
const dateTime = (value) => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'short', timeStyle: 'short' }).format(new Date(value))
const snapshotText = (value) => (value || '').replace(/^(PERSONAL|FAMILY|SURGERY):/gm, (_, type) => `${historyTypes[type]}:`).replace(/\[(UNKNOWN|MILD|MODERATE|SEVERE)\]/g, (_, severity) => `[${severities[severity]}]`)

function ErrorBox({ message, onRetry }) {
  return <Notification as='div' type='error' inline role='alert' className='space-y-3 rounded-xl border border-clinical-danger/40 bg-white p-4'><p className='text-sm text-clinical-danger'>{message}</p>{onRetry && <Button onClick={onRetry}>Tải lại</Button>}</Notification>
}

function Field({ label, error, children }) {
  const id = useId()
  return <div className='min-w-0 text-sm'><label htmlFor={id} className='block font-semibold'>{label}</label>{cloneElement(children, { id })}{error && <p className='mt-1 text-clinical-danger'>{error}</p>}</div>
}

function HistorySection({ kind, items, editable, busy, onSave, onDirtyChange, allergenOptions = [], compact = false }) {
  const allergy = kind === 'allergy'
  const initial = allergy ? { allergenId: '', otherNote: '', reaction: '', severity: 'UNKNOWN', isActive: true } : { historyType: 'PERSONAL', description: '', isActive: true }
  const [form, setForm] = useState(initial)
  const [editing, setEditing] = useState(null)
  const [errors, setErrors] = useState({})
  const [message, setMessage] = useState('')
  const editorRef = useRef(null)
  function change(event) {
    const { name, value, checked, type } = event.target
    setForm((previous) => ({ ...previous, [name]: type === 'checkbox' ? checked : value, ...(name === 'allergenId' ? { otherNote: '' } : {}) }))
    onDirtyChange(kind, true)
    setErrors((previous) => ({ ...previous, [name]: undefined }))
    setMessage('')
  }
  function reset() {
    setForm(initial)
    setEditing(null)
    setErrors({})
    setMessage('')
    onDirtyChange(kind, false)
  }
  function edit(item) {
    if (editorRef.current) editorRef.current.open = true
    setEditing(item)
    setForm(allergy ? { allergenId: item.allergenId == null ? 'OTHER' : String(item.allergenId), otherNote: item.otherNote || '', reaction: item.reaction || '', severity: item.severity, isActive: item.isActive } : { historyType: item.historyType, description: item.description, isActive: item.isActive })
    setErrors({})
    setMessage('')
    onDirtyChange(kind, false)
  }
  async function submit(event) {
    event.preventDefault()
    const required = allergy ? (form.allergenId === 'OTHER' ? 'otherNote' : 'allergenId') : 'description'
    if (!form[required].trim()) { setErrors({ [required]: 'Không được để trống.' }); return }
    const data = allergy ? { ...form, allergenId: form.allergenId === 'OTHER' ? null : Number(form.allergenId), otherNote: form.allergenId === 'OTHER' ? form.otherNote.trim() : null } : form
    const result = await onSave(kind, editing?.id, { ...data, ...(editing ? { version: editing.version } : {}) })
    if (result.ok) { reset(); setMessage('Đã lưu thông tin.') }
    else setErrors(result.fieldErrors || {})
  }
  return <section className={compact ? 'min-w-0 space-y-4 border-t border-clinical-border p-4' : 'min-w-0 space-y-4 rounded-xl border border-clinical-border bg-white p-4 sm:p-5'} aria-labelledby={`${kind}-title`}>
    <h2 id={`${kind}-title`} className='text-lg font-bold'>{allergy ? 'Dị ứng hiện tại' : 'Tiền sử hiện tại'}</h2>
    {allergy && <p className='text-sm text-clinical-muted'>Mỗi chất là một dòng riêng với phản ứng và mức độ tương ứng. Có thể lưu thêm nhiều chất cho cùng bệnh nhân.</p>}
    {items.length === 0 ? <p className='text-sm text-clinical-muted'>Chưa ghi nhận thông tin {allergy ? 'dị ứng' : 'tiền sử'}. Điều này chưa xác nhận bệnh nhân không có {allergy ? 'dị ứng' : 'tiền sử'}.</p> : <ul className='divide-y divide-clinical-border'>{items.map((item) => <li key={item.id} className='py-3 first:pt-0'>
      <div className='flex flex-wrap items-start justify-between gap-2'><div className='min-w-0 flex-1'><p className='break-words font-semibold'>{allergy ? (item.allergenId == null ? 'Chất khác / chưa đối chiếu danh mục' : `${item.allergenCode} · ${item.substance}`) : historyTypes[item.historyType]}</p>
        {allergy && item.otherNote && <p className='mt-1 whitespace-pre-wrap break-words text-sm'>{item.otherNote}</p>}
        <p className='mt-1 whitespace-pre-wrap break-words text-sm'>{allergy ? `${severities[item.severity]}${item.reaction ? ` · ${item.reaction}` : ''}` : item.description}</p>
        <p className={`mt-1 text-xs font-semibold ${item.isActive ? 'text-clinical-leaf' : 'text-clinical-muted'}`}>{item.isActive ? 'Đang áp dụng' : 'Đã ngừng áp dụng'}</p>
      </div>{editable && <Button disabled={busy} onClick={() => edit(item)}>Sửa</Button>}</div>
    </li>)}</ul>}
    {editable && <details ref={editorRef} className='encounter-fold'><summary className='cursor-pointer text-sm font-semibold'>Ghi nhận / cập nhật {allergy ? 'dị ứng' : 'tiền sử'}</summary><form onSubmit={submit} className='mt-3 space-y-3 border-t border-clinical-border pt-4'>
      <h3 className='text-sm font-bold'>{editing ? 'Chỉnh sửa thông tin' : `Thêm ${allergy ? 'dị ứng' : 'tiền sử'}`}</h3>
      <fieldset disabled={busy} className='space-y-3'>
        {allergy ? <>
          <Field label='Chất gây dị ứng *' error={errors.allergenId}><select name='allergenId' value={form.allergenId} onChange={change} required className={inputClass} aria-invalid={Boolean(errors.allergenId)}>
            <option value=''>Chọn mã và tên chất</option>
            {allergenOptions.map((option) => <option key={option.id} value={option.id} disabled={items.some((item) => item.isActive && item.allergenId === option.id && item.id !== editing?.id)}>{option.code} · {option.name}</option>)}
            {editing?.allergenId != null && !allergenOptions.some((item) => item.id === editing.allergenId) && <option value={editing.allergenId}>{editing.allergenCode} · {editing.substance} (đã ngừng trong danh mục)</option>}
            <option value='OTHER'>Chất khác / chưa có trong danh mục</option>
          </select></Field>
          {allergenOptions.length === 0 && <p className='text-sm text-clinical-muted'>Danh mục chưa có chất đang áp dụng. Người quản lý danh mục có thể bổ sung tại “Chất gây dị ứng”.</p>}
          {form.allergenId === 'OTHER' && <Field label='Ghi rõ chất chưa có trong danh mục *' error={errors.otherNote}><textarea name='otherNote' value={form.otherNote} onChange={change} maxLength={1000} required rows={2} className={inputClass} aria-invalid={Boolean(errors.otherNote)} /></Field>}
          <Field label='Phản ứng' error={errors.reaction}><textarea name='reaction' value={form.reaction} onChange={change} maxLength={1000} rows={2} className={inputClass} aria-invalid={Boolean(errors.reaction)} /></Field>
          <Field label='Mức độ *' error={errors.severity}><select name='severity' value={form.severity} onChange={change} className={inputClass}>{Object.entries(severities).map(([code, label]) => <option key={code} value={code}>{label}</option>)}</select></Field>
        </> : <>
          <Field label='Loại tiền sử *' error={errors.historyType}><select name='historyType' value={form.historyType} onChange={change} className={inputClass}>{Object.entries(historyTypes).map(([code, label]) => <option key={code} value={code}>{label}</option>)}</select></Field>
          <Field label='Nội dung *' error={errors.description}><textarea name='description' value={form.description} onChange={change} maxLength={2000} required rows={3} className={inputClass} aria-invalid={Boolean(errors.description)} /></Field>
        </>}
        <label className='flex min-h-11 items-center gap-2 text-sm'><input type='checkbox' name='isActive' checked={form.isActive} onChange={change} className='h-4 w-4 accent-suncare-700' />Đang áp dụng</label>
        {errors.version && <Notification as='p' type='error' inline role='alert' className='text-sm text-clinical-danger'>{errors.version}</Notification>}
        <div className='flex flex-wrap gap-2'><Button type='submit' variant='primary'>{busy ? 'Đang lưu...' : allergy && !editing ? 'Lưu và thêm chất khác' : 'Lưu thông tin'}</Button><Button onClick={reset}>{editing ? 'Bỏ chỉnh sửa' : 'Xóa nội dung chưa lưu'}</Button></div>
      </fieldset>
    </form></details>}
    {message && <Notification as='p' type='success' role='status' className='text-sm font-semibold text-clinical-success'>{message}</Notification>}
  </section>
}

function EncounterPanel({ encounterId, onSessionExpired, onChanged, onGuardChange, onCompleted, initialSection }) {
  const [activeSection, setActiveSection] = useState('clinical')
  const [state, setState] = useState({ loading: true })
  const [reload, setReload] = useState(0)
  const [busy, setBusy] = useState(false)
  const [actionError, setActionError] = useState('')
  const [message, setMessage] = useState('')
  const [present, setPresent] = useState(false)
  const [startPending, setStartPending] = useState(false)
  const starting = useRef(false)
  const [dirty, setDirty] = useState({})
  const navigationLocked = Object.values(dirty).some(Boolean)
  const [completionLocked, setCompletionLocked] = useState(false)
  const [billingRevision, setBillingRevision] = useState(0)
  const [clsRequested, setClsRequested] = useState(false)
  const [hasCls, setHasCls] = useState(false)
  const [publishedResults, setPublishedResults] = useState(null)
  const resultsLoaded = useCallback((items) => { setPublishedResults(items); setBillingRevision(value => value + 1) }, [])
  const [workflow, setWorkflow] = useState(null)
  const [workflowError, setWorkflowError] = useState('')
  const [showInvoices, setShowInvoices] = useState(false)
  const restored = useRef(false)
  const previouslyPaid = useRef(false)
  const encounterSections = workflow
    ? encounterSteps(clsRequested || hasCls || workflow.hasOrders, { ...workflow, showInvoices })
    : [['clinical', 'Khám lâm sàng']]
  const treatmentAllowed = Boolean(workflow?.treatmentReady)
  const openInvoices = () => {
    if (navigationLocked || startPending || completionLocked) return
    setShowInvoices(true)
    setActiveSection('invoices')
  }
  const orderPresence = useCallback((value) => setHasCls(value), [])
  function activateOrders() {
    if (startPending || completionLocked) {
      showToast('Đang xử lý lượt khám. Vui lòng chờ thao tác hoàn tất trước khi thêm chỉ định CLS.', 'warning')
      return
    }
    if (navigationLocked) {
      const reasons = Object.entries(dirty).filter(([, value]) => value)
        .map(([kind]) => completionBlockLabels[kind] || 'Có nội dung chưa lưu: lưu hoặc bỏ chỉnh sửa.')
      showToast(`Chưa thể mở chỉ định CLS. ${reasons.join(' ')}`, 'warning')
      return
    }
    setClsRequested(true)
    setActiveSection('orders')
  }
  function removeOrdersStep() {
    setClsRequested(false)
    setActiveSection('clinical')
  }
  const orderCreated = useCallback(() => setBillingRevision((value) => value + 1), [])
  const messageRef = useRef(null)
  const hasUnsaved = Object.values(dirty).some(Boolean)
  const onDirtyChange = useCallback((kind, value) => {
    setDirty((previous) => previous[kind] === value ? previous : { ...previous, [kind]: value })
  }, [])
  useEffect(() => { onGuardChange(hasUnsaved || busy || completionLocked || startPending) }, [hasUnsaved, busy, completionLocked, startPending, onGuardChange])
  useEffect(() => {
    if (!startPending) return undefined
    const warn = (event) => { event.preventDefault(); event.returnValue = '' }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [startPending])
  useEffect(() => {
    if (hasUnsaved || busy || startPending || completionLocked) return undefined
    let active = true
    let reading = false
    async function loadWorkflow() {
      if (reading) return
      reading = true
      try {
        const [orders, results, billing, encounter] = await Promise.all([
          getClinicalOrders(encounterId), getClinicalResults(encounterId), getEncounterBillingSummary(encounterId), getEncounter(encounterId)
        ])
        if (!active) return
        const next = doctorWorkflow(encounterId, orders, results, billing)
        if (next.paid && !previouslyPaid.current) setShowInvoices(false)
        previouslyPaid.current = next.paid
        setWorkflow(next)
        setWorkflowError('')
        setState({ data: encounter })
        const sections = encounterSteps(clsRequested || next.hasOrders, { ...next, showInvoices })
        const preferred = initialSection === 'orders' && next.hasOrders ? 'orders' : next.hasOrders ? (next.treatmentReady && encounter.encounter.status !== 'WAITING_CLS' ? 'treatment' : 'orders') : 'clinical'
        const restoring = !restored.current
        setActiveSection(current => restoring || !sections.some(([code]) => code === current) ? preferred : current)
        restored.current = true
      } catch (error) {
        if (!active) return
        setWorkflow(null)
        setActiveSection('clinical')
        setWorkflowError(error.message)
        if (error.status === 401) onSessionExpired(error.message)
      } finally { reading = false }
    }
    loadWorkflow()
    const timer = window.setInterval(loadWorkflow, 10000)
    return () => { active = false; window.clearInterval(timer) }
  }, [encounterId, billingRevision, activeSection, hasUnsaved, busy, startPending, completionLocked, clsRequested, showInvoices, onSessionExpired, initialSection])
  const sectionIndex = encounterSections.findIndex(([code]) => code === activeSection)
  function moveSection(offset) {
    const next = encounterSections[sectionIndex + offset]
    if (!next || completionLocked || startPending || navigationLocked) return
    setActiveSection(next[0])
    window.requestAnimationFrame(() => document.getElementById(`encounter-tab-${next[0]}`)?.focus())
  }
  function navigateSection(event, index) {
    if (startPending || navigationLocked) return
    let next
    if (event.key === 'ArrowRight') next = (index + 1) % encounterSections.length
    else if (event.key === 'ArrowLeft') next = (index + encounterSections.length - 1) % encounterSections.length
    else if (event.key === 'Home') next = 0
    else if (event.key === 'End') next = encounterSections.length - 1
    else return
    event.preventDefault()
    setActiveSection(encounterSections[next][0])
    document.getElementById(`encounter-tab-${encounterSections[next][0]}`)?.focus()
  }
  useEffect(() => {
    let active = true
    getEncounter(encounterId).then((data) => { if (active) setState({ data }) }).catch((error) => {
      if (!active) return
      if (error.status === 401) onSessionExpired(error.message)
      else setState({ error: error.message })
    })
    return () => { active = false }
  }, [encounterId, reload, onSessionExpired])
  function refresh() {
    setState({ loading: true })
    setActionError('')
    setMessage('')
    setPresent(false)
    setDirty({})
    setReload((value) => value + 1)
  }
  async function save(kind, itemId, data) {
    if (busy) return { ok: false }
    setBusy(true)
    setActionError('')
    setMessage('')
    try {
      const result = kind === 'allergy' ? await savePatientAllergy(encounterId, itemId, data) : await savePatientHistory(encounterId, itemId, data)
      setState({ data: result })
      return { ok: true }
    } catch (error) {
      if (error.status === 401) onSessionExpired(error.message)
      else setActionError(error.status === 409 ? `${error.message} Chọn “Tải lại hồ sơ” để lấy dữ liệu mới; nội dung chưa lưu sẽ được bỏ.` : error.message)
      return { ok: false, fieldErrors: error.fieldErrors }
    } finally { setBusy(false) }
  }
  async function begin() {
    if (starting.current || completionLocked || (!startPending && (!present || busy || hasUnsaved))) return
    starting.current = true
    const resuming = state.data.encounter.status === 'WAITING_CLS'
    setStartPending(true)
    setBusy(true)
    setActionError('')
    setMessage('')
    try {
      const started = await startEncounter(encounterId)
      if (started.encounterId !== encounterId || started.status !== 'IN_PROGRESS' || !Number.isFinite(Date.parse(started.startedAt))) throw new Error('Chưa xác minh được trạng thái tiếp tục khám.')
      // Preserve the successful command result even if refreshing the remaining profile fails.
      setState((previous) => ({ data: { ...previous.data, encounter: { ...previous.data.encounter, status: started.status }, snapshot: previous.data.snapshot || { historyText: started.historyText, allergyText: started.allergyText, recordedAt: started.startedAt } } }))
      setStartPending(false)
      setPresent(false)
      if (resuming && workflow?.treatmentReady) setActiveSection('treatment')
      setMessage(resuming ? 'Đã tiếp tục khám. Giữ nguyên bản chốt tiền sử/dị ứng đầu lượt khám.' : started.replayed ? 'Lượt khám đã được bắt đầu trước đó; giữ nguyên bản chốt.' : 'Đã bắt đầu khám và chốt tiền sử/dị ứng.')
      window.requestAnimationFrame(() => messageRef.current?.focus({ preventScroll: true }))
      onChanged()
    } catch (error) {
      if (error.status === 401) onSessionExpired(error.message)
      else {
        if ([400, 403, 404, 409, 422].includes(error.status)) setStartPending(false)
        setActionError(error.status ? error.message : 'Chưa xác minh được trạng thái khám. Hồ sơ tạm khóa; thử lại cùng thao tác để lấy trạng thái từ máy chủ.')
      }
    } finally { starting.current = false; setBusy(false) }
  }
  if (state.loading) return <p role='status' className='p-5'>Đang tải hồ sơ tiền sử/dị ứng...</p>
  if (state.error) return <ErrorBox message={state.error} onRetry={refresh} />
  const data = state.data
  const item = data.encounter
  const activeAllergies = data.allergies.filter((allergy) => allergy.isActive)
  const sidebar = <>
    <EncounterBookingSymptoms key={item.appointmentId} appointmentId={item.appointmentId} onSessionExpired={onSessionExpired} />
    <details open className='encounter-fold rounded-xl border border-clinical-border bg-white'><summary className='cursor-pointer p-4 text-sm font-bold'>Tiền sử bệnh lý</summary><HistorySection key={`history-${reload}`} kind='history' items={data.histories} editable={data.editable} busy={busy} onSave={save} onDirtyChange={onDirtyChange} compact /></details>
    <details open className='encounter-fold rounded-xl border border-clinical-border bg-white'><summary className='cursor-pointer p-4 text-sm font-bold'>Tiền sử dị ứng</summary><HistorySection key={`allergy-${reload}`} kind='allergy' items={data.allergies} editable={data.editable} busy={busy} onSave={save} onDirtyChange={onDirtyChange} allergenOptions={data.allergenOptions} compact /></details>
    <details className='encounter-fold rounded-xl border border-clinical-border bg-white'><summary className='cursor-pointer p-4 text-sm font-bold'>Lịch sử khám bệnh</summary><div className='min-w-0 p-3'><PatientEncounterHistory encounterId={encounterId} active onSessionExpired={onSessionExpired} /></div></details>
    <details open={item.status === 'PLANNED'} className='encounter-fold rounded-xl border border-clinical-border bg-white'><summary className='cursor-pointer p-4 text-sm font-bold'>Bản chốt hồ sơ đầu lượt khám</summary><div className='space-y-3 border-t border-clinical-border p-4 text-sm'>
      {data.snapshot ? <><p className='text-xs text-clinical-muted'>Chốt lúc {dateTime(data.snapshot.recordedAt)} · Chỉ đọc</p><h3 className='font-semibold'>Tiền sử bệnh lý</h3><p className='whitespace-pre-wrap break-words'>{snapshotText(data.snapshot.historyText) || 'Chưa ghi nhận tại thời điểm chốt.'}</p><h3 className='font-semibold'>Tiền sử dị ứng</h3><p className='whitespace-pre-wrap break-words'>{snapshotText(data.snapshot.allergyText) || 'Chưa ghi nhận tại thời điểm chốt.'}</p></> : <p className='text-clinical-muted'>Chưa có bản chốt. Kiểm tra tiền sử và dị ứng trước khi bắt đầu khám.</p>}
      {item.status === 'PLANNED' && data.editable && <div className='space-y-3 border-t border-clinical-border pt-3'><label className='flex min-h-11 items-start gap-2'><input type='checkbox' checked={present} onChange={(event) => setPresent(event.target.checked)} disabled={busy} className='mt-1 h-4 w-4 shrink-0 accent-suncare-700' />Tôi xác nhận người bệnh đã có mặt và đã kiểm tra tiền sử/dị ứng.</label>{hasUnsaved && <p className='text-clinical-warning'>Lưu hoặc bỏ nội dung tiền sử/dị ứng đang sửa trước khi bắt đầu khám.</p>}<Button variant='primary' disabled={!present || busy || hasUnsaved} onClick={begin}>Bắt đầu khám và chốt thông tin</Button></div>}
    </div></details>
  </>
  return <div className='encounter-workspace min-w-0 space-y-4'>
    <EncounterPatientHeader patientName={item.patientName} status={statuses[item.status] || item.status} allergies={activeAllergies}>
      <div className='flex flex-wrap items-start justify-between gap-3'><div className='flex min-w-0 items-start gap-3'><span className='grid h-11 w-11 shrink-0 place-items-center rounded-full bg-clinical-leaf-soft text-clinical-leaf'><FontAwesomeIcon icon={faNotesMedical} /></span><div className='min-w-0'><h2 className='break-words text-xl font-bold'>{item.patientName}</h2><p className='mt-1 break-words text-xs text-clinical-muted'>Người bệnh: {item.patientCode} · Lượt khám: {item.encounterCode}</p></div></div><span className='rounded-full bg-clinical-leaf-soft px-3 py-1 text-xs font-bold text-clinical-success'>{statuses[item.status] || item.status}</span></div>
      <dl className='grid grid-cols-2 gap-3 border-t border-clinical-border pt-3 text-sm sm:grid-cols-3'><div><dt className='text-xs text-clinical-muted'>Chuyên khoa</dt><dd className='break-words font-semibold'>{item.specialtyName}</dd></div><div><dt className='text-xs text-clinical-muted'>Phòng khám</dt><dd className='break-words font-semibold'>{item.roomName}</dd></div><div><dt className='text-xs text-clinical-muted'>Ngày và ca khám</dt><dd className='text-xs'>{dateTime(item.startsAt)} – {time(item.endsAt)}</dd></div></dl>
      <Notification as='div' type='warning' inline className={`rounded-lg px-3 py-2 text-sm ${activeAllergies.length ? 'bg-suncare-100 text-clinical-warning' : 'bg-clinical-canvas text-clinical-muted'}`} role={activeAllergies.length ? 'note' : undefined}><p className='font-semibold'>{activeAllergies.length ? 'Cảnh báo dị ứng' : 'Chưa ghi nhận thông tin dị ứng đang áp dụng'}</p>{activeAllergies.length > 0 ? <ul className='mt-1 max-h-16 space-y-1 overflow-y-auto text-xs'>{activeAllergies.map((allergy) => <li key={allergy.id} className='break-words'>{allergy.substance || allergy.otherNote || 'Chất chưa đối chiếu'} · {severities[allergy.severity]}{allergy.reaction ? ` · ${allergy.reaction}` : ''}</li>)}</ul> : <p className='mt-1 text-xs'>Cần khai thác trực tiếp; không đồng nghĩa không có dị ứng.</p>}</Notification>
      <div className='flex flex-wrap items-center justify-between gap-2 text-xs'><p className='text-clinical-muted'>Viện phí khám bệnh</p><button type='button' disabled={startPending || completionLocked || navigationLocked} onClick={openInvoices} className='min-h-9 rounded-lg border border-clinical-border px-3 font-semibold hover:bg-suncare-50 disabled:opacity-50'>Xem viện phí</button></div>
      {!data.editable && <p className='text-xs text-clinical-muted'>Lượt khám chỉ đọc.</p>}
    </EncounterPatientHeader>
    {item.status === 'WAITING_CLS' && data.editable && workflow?.treatmentReady && <section aria-label='Tiếp tục lượt khám' className='space-y-3 rounded-xl border border-clinical-border bg-white p-4 sm:p-5'>
      <h2 className='font-bold'>Tiếp tục khám sau khi chờ CLS</h2>
      <p className='text-sm text-clinical-muted'>Bác sĩ chủ động tiếp tục đánh giá người bệnh. Bản chốt đầu lượt khám được giữ nguyên.</p>
      <label className='flex min-h-11 items-start gap-2 text-sm'><input type='checkbox' checked={present} onChange={(event) => setPresent(event.target.checked)} disabled={busy || startPending || completionLocked} className='mt-1 h-4 w-4 shrink-0 accent-suncare-700' />Tôi xác nhận người bệnh đã có mặt để tiếp tục khám.</label>
      {hasUnsaved && <p className='text-sm text-clinical-warning'>Lưu hoặc bỏ nội dung đang soạn trước khi tiếp tục khám.</p>}
      <Button variant='primary' onClick={begin} disabled={busy || completionLocked || (!startPending && (!present || hasUnsaved))} aria-busy={busy}>{busy ? 'Đang tiếp tục…' : startPending ? 'Thử lại tiếp tục khám' : 'Tiếp tục khám'}</Button>
    </section>}
    {item.status === 'PLANNED' && startPending && !busy && <Button onClick={begin}>Thử lại bắt đầu khám</Button>}
    {workflowError && <ErrorBox message={workflowError} onRetry={() => setBillingRevision(value => value + 1)} />}
    {actionError && <ErrorBox message={actionError} onRetry={!hasUnsaved && !startPending && !busy ? refresh : undefined} />}
    {message && <Notification as='p' type='success' ref={messageRef} tabIndex={-1} role='status' className='rounded-lg border border-clinical-success/30 bg-white p-3 text-sm font-semibold text-clinical-success'>{message}</Notification>}
    <div role='tablist' aria-label='Các mục trong lượt khám' className={`grid gap-2 rounded-2xl border border-clinical-border bg-clinical-canvas p-2 ${encounterSections.length === 4 ? 'grid-cols-2 sm:grid-cols-4' : 'grid-cols-3'}`}>
      {encounterSections.map(([code, label], index) => <button type='button' key={code} role='tab' id={`encounter-tab-${code}`} aria-controls={`encounter-panel-${code}`} aria-selected={activeSection === code} tabIndex={activeSection === code ? 0 : -1} disabled={startPending || completionLocked || (navigationLocked && activeSection !== code)} onClick={() => { if (!navigationLocked && !completionLocked) setActiveSection(code) }} onKeyDown={(event) => navigateSection(event, index)} className={`min-h-14 rounded-xl border px-2 py-3 text-xs font-semibold sm:text-sm disabled:cursor-not-allowed disabled:opacity-50 ${activeSection === code ? 'border-suncare-700 bg-suncare-100 text-suncare-900' : 'border-clinical-border bg-white text-clinical-muted hover:bg-suncare-50'}`}>{label}</button>)}
    </div>
      <EncounterClinical key={`${encounterId}-${item.status}`} encounterId={encounterId} onSessionExpired={onSessionExpired} section={activeSection} locked={completionLocked || startPending || Boolean(dirty['clinical-cancel'])} sidebar={sidebar} onGuardChange={onDirtyChange} onActivateOrders={activateOrders} treatmentAllowed={treatmentAllowed} onWorkflowChange={orderCreated}
        footerProps={{ sections: encounterSections, onMove: moveSection, navigationLocked: navigationLocked || !workflow, completion: <EncounterCompletion encounterId={encounterId} patientName={item.patientName} encounterCode={item.encounterCode} encounterStatus={item.status}
          blockers={[...Object.entries(dirty).filter(([, value]) => value).map(([kind]) => completionBlockLabels[kind] || 'Có nội dung đang soạn.'), ...(busy ? ['Tiền sử/dị ứng đang lưu: chờ thao tác kết thúc.'] : [])]}
          onLockChange={setCompletionLocked} onCompleted={onCompleted} onSessionExpired={onSessionExpired} disabled={startPending || busy || !data.editable} /> }}
        prescriptions={<EncounterPrescriptions key={encounterId} encounterId={encounterId} active={activeSection === 'treatment'} writable={data.editable && item.status === 'IN_PROGRESS'} onSessionExpired={onSessionExpired} allergies={activeAllergies} onGuardChange={onDirtyChange} printDisabled={navigationLocked || startPending || completionLocked} />}
        orders={<><EncounterClinicalOrders key={encounterId} encounterId={encounterId} active={activeSection === 'orders'} writable={data.editable && ['IN_PROGRESS', 'WAITING_CLS'].includes(item.status)} onSessionExpired={onSessionExpired} onGuardChange={onDirtyChange} onCreated={orderCreated} onPresenceChange={orderPresence} onRemoveStep={removeOrdersStep} results={publishedResults} cancellationDisabled={navigationLocked} onOpenInvoices={openInvoices} />
          <EncounterClinicalResults key={`results-${encounterId}`} encounterId={encounterId} active={activeSection === 'orders'} writable={data.editable && ['IN_PROGRESS', 'WAITING_CLS'].includes(item.status)} onSessionExpired={onSessionExpired} onGuardChange={onDirtyChange} onLoaded={resultsLoaded} /></>}
        invoices={<EncounterInvoices encounterId={encounterId} revision={billingRevision} active={activeSection === 'invoices'} writable={data.editable && ['IN_PROGRESS', 'WAITING_CLS'].includes(item.status)} onSessionExpired={onSessionExpired} onGuardChange={onDirtyChange} onChanged={orderCreated} />} />
  </div>
}
export default function DoctorEncounters({ onSessionExpired, initialEntry }) {
  const [filters, setFilters] = useState(() => ({ date: initialEntry?.date || today(), status: initialEntry?.status || 'ALL', search: '', pageSize: 10 }))
  const [query, setQuery] = useState(() => ({ date: initialEntry?.date || today(), status: initialEntry?.status || 'ALL', search: '', pageSize: 10, page: 1 }))
  const [state, setState] = useState({ loading: true, data: [] })
  const [reload, setReload] = useState(0)
  const [selected, setSelected] = useState(initialEntry?.id || null)
  const [guarded, setGuarded] = useState(false)
  const [toast, setToast] = useState('')
  useEffect(() => {
    if (!toast) return undefined
    const timer = window.setTimeout(() => setToast(''), 8000)
    return () => window.clearTimeout(timer)
  }, [toast])
  function completed(result) {
    setSelected(null)
    setGuarded(false)
    setToast(`Đã hoàn tất lượt khám lúc ${dateTime(result.completedAt)}.`)
    refresh()
  }
  const completionToast = toast && <Notification as='div' type='success' role='status' className='fixed right-4 top-4 z-50 flex max-w-[calc(100%-2rem)] items-center gap-3 rounded-xl border border-clinical-success/30 bg-white px-4 py-3 text-sm font-semibold text-clinical-success shadow-lg'><FontAwesomeIcon icon={faCircleCheck} aria-hidden='true' />{toast}</Notification>
  const searchTimer = useRef(null)
  useEffect(() => () => window.clearTimeout(searchTimer.current), [])
  useEffect(() => {
    let active = true
    getEncounterWorklist(query).then((result) => { if (active) setState({ ...result, data: result.items }) }).catch((error) => {
      if (!active) return
      if (error.status === 401) onSessionExpired(error.message)
      else setState({ data: [], error: error.message })
    })
    return () => { active = false }
  }, [query, reload, onSessionExpired])
  function refresh() {
    window.clearTimeout(searchTimer.current)
    setState({ loading: true, data: [] })
    if (filters.date) setQuery({ ...filters, search: filters.search.trim(), page: filters.search.trim() === query.search ? query.page : 1 })
    setReload((value) => value + 1)
  }
  function applyFilters(next) {
    window.clearTimeout(searchTimer.current)
    if (!next.date) return
    setState({ loading: true, data: [] })
    setQuery({ ...next, search: next.search.trim(), page: 1 })
  }
  function changeFilter(name, value) {
    const next = { ...filters, [name]: value }
    setFilters(next)
    window.clearTimeout(searchTimer.current)
    if (name === 'search') searchTimer.current = window.setTimeout(() => applyFilters(next), 350)
    else applyFilters(next)
  }
  function clearFilters() {
    const next = { ...filters, status: 'ALL', search: '' }
    setFilters(next)
    applyFilters(next)
  }
  function goToPage(page) {
    window.clearTimeout(searchTimer.current)
    setState({ loading: true, data: [] })
    setQuery((previous) => filters.date ? { ...filters, search: filters.search.trim(), page: filters.search.trim() === previous.search ? page : 1 } : { ...previous, page })
  }
  if (selected != null) {
    return <section className='w-full space-y-4 text-clinical-ink' aria-label='Chi tiết lượt khám'>
      <Button disabled={guarded} onClick={() => setSelected(null)}><FontAwesomeIcon icon={faArrowLeft} aria-hidden='true' />Quay lại danh sách lượt khám</Button>
      <EncounterPanel key={selected} encounterId={selected} initialSection={initialEntry?.section} onSessionExpired={onSessionExpired} onChanged={refresh} onGuardChange={setGuarded} onCompleted={completed} />
    </section>
  }
  return <section className='w-full space-y-5 text-clinical-ink' aria-labelledby='encounter-page-title'>
    {completionToast}
    <header><h1 id='encounter-page-title' className='flex items-center gap-2 text-2xl font-bold'><FontAwesomeIcon icon={faNotesMedical} className='text-clinical-leaf' />Danh sách lượt khám trực tiếp</h1><p className='mt-1 text-sm text-clinical-muted'>Chọn Chi tiết để xem hồ sơ và thực hiện khám.</p></header>
    <form onSubmit={(event) => { event.preventDefault(); applyFilters(filters) }} className='space-y-3 rounded-xl border border-clinical-border bg-white p-4' aria-label='Tìm và lọc lượt khám'>
      <div className='grid items-end gap-3 sm:grid-cols-2 xl:grid-cols-[auto_auto_minmax(15rem,1fr)_auto]'>
        <Field label='Ngày khám'><input type='date' required value={filters.date} onChange={(event) => changeFilter('date', event.target.value)} className={inputClass} /></Field>
        <Field label='Trạng thái lượt khám'><select value={filters.status} onChange={(event) => changeFilter('status', event.target.value)} className={inputClass}><option value='ALL'>Tất cả trạng thái</option>{Object.entries(statuses).map(([code, label]) => <option value={code} key={code}>{label}</option>)}</select></Field>
        <Field label='Tìm bệnh nhân hoặc lượt khám'><input type='search' value={filters.search} onChange={(event) => changeFilter('search', event.target.value)} placeholder='Tên, mã bệnh nhân, mã lượt khám hoặc lịch hẹn' maxLength={100} aria-describedby='encounter-search-help' className={inputClass} /></Field>
        <Field label='Số dòng mỗi trang'><select value={filters.pageSize} onChange={(event) => changeFilter('pageSize', Number(event.target.value))} className={inputClass}>{[10, 20, 50].map((size) => <option key={size} value={size}>{size} dòng</option>)}</select></Field>
      </div>
      <p id='encounter-search-help' className='text-xs text-clinical-muted'>Tìm trong ngày khám đã chọn. Tên hỗ trợ không dấu, không phân biệt hoa thường; có thể nhập một phần mã.</p>
      <div className='flex flex-wrap gap-2'><Button onClick={clearFilters}>Xóa lọc trạng thái/từ khóa</Button><Button onClick={refresh}><FontAwesomeIcon icon={faRotateRight} aria-hidden='true' />Tải lại</Button></div>
    </form>
    {state.loading && <p role='status' className='p-4 text-sm'>Đang tải lượt khám...</p>}
    {state.error && <ErrorBox message={state.error} onRetry={refresh} />}
    {!state.loading && !state.error && <p role='status' className='text-sm text-clinical-muted'>{state.totalElements === 0 ? 'Không tìm thấy lượt khám phù hợp. Hãy kiểm tra ngày, đổi từ khóa hoặc xóa bộ lọc.' : `${state.totalElements} lượt khám · Hiển thị ${(state.page - 1) * state.pageSize + 1}–${Math.min(state.page * state.pageSize, state.totalElements)}`}</p>}
    {!state.loading && !state.error && state.data.length > 0 && <ul className='divide-y divide-clinical-border rounded-xl border border-clinical-border bg-white' aria-label='Danh sách lượt khám'>{state.data.map((item) => <li key={item.encounterId} className='grid min-w-0 items-center gap-4 p-4 sm:p-5 lg:grid-cols-[minmax(0,1.3fr)_minmax(0,1fr)_minmax(0,1fr)_auto]'>
      <div className='min-w-0'><p className='break-words font-bold'>{item.patientName}</p><p className='mt-1 break-all text-sm text-clinical-muted'>Bệnh nhân: {item.patientCode}</p><p className='mt-1 break-all text-sm'>Lượt khám: {item.encounterCode}</p></div>
      <div className='min-w-0 text-sm'><p className='font-semibold'>{time(item.startsAt)} – {time(item.endsAt)}</p><p className='mt-1 break-words'>{item.roomName}</p><p className='mt-1 break-words text-clinical-muted'>{item.specialtyName}</p></div>
      <p className='text-sm font-semibold'>{statuses[item.status] || item.status}</p>
      <Button className='justify-self-start lg:justify-self-end' onClick={() => setSelected(item.encounterId)} aria-label={`Xem chi tiết lượt khám ${item.encounterCode} của ${item.patientName}`}>Chi tiết<FontAwesomeIcon icon={faChevronRight} aria-hidden='true' /></Button>
    </li>)}</ul>}
    {!state.loading && !state.error && state.totalPages > 1 && <nav className='flex flex-wrap items-center justify-between gap-3' aria-label='Phân trang lượt khám'>
      <p className='text-sm'>Trang {state.page} / {state.totalPages}</p>
      <div className='flex flex-wrap gap-2'><Button disabled={state.page <= 1} onClick={() => goToPage(1)}>Đầu</Button><Button disabled={state.page <= 1} onClick={() => goToPage(state.page - 1)}>Trước</Button><Button disabled={state.page >= state.totalPages} onClick={() => goToPage(state.page + 1)}>Sau</Button><Button disabled={state.page >= state.totalPages} onClick={() => goToPage(state.totalPages)}>Cuối</Button></div>
    </nav>}
  </section>
}
