import Notification from '../../components/ui/Notification'
import { useCallback, useEffect, useRef, useState } from 'react'
import Button from '../../components/ui/Button'
import { getLabResult, transitionLabResult } from '../../services/labApi'
import ClinicalResultImages from './ClinicalResultImages'
import styles from './LabResultForm.module.css'

const statusLabels = { DRAFT: 'Chưa xác nhận', CONFIRMED: 'Đã xác nhận', PUBLISHED: 'Đã phát hành' }
const flags = { NORMAL: 'Bình thường', LOW: 'Thấp', HIGH: 'Cao', CRITICAL: 'Nguy cấp' }
const noop = () => {}
const time = (value) => value ? new Date(value).toLocaleString('vi-VN', { timeZone: 'Asia/Saigon' }) : '—'

function PublishDialog({ order, busy, onClose, onConfirm }) {
  const ref = useRef(null)
  const timer = useRef(null)
  useEffect(() => {
    const opener = document.activeElement
    const overflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    ref.current.showModal()
    return () => { clearTimeout(timer.current); document.body.style.overflow = overflow; opener?.focus?.() }
  }, [])
  function close() {
    if (busy) return
    ref.current.classList.add('logout-dialog--closing')
    timer.current = setTimeout(onClose, window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 180)
  }
  return <dialog ref={ref} className={`${styles.dialog} logout-dialog`} aria-labelledby='publish-title' onCancel={(event) => { event.preventDefault(); close() }} onClick={(event) => { if (event.target === event.currentTarget) close() }}>
    <h2 id='publish-title' className='text-xl font-bold'>Phát hành kết quả CLS?</h2>
    <p className='mt-4 font-semibold'>{order.patientName} · {order.patientCode}</p><p className='mt-2'>{order.serviceName} · {order.code}</p>
    <p className='mt-4'>Sau khi phát hành, kết quả và ảnh đính kèm chỉ được xem, không thể chỉnh sửa. Vui lòng kiểm tra đúng bệnh nhân và nội dung kết quả.</p>
    <div className={styles.footer}><Button disabled={busy} onClick={close}>Hủy</Button><Button variant='primary' disabled={busy} onClick={onConfirm}>{busy ? 'Đang phát hành...' : 'Đồng ý phát hành'}</Button></div>
  </dialog>
}

export default function LabResultReview({ order, initial, canSave, onEdit, onBack, onCurrentChange, onPublished, onBusyChange, onSessionExpired }) {
  const [current, setCurrent] = useState(initial)
  const [failure, setFailure] = useState(null)
  const [busy, setBusy] = useState(false)
  const [uncertain, setUncertain] = useState(false)
  const [dialog, setDialog] = useState(false)
  const [notice, setNotice] = useState('')
  const lock = useRef(false)
  const command = useRef(null)
  const heading = useRef(null)
  const result = current.result
  const status = result?.status
  useEffect(() => { heading.current?.focus() }, [])
  const fail = useCallback((error) => {
    if (error.status === 401) onSessionExpired(error.message)
    setFailure(error)
  }, [onSessionExpired])
  function update(next) { setCurrent(next); onCurrentChange(next) }
  async function refresh() {
    if (lock.current) return
    lock.current = true
    setBusy(true)
    onBusyChange(true)
    try {
      const next = await getLabResult(order.id, order.roomId)
      update(next)
      setFailure(null)
      setUncertain(false)
      if (command.current?.action === 'publish' && next.result?.status === 'PUBLISHED') onPublished(next)
      else if (command.current?.action === 'confirm' && next.result?.status !== 'DRAFT') { command.current = null; setNotice('Kết quả đã được xác nhận. Nội dung và ảnh đã khóa chỉnh sửa.') }
    } catch (error) { fail(error); setUncertain(true) }
    finally { lock.current = false; setBusy(false); onBusyChange(false) }
  }
  async function act(action) {
    if (lock.current || !result || uncertain) return
    lock.current = true
    setBusy(true)
    onBusyChange(true)
    setFailure(null)
    setNotice('')
    const body = { roomId: order.roomId, orderVersion: current.orderVersion, version: result.version }
    const signature = JSON.stringify([action, body])
    if (command.current?.signature !== signature) command.current = { signature, action, body, key: crypto.randomUUID() }
    try {
      const next = await transitionLabResult(order.id, result.id, action, command.current.body, command.current.key)
      update(next)
      command.current = null
      setDialog(false)
      if (action === 'publish') onPublished(next)
      else setNotice('Đã xác nhận kết quả. Nội dung và ảnh đã khóa chỉnh sửa.')
    } catch (error) {
      fail(error)
      setUncertain(true)
      setDialog(false)
    } finally { lock.current = false; setBusy(false); onBusyChange(false) }
  }
  const blocked = busy || uncertain || !canSave || [403, 404, 409].includes(failure?.status)
  const patient = [['Họ và tên', order.patientName], ['Mã bệnh nhân', order.patientCode], ['Ngày sinh', order.birthDate ? order.birthDate.split('-').reverse().join('/') : 'Chưa có thông tin'], ['Giới tính', { MALE: 'Nam', FEMALE: 'Nữ', OTHER: 'Khác', UNKNOWN: 'Chưa rõ' }[order.sex] || 'Chưa rõ'], ['Bác sĩ chỉ định', order.doctorName], ['Nhân viên thực hiện', order.staffName]]
  const service = [['Dịch vụ', order.serviceName], ['Loại kết quả', current.resultType], ['Phòng thực hiện', order.roomName], ['Thời điểm bắt đầu', time(order.startedAt)], ['Phiên bản kết quả', result?.versionNo], ['Xác nhận lúc', time(result?.confirmedAt)], ['Phát hành lúc', time(result?.publishedAt)]]
  return <section className={styles.card} aria-labelledby='review-title' aria-busy={busy}>
    <div className={styles.reviewHeader}><div><h2 id='review-title' ref={heading} tabIndex={-1} className='text-xl font-bold'>Xác nhận kết quả cận lâm sàng</h2><p className='mt-2 text-sm text-clinical-muted'>Mã chỉ định: {order.code}</p></div><span role='status' className={styles.resultStatus}>{statusLabels[status] || 'Chưa có kết quả'}</span></div>
    {notice && <Notification as='p' type='success' role='status' className={styles.success}>{notice}</Notification>}
    {failure && <Notification as='div' type='error' inline role='alert' className={styles.error}><p>{failure.message}</p><p className='mt-2'>Màn hình được giữ lại. Kiểm tra trạng thái thực tế trước khi thao tác lại.</p></Notification>}
    {(uncertain || failure) && <Button disabled={busy} className='mt-3' onClick={refresh}>{busy ? 'Đang kiểm tra...' : 'Kiểm tra trạng thái'}</Button>}
    <section className={styles.reviewSection}><h3 className='font-semibold'>Thông tin bệnh nhân</h3><dl className={styles.reviewFacts}>{patient.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value || '—'}</dd></div>)}</dl></section>
    <section className={styles.reviewSection}><h3 className='font-semibold'>Thông tin dịch vụ</h3><dl className={styles.reviewFacts}>{service.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value ?? '—'}</dd></div>)}</dl></section>
    <section className={styles.reviewSection}><h3 className='font-semibold'>Kết quả thực hiện</h3>
      {current.resultType === 'LAB' && (result?.values.length ? <div className={styles.scroll} role='region' aria-label='Bảng kết quả đã lưu' tabIndex={0}><table className={`${styles.table} ${styles.reviewTable}`}><thead><tr>{['Chỉ số', 'Kết quả', 'Đơn vị', 'Tham chiếu', 'Đánh giá'].map((label) => <th key={label} scope='col'>{label}</th>)}</tr></thead><tbody>{result.values.map((value) => <tr key={value.id}><th scope='row'>{value.analyteName}<small>{value.code}</small></th><td>{value.numericValue ?? value.textValue ?? '—'}</td><td>{value.unit || '—'}</td><td>{value.referenceText || 'Chưa cấu hình'}</td><td className={value.abnormalFlag && value.abnormalFlag !== 'NORMAL' ? 'font-semibold text-clinical-danger' : ''}>{flags[value.abnormalFlag] || 'Chưa đánh giá'}</td></tr>)}</tbody></table></div> : <p className='mt-3 text-sm text-clinical-muted'>Kết quả được ghi bằng báo cáo văn bản.</p>)}
      <h4 className='mt-5 text-sm text-clinical-muted'>{current.resultType === 'IMAGING' ? 'Mô tả' : 'Nhận xét / báo cáo văn bản'}</h4><p className={styles.readonlyText}>{result?.description || 'Không có nhận xét bổ sung.'}</p>
      {(current.resultType === 'IMAGING' || result?.conclusion) && <><h4 className='mt-4 text-sm text-clinical-muted'>Kết luận</h4><p className={styles.readonlyText}>{result?.conclusion || 'Chưa có kết luận.'}</p></>}
    </section>
    <ClinicalResultImages orderId={order.id} resultId={result?.id} roomId={order.roomId} version={result?.version} disabled ensureDraft={noop} onChanged={noop} onBusyChange={noop} onPendingChange={noop} onError={fail} />
    {!canSave && status !== 'PUBLISHED' && <p className={styles.message}>Cần ca trực hợp lệ tại phòng thực hiện để xác nhận hoặc phát hành.</p>}
    <footer className={styles.footer}><Button disabled={busy || uncertain} onClick={status === 'DRAFT' ? onEdit : onBack}>{status === 'DRAFT' ? 'Quay lại bước 2' : 'Quay về danh sách'}</Button><span className='text-sm text-clinical-muted'>3 / 3</span>{status === 'DRAFT' && <Button variant='primary' disabled={blocked} onClick={() => act('confirm')}>{busy ? 'Đang xác nhận...' : 'Xác nhận kết quả'}</Button>}{status === 'CONFIRMED' && <Button variant='primary' disabled={blocked} onClick={() => setDialog(true)}>Phát hành kết quả</Button>}</footer>
    {dialog && <PublishDialog order={order} busy={busy} onClose={() => setDialog(false)} onConfirm={() => act('publish')} />}
  </section>
}
