import Notification from '../../components/ui/Notification'
import { useCallback, useEffect, useId, useRef, useState } from 'react'
import Button from '../../components/ui/Button'
import { getClinicalResult, getClinicalResults, readDoctorClinicalImage, reviewClinicalResult } from '../../services/encounterApi'
import { ClinicalImageGallery } from './ClinicalResultImages'

const box = 'min-w-0 space-y-4 rounded-xl border border-clinical-border bg-white p-4 sm:p-5'
const time = (value) => value ? new Date(value).toLocaleString('vi-VN', { timeZone: 'Asia/Saigon' }) : '—'
const flags = { NORMAL: 'Bình thường', LOW: 'Thấp', HIGH: 'Cao', CRITICAL: 'Nguy cấp' }

function ResultDetail({ encounterId, resultId, writable, onSessionExpired, onGuardChange, onSaved }) {
  const [state, setState] = useState({ loading: true })
  const [assessment, setAssessment] = useState('')
  const [failure, setFailure] = useState(null)
  const [busy, setBusy] = useState(false)
  const [uncertain, setUncertain] = useState(false)
  const [frozen, setFrozen] = useState(false)
  const [pendingVersion, setPendingVersion] = useState(null)
  const [writeBlocked, setWriteBlocked] = useState(false)
  const [notice, setNotice] = useState('')
  const command = useRef(null)
  const lock = useRef(false)
  const mounted = useRef(true)
  const inputId = useId()
  const heading = useRef(null)
  const guarded = busy || Boolean(assessment)
  const fail = useCallback((error) => {
    if (error.status === 401) onSessionExpired(error.message)
    setFailure(error)
  }, [onSessionExpired])
  useEffect(() => {
    mounted.current = true
    const controller = new AbortController()
    getClinicalResult(encounterId, resultId, controller.signal).then((data) => {
      if (!controller.signal.aborted) setState({ data })
    }).catch((error) => {
      if (!controller.signal.aborted) { setState({ error: error.message }); fail(error) }
    })
    return () => { mounted.current = false; controller.abort() }
  }, [encounterId, resultId, fail])
  useEffect(() => { onGuardChange(guarded); return () => onGuardChange(false) }, [guarded, onGuardChange])
  useEffect(() => {
    if (!guarded) return undefined
    const warn = (event) => { event.preventDefault(); event.returnValue = '' }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [guarded])
  const readImage = useCallback((fileId, signal) => readDoctorClinicalImage(encounterId, resultId, fileId, signal), [encounterId, resultId])
  async function refresh() {
    if (lock.current) return
    lock.current = true
    setBusy(true)
    try {
      const data = await getClinicalResult(encounterId, resultId)
      if (!mounted.current) return
      setState({ data })
      setFailure(null)
      setUncertain(false)
      if (data.review) {
        if (command.current?.body.assessment === data.review.assessment) setAssessment('')
        command.current = null
        setPendingVersion(null)
        setFrozen(false)
        setNotice('Đã kiểm tra review được lưu trên máy chủ.')
        onSaved(resultId, data.review)
      } else setNotice(data.current ? 'Chưa có review được lưu cho phiên bản này.' : 'Đã có phiên bản mới hơn. Chọn bản hiện hành để review.')
    } catch (error) { if (mounted.current) { fail(error); setUncertain(true) } }
    finally { lock.current = false; if (mounted.current) setBusy(false) }
  }
  async function submit(event) {
    event.preventDefault()
    if (lock.current || uncertain || writeBlocked || !state.data?.current || state.data.review || !writable) return
    const body = { version: state.data.result.version, assessment: assessment.trim() }
    if (!body.assessment || assessment.length > 2000) { setFailure(new Error('Nhập nhận xét review từ 1 đến 2000 ký tự.')); return }
    if (frozen && JSON.stringify(command.current?.body) !== JSON.stringify(body)) return
    if (JSON.stringify(command.current?.body) !== JSON.stringify(body)) {
      command.current = { body, key: crypto.randomUUID() }
      setPendingVersion(body.version)
    }
    lock.current = true
    setBusy(true)
    setFailure(null)
    setNotice('')
    try {
      const review = await reviewClinicalResult(encounterId, resultId, command.current.body, command.current.key)
      if (!mounted.current) return
      setState((old) => ({ data: { ...old.data, review } }))
      setAssessment('')
      setFrozen(false)
      command.current = null
      setPendingVersion(null)
      setNotice('Đã lưu review kết quả. Trạng thái lượt khám được giữ nguyên.')
      onSaved(resultId, review)
      heading.current?.focus({ preventScroll: true })
    } catch (error) {
      if (!mounted.current) return
      fail(error)
      if ([403, 404].includes(error.status) || error.code === 'REVIEW_NOT_ALLOWED') setWriteBlocked(true)
      setUncertain(true)
      setFrozen(!error.status || error.status >= 500)
    } finally { lock.current = false; if (mounted.current) setBusy(false) }
  }
  function discard() {
    if (lock.current) return
    setAssessment('')
    command.current = null
    setPendingVersion(null)
    setFrozen(false)
    setNotice('Đã bỏ nhận xét đang soạn. Nội dung đã lưu trên máy chủ không bị thay đổi.')
  }
  const data = state.data
  const stale = pendingVersion && data && pendingVersion !== data.result.version
  const canReview = writable && !writeBlocked && data?.current && !data.review
  return <section className={`${box} scroll-mt-32`} aria-label='Chi tiết kết quả CLS' aria-busy={busy || state.loading}>
    <h3 ref={heading} tabIndex={-1} className='text-lg font-bold'>Kết quả đã phát hành</h3>
    {notice && <Notification as='p' type='success' role='status' className='text-sm font-semibold text-clinical-success'>{notice}</Notification>}
    {failure && <Notification as='div' type='error' inline role='alert' className='space-y-2 text-sm text-clinical-danger'><p>{failure.message}</p>{uncertain && <p>Kiểm tra trạng thái trên máy chủ trước khi thử gửi lại. Nhận xét đang soạn được giữ lại.</p>}</Notification>}
    {writeBlocked && <p className='text-sm text-clinical-warning'>Quyền hoặc trạng thái lượt khám đã thay đổi. Bỏ nhận xét đang soạn và mở lại hồ sơ để kiểm tra.</p>}
    <Button disabled={busy} onClick={refresh}>{busy ? 'Đang kiểm tra...' : 'Kiểm tra trạng thái review'}</Button>
    {state.loading ? <p role='status'>Đang tải kết quả...</p> : !data ? <p className='text-sm text-clinical-muted'>Chưa tải được kết quả. Hãy kiểm tra lại trạng thái.</p> : <>
      <div className='flex flex-wrap justify-between gap-3 border-b border-clinical-border pb-3'>
        <div><p className='font-bold'>{data.serviceName}</p><p className='mt-1 text-sm text-clinical-muted'>{data.orderCode} · {data.resultType} · Phiên bản {data.result.versionNo}</p></div>
        <p className='text-sm font-semibold'>{data.current ? 'Bản hiện hành' : 'Bản cũ · chỉ đọc'} · {data.review ? 'Đã review' : 'Chưa review'}</p>
      </div>
      <p className='text-xs text-clinical-muted'>Phát hành: {time(data.result.publishedAt)}</p>
      {data.resultType === 'LAB' && (data.result.values.length ? <div className='max-w-full overflow-x-auto rounded-lg border border-clinical-border' role='region' aria-label='Bảng kết quả CLS đã phát hành' tabIndex={0}>
        <table className='w-full min-w-[38rem] text-left text-sm'><thead className='bg-clinical-canvas'><tr>{['Chỉ số', 'Kết quả', 'Đơn vị', 'Tham chiếu', 'Đánh giá'].map((label) => <th key={label} scope='col' className='p-3'>{label}</th>)}</tr></thead>
          <tbody className='divide-y divide-clinical-border'>{data.result.values.map((value) => <tr key={value.id}>
            <th scope='row' className='p-3'>{value.analyteName}<span className='block text-xs font-normal text-clinical-muted'>{value.code}</span></th>
            <td className='max-w-64 whitespace-pre-wrap break-words p-3 tabular-nums'>{value.numericValue ?? value.textValue ?? '—'}</td>
            <td className='p-3'>{value.unit || '—'}</td><td className='max-w-64 whitespace-pre-wrap break-words p-3'>{value.referenceText || 'Chưa cấu hình'}</td>
            <td className={`p-3 ${['LOW', 'HIGH', 'CRITICAL'].includes(value.abnormalFlag) ? 'font-semibold text-clinical-danger' : ''}`}>{flags[value.abnormalFlag] || 'Chưa đánh giá'}</td>
          </tr>)}</tbody></table>
      </div> : <p className='text-sm text-clinical-muted'>Kết quả được ghi bằng báo cáo văn bản.</p>)}
      <div><h4 className='text-sm font-semibold'>{data.resultType === 'IMAGING' ? 'Mô tả' : 'Nhận xét / báo cáo văn bản'}</h4><p className='mt-2 whitespace-pre-wrap break-words rounded-lg border border-clinical-border p-3 text-sm'>{data.result.description || 'Không có nhận xét bổ sung.'}</p></div>
      {(data.resultType === 'IMAGING' || data.result.conclusion) && <div><h4 className='text-sm font-semibold'>Kết luận</h4><p className='mt-2 whitespace-pre-wrap break-words rounded-lg border border-clinical-border p-3 text-sm'>{data.result.conclusion || '—'}</p></div>}
      <ClinicalImageGallery key={data.result.id} files={data.attachments} readImage={readImage} onError={fail} />
      {data.review && <section className='space-y-2 border-t border-clinical-border pt-4' aria-label='Review đã lưu'><h4 className='font-semibold text-clinical-success'>Đã review kết quả</h4><p className='text-xs text-clinical-muted'>{time(data.review.reviewedAt)}</p><p className='whitespace-pre-wrap break-words text-sm'>{data.review.assessment}</p></section>}
      {canReview && <form onSubmit={submit} className='space-y-3 border-t border-clinical-border pt-4'>
        <label htmlFor={inputId} className='block text-sm font-semibold'>Nhận xét review *</label>
        <textarea id={inputId} required maxLength={2000} rows={4} value={assessment} disabled={busy || uncertain || frozen || Boolean(stale)} onChange={(event) => { setAssessment(event.target.value); setFailure(null) }} className='w-full rounded-lg border border-clinical-border-strong bg-white p-3 text-sm focus-visible:outline-2 focus-visible:outline-suncare-700 disabled:bg-clinical-canvas' />
        {stale && <p className='text-sm text-clinical-danger'>Phiên bản đã thay đổi. Bỏ nhận xét đang soạn và đọc lại kết quả trước khi review.</p>}
        <p className='text-xs text-clinical-muted'>Review gắn với phiên bản này và không thể chỉnh sửa sau khi lưu.</p>
        <Button type='submit' variant='primary' disabled={busy || uncertain || Boolean(stale)}>{busy ? 'Đang lưu review...' : frozen ? 'Thử lại cùng yêu cầu' : 'Lưu review kết quả'}</Button>
      </form>}
      {!canReview && !data.review && <p className='text-sm text-clinical-muted'>{data.current ? 'Lượt khám chỉ đọc; không ghi review mới tại đây.' : 'Chọn bản hiện hành trong danh sách để ghi review mới.'}</p>}
      {!canReview && assessment && <div className='space-y-2 border-t border-clinical-border pt-3'><h4 className='text-sm font-semibold text-clinical-warning'>Nhận xét đang soạn chưa được lưu</h4><p className='whitespace-pre-wrap break-words text-sm'>{assessment}</p></div>}
    </>}
    {assessment && <Button disabled={busy} onClick={discard}>Bỏ nhận xét đang soạn</Button>}
  </section>
}

export default function EncounterClinicalResults({ encounterId, active, writable, onSessionExpired, onGuardChange, onLoaded }) {
  const [state, setState] = useState({ loading: true, items: [] })
  const [revision, setRevision] = useState(0)
  const [selected, setSelected] = useState(null)
  const [guarded, setGuarded] = useState(false)
  const guard = useRef(false)
  const updateGuard = useCallback((value) => { guard.current = value; setGuarded(value); onGuardChange('clinical-review', value) }, [onGuardChange])
  useEffect(() => {
    if (!active) return undefined
    const controller = new AbortController()
    getClinicalResults(encounterId, controller.signal).then((items) => {
      if (!controller.signal.aborted) { setState({ items }); onLoaded(items) }
    }).catch((error) => {
      if (controller.signal.aborted) return
      if (error.status === 401) onSessionExpired(error.message)
      setState({ items: [], error: error.message })
      onLoaded(null)
    })
    return () => controller.abort()
  }, [active, encounterId, revision, onSessionExpired, onLoaded])
  const saved = useCallback((resultId, review) => {
    setState((old) => ({ ...old, items: old.items.map((row) => row.resultId === resultId ? { ...row, review } : row) }))
    setRevision((old) => old + 1)
  }, [])
  function refresh() {
    if (guard.current) return
    setSelected(null)
    setState({ loading: true, items: [] })
    setRevision((old) => old + 1)
  }
  return <div className='mt-5 min-w-0 space-y-4'>
    <section className={box} aria-label='Kết quả và review CLS'>
      <header className='flex flex-wrap items-center justify-between gap-3'><div><h2 className='text-lg font-bold'>Kết quả và review CLS</h2><p className='mt-1 text-sm text-clinical-muted'>Chỉ hiển thị kết quả đã phát hành. Review được lưu riêng cho từng phiên bản.</p></div><Button disabled={guarded || state.loading} onClick={refresh}>Tải lại kết quả</Button></header>
      {guarded && <p className='text-sm text-clinical-warning'>Lưu, kiểm tra hoặc bỏ nhận xét đang soạn trước khi chuyển kết quả hay rời mục này.</p>}
      {state.loading ? <p role='status'>Đang tải danh sách kết quả...</p> : state.error ? <Notification as='div' type='error' inline role='alert' className='space-y-2'><p className='text-sm text-clinical-danger'>{state.error}</p><Button onClick={refresh}>Thử tải lại kết quả</Button></Notification> : state.items.length === 0 ? <p className='text-sm text-clinical-muted'>Chưa có kết quả CLS đã phát hành trong lượt khám này.</p> : <ul className='divide-y divide-clinical-border'>{state.items.map((row) => <li key={row.resultId} className='flex flex-wrap items-center justify-between gap-3 py-3'>
        <div className='min-w-0'><p className='break-words font-semibold'>{row.serviceName}</p><p className='mt-1 text-xs text-clinical-muted'>{row.orderCode} · {row.resultType} · Phiên bản {row.versionNo} · {time(row.publishedAt)}</p><p className={`mt-1 text-sm font-semibold ${row.review ? 'text-clinical-success' : 'text-clinical-warning'}`}>{row.current ? 'Hiện hành' : 'Bản cũ'} · {row.review ? 'Đã review' : 'Chưa review'}</p></div>
        <Button aria-pressed={selected === row.resultId} disabled={guarded} onClick={() => { if (!guard.current) setSelected(row.resultId) }}>Xem kết quả · phiên bản {row.versionNo}</Button>
      </li>)}</ul>}
    </section>
    {selected != null && <ResultDetail key={selected} encounterId={encounterId} resultId={selected} writable={writable} onSessionExpired={onSessionExpired} onGuardChange={updateGuard} onSaved={saved} />}
  </div>
}
