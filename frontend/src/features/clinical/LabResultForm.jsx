import Notification from '../../components/ui/Notification'
import { useCallback, useEffect, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faCircleCheck } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { getLabResult, getLabResultConfiguration, saveLabResultDraft } from '../../services/labApi'
import ClinicalResultImages from './ClinicalResultImages'
import LabResultReview from './LabResultReview'
import styles from './LabResultForm.module.css'

const flags = { NORMAL: 'Bình thường', LOW: 'Thấp', HIGH: 'Cao', CRITICAL: 'Nguy cấp' }
const numericPattern = /^-?\d{1,12}(?:\.\d{1,6})?$/

function draftFrom(result) {
  return {
    description: result?.description || '',
    conclusion: result?.conclusion || '',
    values: Object.fromEntries((result?.values || []).map((value) => [value.analyteId, String(value.numericValue ?? value.textValue ?? '')]))
  }
}

function ResultFlag({ saved, value, numeric }) {
  const original = String(saved?.numericValue ?? saved?.textValue ?? '')
  const unchanged = numeric && numericPattern.test(value) && numericPattern.test(original)
    ? normalizeNumber(value) === normalizeNumber(original) : value === original
  const flag = unchanged ? saved?.abnormalFlag : null
  return <span className={flag && flag !== 'NORMAL' ? 'font-semibold text-clinical-danger' : 'text-clinical-muted'}>{flags[flag] || 'Chưa đánh giá'}</span>
}

// Compare decimal strings without rounding a clinical value through Number.
function normalizeNumber(value) {
  const [integer, decimal = ''] = value.split('.')
  const normalized = `${integer.replace(/^(-?)0+(?=\d)/, '$1')}.${decimal.replace(/0+$/, '')}`
  return /^-?0\.$/.test(normalized) ? '0.' : normalized
}

export default function LabResultForm({ order, step, canSave, onStepChange, onBack, onPublished, onBusyChange, onDirtyChange, onSessionExpired }) {
  const [state, setState] = useState({ loading: true })
  const [draft, setDraft] = useState({ description: '', conclusion: '', values: {} })
  const [baseline, setBaseline] = useState('')
  const [errors, setErrors] = useState({})
  const [failure, setFailure] = useState(null)
  const [notice, setNotice] = useState('')
  const [saving, setSaving] = useState(false)
  const [imageBusy, setImageBusy] = useState(false)
  const [imagesPending, setImagesPending] = useState(false)
  const imageLock = useRef(false)
  const baselineRef = useRef('')
  const working = saving || imageBusy
  const [revision, setRevision] = useState(0)
  const saveLock = useRef(false)
  const command = useRef(null)
  const errorSummary = useRef(null)
  const heading = useRef(null)
  const dirty = !state.loading && !state.failed && JSON.stringify(draft) !== baseline
  const roomId = order.roomId
  const orderId = order.id

  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      try {
        const [config, current] = await Promise.all([
          getLabResultConfiguration(orderId, roomId, controller.signal), getLabResult(orderId, roomId, controller.signal)
        ])
        if (controller.signal.aborted) return
        if (config.orderId !== orderId || current.orderId !== orderId || !Array.isArray(config.analytes)) throw new Error('Cấu hình kết quả trả về không hợp lệ. Hãy thử tải lại.')
        const next = draftFrom(current.result)
        setState({ loading: false, config, current })
        setDraft(next)
        baselineRef.current = JSON.stringify(next)
        setBaseline(baselineRef.current)
        setErrors({})
        setFailure(null)
        command.current = null
        if (current.result && current.result.status !== 'DRAFT') onStepChange(2)
      } catch (error) {
        if (controller.signal.aborted) return
        if (error.status === 401) onSessionExpired(error.message)
        setState({ loading: false, failed: true })
        setFailure(error)
      }
    }
    load()
    return () => controller.abort()
  }, [orderId, roomId, revision, onSessionExpired, onStepChange])

  useEffect(() => { onDirtyChange(dirty || imagesPending) }, [dirty, imagesPending, onDirtyChange])
  useEffect(() => {
    if (!dirty && !imagesPending) return
    const warn = (event) => { event.preventDefault(); event.returnValue = '' }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [dirty, imagesPending])
  useEffect(() => { heading.current?.focus() }, [step])

  function change(field, value) {
    setDraft((old) => ({ ...old, [field]: value }))
    setNotice('')
  }
  function changeValue(id, value) {
    setDraft((old) => ({ ...old, values: { ...old.values, [id]: value } }))
    setErrors((old) => ({ ...old, [id]: undefined }))
    setNotice('')
  }
  function reload() {
    if (dirty && !window.confirm('Tải lại sẽ bỏ nội dung chưa lưu. Bạn có muốn tiếp tục?')) return
    setState({ loading: true })
    setNotice('')
    setRevision((old) => old + 1)
  }
  function validate(continueToReview) {
    const next = {}
    for (const analyte of state.config.analytes) {
      const value = (draft.values[analyte.id] || '').trim()
      if (!value) continue // Partial drafts are allowed by P27.c.
      if (analyte.valueType === 'NUMERIC' && !numericPattern.test(value)) next[analyte.id] = 'Nhập số với dấu chấm thập phân, tối đa 12 chữ số phần nguyên và 6 phần thập phân.'
      if (analyte.valueType === 'TEXT' && value.length > 1000) next[analyte.id] = 'Kết quả tối đa 1000 ký tự.'
    }
    if (draft.description.length > 20000) next.description = 'Báo cáo tối đa 20000 ký tự.'
    if (draft.conclusion.length > 20000) next.conclusion = 'Kết luận tối đa 20000 ký tự.'
    if (continueToReview) {
      if (state.config.resultType === 'IMAGING' && !draft.conclusion.trim()) next.conclusion = 'Nhập kết luận trước khi tiếp tục xem lại.'
      if (state.config.resultType === 'LAB' && !draft.description.trim() && !Object.values(draft.values).some((value) => value.trim())) next.description = 'Nhập ít nhất một kết quả hoặc báo cáo văn bản trước khi tiếp tục.'
    }
    setErrors(next)
    if (Object.keys(next).length) requestAnimationFrame(() => errorSummary.current?.focus())
    return !Object.keys(next).length
  }
  async function save(continueToReview = false) {
    if (saveLock.current || !validate(continueToReview)) return
    const values = state.config.resultType === 'LAB' ? state.config.analytes.flatMap((analyte) => {
      const value = (draft.values[analyte.id] || '').trim()
      if (!value) return []
      // Jackson accepts a validated decimal string for BigDecimal, preserving all digits.
      return [{ analyteId: analyte.id, numericValue: analyte.valueType === 'NUMERIC' ? value : null, textValue: analyte.valueType === 'TEXT' ? value : null }]
    }) : []
    const body = { roomId, orderVersion: state.current.orderVersion, version: state.current.result?.version || null,
      description: draft.description, conclusion: draft.conclusion, values }
    const signature = JSON.stringify(body)
    if (command.current?.signature !== signature) command.current = { signature, key: crypto.randomUUID() }
    saveLock.current = true
    setSaving(true)
    onBusyChange(true)
    setFailure(null)
    setNotice('')
    try {
      const current = await saveLabResultDraft(orderId, body, command.current.key)
      const next = draftFrom(current.result)
      setState((old) => ({ ...old, current }))
      setDraft(next)
      baselineRef.current = JSON.stringify(next)
      setBaseline(baselineRef.current)
      command.current = null
      setNotice('Đã lưu nháp kết quả. Kết quả chưa được phát hành.')
      if (continueToReview) onStepChange(2)
      return current
    } catch (error) {
      if (error.status === 401) onSessionExpired(error.message)
      setFailure(error)
      requestAnimationFrame(() => errorSummary.current?.focus())
    } finally {
      saveLock.current = false
      setSaving(false)
      onBusyChange(imageLock.current)
    }
  }

  const imageError = useCallback((error) => {
    if (error.status === 401) onSessionExpired(error.message)
    else if ([403, 404, 409].includes(error.status)) setFailure(error)
  }, [onSessionExpired])
  function handleImageBusy(value) {
    imageLock.current = value
    setImageBusy(value)
    onBusyChange(value || saveLock.current)
  }
  async function imagesChanged() {
    const current = await getLabResult(orderId, roomId)
    if (JSON.stringify(draftFrom(current.result)) !== baselineRef.current) {
      const error = Object.assign(new Error('Nội dung kết quả đã thay đổi ở phiên khác. Hãy tải lại trước khi lưu.'), { status: 409 })
      setFailure(error)
      throw error
    }
    setState((old) => ({ ...old, current }))
  }

  if (state.loading) return <section className={styles.card} aria-busy='true'><p role='status'>Đang tải cấu hình và kết quả đã lưu...</p></section>
  if (state.failed) return <section className={styles.card}><Notification as='p' type='error' inline role='alert' className='text-clinical-danger'>{failure?.message}</Notification><div className={styles.footer}><Button onClick={onBack}>Quay lại</Button><Button onClick={reload}>Thử tải lại</Button></div></section>

  if (step === 2 || (state.current.result && state.current.result.status !== 'DRAFT')) return <LabResultReview order={order} initial={state.current} canSave={canSave}
    onEdit={() => onStepChange(1)} onBack={onBack} onPublished={onPublished} onBusyChange={onBusyChange} onSessionExpired={onSessionExpired}
    onCurrentChange={(current) => {
      setState((old) => ({ ...old, current }))
      const next = draftFrom(current.result)
      setDraft(next)
      baselineRef.current = JSON.stringify(next)
      setBaseline(baselineRef.current)
    }} />

  const { config, current } = state
  const saved = new Map((current.result?.values || []).map((value) => [value.analyteId, value]))
  const configured = new Set(config.analytes.map((analyte) => analyte.id))
  const incompatible = (current.result?.values || []).some((value) => !configured.has(value.analyteId))
  const unsupported = !['LAB', 'IMAGING'].includes(config.resultType) || config.analytes.some((analyte) => !['NUMERIC', 'TEXT'].includes(analyte.valueType))
  const readOnly = step === 2 || !canSave || (current.result && current.result.status !== 'DRAFT')
  const blocked = !canSave || incompatible || unsupported || (current.result && current.result.status !== 'DRAFT') || [403, 404, 409].includes(failure?.status)
  const fieldError = (field) => errors[field] && <p id={`result-error-${field}`} className='mt-1 text-sm text-clinical-danger'>{errors[field]}</p>

  return <section className={styles.card} aria-labelledby='lab-result-title'>
    <h2 id='lab-result-title' ref={heading} tabIndex={-1} className='text-xl font-bold'>Thực hiện dịch vụ CLS</h2>
    <p className='mt-2 text-sm text-clinical-muted'>Dịch vụ được chỉ định</p><p className='mt-1 font-semibold'>{order.serviceName}</p>
    {notice && <Notification as='p' type='success' role='status' className={styles.success}><FontAwesomeIcon icon={faCircleCheck} /> {notice}</Notification>}
    {(failure || Object.values(errors).some(Boolean)) && <Notification as='div' type='error' inline ref={errorSummary} tabIndex={-1} role='alert' className={styles.error}>
      {failure ? <><p>{failure.message}</p>{[403, 404, 409].includes(failure.status) && <p className='mt-1'>Nội dung đang nhập được giữ lại. Hãy kiểm tra quyền/ca trực hoặc tải lại trước khi lưu tiếp.</p>}</> : <><p className='font-semibold'>Kiểm tra dữ liệu kết quả:</p><ul>{Object.entries(errors).filter(([, message]) => message).map(([id, message]) => <li key={id}><a className='underline' href={`#result-field-${id}`}>{config.analytes.find((analyte) => String(analyte.id) === id)?.name || (id === 'description' ? 'Báo cáo' : 'Kết luận')}: {message}</a></li>)}</ul></>}
      {failure && <Button className='mt-3' onClick={reload} disabled={working}>Tải lại kết quả</Button>}
    </Notification>}
    {incompatible && <Notification as='p' type='error' inline role='alert' className={styles.error}>Cấu hình chỉ số đã thay đổi so với bản nháp. Tạm khóa lưu để bảo toàn các kết quả đã có; hãy liên hệ người quản lý danh mục.</Notification>}
    {unsupported && <Notification as='p' type='error' inline role='alert' className={styles.error}>Dịch vụ chưa có cấu hình kết quả hợp lệ. Chưa thể lưu kết quả.</Notification>}
    {!canSave && <p className={styles.message}>Bạn có thể xem kết quả; cần ca trực hợp lệ tại phòng thực hiện để lưu nháp.</p>}
    {current.result && current.result.status !== 'DRAFT' && <p className={styles.message}>Kết quả đã xác nhận hoặc phát hành, chỉ được xem.</p>}
    <form noValidate onSubmit={(event) => { event.preventDefault(); if (!blocked && !readOnly && !working) save() }}>
      {config.resultType === 'LAB' && <>
        {config.analytes.length ? <div className={styles.scroll} role='region' aria-label='Chỉ số kết quả CLS' tabIndex={0}><table className={styles.table}>
          <thead><tr>{['Chỉ số', 'Kết quả', 'Đơn vị', 'Tham chiếu', 'Đánh giá'].map((label) => <th key={label} scope='col'>{label}</th>)}</tr></thead>
          <tbody>{config.analytes.map((analyte) => {
            const snapshot = saved.get(analyte.id)
            const name = snapshot?.analyteName || analyte.name
            const unit = snapshot ? snapshot.unit : analyte.unit
            const reference = snapshot ? snapshot.referenceText : analyte.referenceText
            return <tr key={analyte.id}><th scope='row'><label htmlFor={`result-field-${analyte.id}`}>{name}</label><small>{analyte.code}</small></th><td>
              <input id={`result-field-${analyte.id}`} aria-label={`${name} (${analyte.code})`} className={styles.control}
                type='text' inputMode={analyte.valueType === 'NUMERIC' ? 'decimal' : 'text'}
                value={draft.values[analyte.id] || ''} placeholder={analyte.valueType === 'NUMERIC' ? 'Nhập số' : 'Nhập kết quả'}
                maxLength={analyte.valueType === 'NUMERIC' ? 30 : 1000} readOnly={readOnly || incompatible || unsupported} disabled={working}
                aria-invalid={!!errors[analyte.id]} aria-describedby={errors[analyte.id] ? `result-error-${analyte.id}` : undefined}
                onChange={(event) => changeValue(analyte.id, event.target.value)} />{fieldError(analyte.id)}
            </td><td>{unit || '—'}</td><td>{reference || 'Chưa cấu hình'}</td><td><ResultFlag saved={snapshot} value={(draft.values[analyte.id] || '').trim()} numeric={analyte.valueType === 'NUMERIC'} /></td></tr>
          })}</tbody>
        </table></div> : <p className={styles.message}>Dịch vụ chưa có chỉ số đang hoạt động. Bạn có thể lưu báo cáo văn bản.</p>}
        <p className='mt-3 text-sm text-clinical-muted'>Số thập phân dùng dấu chấm. Cờ đánh giá chỉ hiển thị khi đã có từ kết quả lưu; không tự suy ngưỡng từ tham chiếu.</p>
      </>}
      {incompatible && <div className={styles.message}><p className='font-semibold'>Kết quả đã lưu ngoài cấu hình hiện tại</p>{(current.result?.values || []).filter((value) => !configured.has(value.analyteId)).map((value) => <p key={value.id}>{value.analyteName}: {value.numericValue ?? value.textValue} {value.unit || ''}</p>)}</div>}
      <div className={styles.notes}><label htmlFor='result-field-description' className='font-semibold'>{config.resultType === 'IMAGING' ? 'Mô tả' : 'Nhận xét / báo cáo văn bản'}</label>
        <textarea id='result-field-description' className={styles.control} rows={4} value={draft.description} maxLength={20000} readOnly={readOnly} disabled={working} onChange={(event) => change('description', event.target.value)} aria-invalid={!!errors.description} aria-describedby={errors.description ? 'result-error-description' : undefined} />{fieldError('description')}
      </div>
      <div className={styles.notes}><label htmlFor='result-field-conclusion' className='font-semibold'>Kết luận{config.resultType === 'LAB' ? ' (nếu có)' : ''}</label>
        <textarea id='result-field-conclusion' className={styles.control} rows={3} value={draft.conclusion} maxLength={20000} readOnly={readOnly} disabled={working} onChange={(event) => change('conclusion', event.target.value)} aria-invalid={!!errors.conclusion} aria-describedby={errors.conclusion ? 'result-error-conclusion' : undefined} />{fieldError('conclusion')}
      </div>
      <ClinicalResultImages orderId={orderId} resultId={current.result?.id} roomId={roomId} version={current.result?.version}
        disabled={!!blocked || !!readOnly || saving} ensureDraft={async () => current.result || (await save())?.result}
        onChanged={imagesChanged} onBusyChange={handleImageBusy} onPendingChange={setImagesPending} onError={imageError} />
      <footer className={styles.footer}><Button disabled={working} onClick={step === 2 ? () => onStepChange(1) : onBack}>Quay lại</Button><span className='text-sm text-clinical-muted'>{step + 1} / 3{dirty ? ' · Chưa lưu thay đổi' : ''}</span>{!readOnly && <div className={styles.actions}><Button type='submit' disabled={working || blocked}>{saving ? 'Đang lưu...' : 'Lưu nháp'}</Button><Button variant='primary' disabled={working || blocked || imagesPending} onClick={() => save(true)}>Tiếp tục</Button></div>}</footer>
    </form>
  </section>
}
