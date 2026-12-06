import Notification from '../../components/ui/Notification'
import { useEffect, useRef, useState } from 'react'
import { createPortal, flushSync } from 'react-dom'
import Button from '../../components/ui/Button'
import { getEncounterDocument } from '../../services/encounterApi'
import PrescriptionLines from '../prescription/PrescriptionLines'
import styles from './EncounterDocumentPrint.module.css'

const time = (value) => new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Saigon', dateStyle: 'short', timeStyle: 'short' }).format(new Date(value))

function Paper({ data }) {
  const visit = data.encounter
  return <article className={styles.paper}>
    <header><strong>{data.facilityName}</strong><p>{data.facilityAddress}</p></header>
    <h1>{data.prescription ? 'ĐƠN THUỐC NGOẠI TRÚ' : 'PHIẾU CHẨN ĐOÁN VÀ ĐIỀU TRỊ'}</h1>
    <p><strong>Người bệnh:</strong> {visit.patientName} · {visit.patientCode}</p>
    <p><strong>Lượt khám:</strong> {visit.encounterCode} · {time(visit.startsAt)}</p>
    <p><strong>Chuyên khoa / phòng:</strong> {visit.specialtyName} / {visit.roomName}</p>
    <section><h2>Chẩn đoán xác định (FINAL)</h2><ul>{data.diagnoses.map(d => <li key={d.id}>
      {d.diagnosisCode} · {d.diagnosisName}{d.isPrimary ? ' (Bệnh chính)' : ''}{d.description ? ` — ${d.description}` : ''}
    </li>)}</ul></section>
    {data.prescription ? <PrescriptionLines document={data.prescription} /> : <>
      <section><h2>Kết quả khám thực thể</h2><p>{data.notes.examinationNote || 'Chưa ghi nhận'}</p></section>
      <section><h2>Hướng xử trí và điều trị</h2><p>{data.notes.treatmentPlan || 'Chưa ghi nhận'}</p></section>
    </>}
    <section><h2>Tư vấn và hẹn tái khám</h2><p>{data.notes.followupNote || 'Chưa ghi nhận'}</p></section>
    <footer><p>Bác sĩ phụ trách: <strong>{data.doctorName}</strong></p>
      <p>Trích xuất từ hồ sơ đã lưu lúc {time(data.generatedAt)}.</p>
      {!data.prescription && <p>Phiếu dùng chẩn đoán FINAL hiện hành; không phải một lần phát hành bệnh án mới.</p>}
    </footer>
  </article>
}

export default function EncounterDocumentPrint({ encounterId, prescriptionId, disabled, onSessionExpired }) {
  const [state, setState] = useState({})
  const [busy, setBusy] = useState(false)
  const dialog = useRef(null)
  const actionLock = useRef(false)
  const closeTimer = useRef(null)
  const title = prescriptionId == null ? 'phiếu chẩn đoán' : 'đơn thuốc'
  useEffect(() => () => window.clearTimeout(closeTimer.current), [])
  useEffect(() => {
    if (!state.data) return undefined
    document.body.dataset.suncareClinicalPrint = 'true'
    return () => { delete document.body.dataset.suncareClinicalPrint }
  }, [state.data])

  async function load(print = false) {
    if (actionLock.current) return
    actionLock.current = true
    setBusy(true)
    setState(previous => ({ ...previous, error: '' }))
    try {
      const data = await getEncounterDocument(encounterId, prescriptionId)
      if (data.encounter?.encounterId !== encounterId || !data.diagnoses?.length
          || (prescriptionId != null && (data.prescription?.id !== prescriptionId || data.prescription.status !== 'ISSUED'))) {
        throw new Error('Chưa xác minh được chứng từ đã lưu. Hãy thử lại.')
      }
      flushSync(() => setState({ data }))
      if (!dialog.current.open) dialog.current.showModal()
      if (print) {
        await document.fonts.ready
        window.print()
      }
    } catch (failure) {
      // Remove old paper when authorization or document eligibility can no longer be verified.
      setState({ error: failure.message })
      dialog.current?.close()
      if (failure.status === 401) onSessionExpired(failure.message)
    } finally {
      actionLock.current = false
      setBusy(false)
    }
  }
  function close() {
    if (actionLock.current) return
    dialog.current?.classList.add('logout-dialog--closing')
    closeTimer.current = window.setTimeout(() => {
      dialog.current?.close()
      dialog.current?.classList.remove('logout-dialog--closing')
      setState({})
    }, window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 180)
  }
  return <div className='space-y-2'>
    <Button onClick={() => load()} disabled={disabled || busy}>{busy ? 'Đang tải bản in...' : `Xem / in ${title}`}</Button>
    {state.error && <Notification as='p' type='error' inline role='alert' className='text-sm text-clinical-danger'>{state.error}</Notification>}
    {createPortal(<>
      <dialog ref={dialog} className={`logout-dialog ${styles.dialog}`} aria-label={`Bản in ${title}`}
        onCancel={event => { event.preventDefault(); close() }}>
        <div className='flex flex-wrap items-center justify-between gap-3 border-b border-clinical-border p-4'>
          <h2 className='font-bold'>Bản in {title}</h2>
          <div className='flex gap-2'><Button onClick={close} disabled={busy}>Đóng bản in</Button>
            <Button variant='primary' onClick={() => load(true)} disabled={busy}>In {title}</Button></div>
        </div>
        {state.data && <Paper data={state.data} />}
      </dialog>
      {state.data && <div data-suncare-clinical-paper className={styles.printRoot}><Paper data={state.data} /></div>}
    </>, document.body)}
  </div>
}
