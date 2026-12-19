import Notification from '../../components/ui/Notification'
import { useEffect, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faImage, faMagnifyingGlassPlus, faTrash, faXmark } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { deleteClinicalImage, getClinicalImagePolicy, getClinicalImages, readClinicalImage, uploadClinicalImage } from '../../services/clinicalImagesApi'
import styles from './ClinicalResultImages.module.css'

function ZoomImage({ image, onClose }) {
  const dialog = useRef(null)
  const timer = useRef(null)
  useEffect(() => {
    const opener = document.activeElement
    dialog.current.showModal()
    return () => { clearTimeout(timer.current); opener?.focus?.() }
  }, [])
  function close() {
    dialog.current.classList.add(styles.closing)
    timer.current = setTimeout(onClose, window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 160)
  }
  return <dialog ref={dialog} className={styles.zoom} aria-labelledby='clinical-image-zoom-title' onCancel={(event) => { event.preventDefault(); close() }} onClick={(event) => { if (event.target === event.currentTarget) close() }}>
    <div className='mb-4 flex items-center justify-between gap-4'><h3 id='clinical-image-zoom-title' className='min-w-0 break-all font-semibold'>{image.name}</h3><Button onClick={close} aria-label='Đóng ảnh phóng to'><FontAwesomeIcon icon={faXmark} /></Button></div><img src={image.url} alt={image.name} />
  </dialog>
}

function ImagePreview({ file, orderId, resultId, roomId, onZoom, onError, readImage }) {
  const [state, setState] = useState({ loading: true })
  const [revision, setRevision] = useState(0)
  useEffect(() => {
    const controller = new AbortController()
    let url
    async function load() {
      try {
        const blob = file.localFile || await (readImage ? readImage(file.id, controller.signal) : readClinicalImage(orderId, resultId, roomId, file.id, controller.signal))
        if (controller.signal.aborted) return
        url = URL.createObjectURL(blob)
        setState({ url })
      } catch (error) {
        if (controller.signal.aborted) return
        setState({ error: error.message })
        if (error.status === 401) onError(error)
      }
    }
    load()
    return () => { controller.abort(); if (url) URL.revokeObjectURL(url) }
  }, [file.id, file.localFile, orderId, resultId, roomId, revision, onError, readImage])
  return <div className={styles.preview}>
    {state.url ? <button type='button' className={styles.previewButton} onClick={() => onZoom({ url: state.url, name: file.name })} aria-label={`Phóng to ảnh ${file.name}`}><img src={state.url} alt={file.name} /><span><FontAwesomeIcon icon={faMagnifyingGlassPlus} /> Phóng to</span></button>
      : state.error ? <div><Notification as='p' type='error' inline role='alert' className='text-sm text-clinical-danger'>{state.error}</Notification><Button onClick={() => setRevision((old) => old + 1)}>Thử xem lại</Button></div> : <p role='status' className='text-sm'>Đang tải ảnh...</p>}
  </div>
}

export function ClinicalImageGallery({ files, readImage, onError }) {
  const [zoom, setZoom] = useState(null)
  return <section className={styles.section} aria-label='Ảnh kết quả đã phát hành'>
    <h4 className='font-semibold'>Hình ảnh đính kèm <span className='text-sm font-normal text-clinical-muted'>· {files.length} ảnh</span></h4>
    {files.length === 0 ? <p className='mt-3 text-sm text-clinical-muted'>Không có hình ảnh đính kèm.</p> : <div className={styles.grid}>{files.map((file) => <div key={file.id} className={styles.item}>
      <ImagePreview file={file} readImage={readImage} onZoom={setZoom} onError={onError} />
      <p className='mt-2 break-all text-sm'>{file.name}</p>
    </div>)}</div>}
    {zoom && <ZoomImage image={zoom} onClose={() => setZoom(null)} />}
  </section>
}

export default function ClinicalResultImages({ orderId, resultId, roomId, version, disabled, ensureDraft, onChanged, onBusyChange, onPendingChange, onError }) {
  const [state, setState] = useState({ loading: true, files: [] })
  const [queue, setQueue] = useState([])
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)
  const [zoom, setZoom] = useState(null)
  const [revision, setRevision] = useState(0)
  const input = useRef(null)
  const lock = useRef(false)
  const uploadController = useRef(null)
  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      try {
        const policy = await getClinicalImagePolicy(controller.signal)
        const images = resultId ? await getClinicalImages(orderId, resultId, roomId, controller.signal) : { files: [], pendingCount: 0 }
        if (!controller.signal.aborted && !lock.current) { setState({ ...policy, ...images, loading: false }); setError('') }
      } catch (failure) {
        if (!controller.signal.aborted) { setState({ loading: false, failed: true, files: [] }); setError(failure.message); onError(failure) }
      }
    }
    load()
    return () => controller.abort()
  }, [orderId, resultId, roomId, revision, onError])
  useEffect(() => { onPendingChange(queue.length > 0) }, [queue.length, onPendingChange])
  useEffect(() => () => uploadController.current?.abort(), [])

  function choose(files) {
    if (lock.current || disabled) return
    setError('')
    setNotice('')
    const selected = Array.from(files || [])
    if (state.files.length + (state.pendingCount || 0) + queue.length + selected.length > state.maxImages) { setError('Mỗi kết quả tối đa 5 ảnh, bao gồm ảnh đang tải.'); return }
    if (selected.some((file) => !/\.(jpe?g|png)$/i.test(file.name) || !['image/jpeg', 'image/png'].includes(file.type) || file.size === 0 || file.size > state.maxBytes)) { setError('Chỉ nhận JPG/JPEG/PNG có nội dung, tối đa 5 MiB mỗi ảnh.'); return }
    setQueue((old) => [...old, ...selected.map((localFile) => ({ id: crypto.randomUUID(), key: crypto.randomUUID(), name: localFile.name, localFile, progress: 0 }))])
  }
  async function upload() {
    if (lock.current || disabled || !queue.length) return
    lock.current = true
    setBusy(true)
    onBusyChange(true)
    setError('')
    setNotice('')
    uploadController.current = new AbortController()
    try {
      const draft = await ensureDraft()
      if (!draft) { setError('Cần lưu bản nháp hợp lệ trước khi đính kèm ảnh.'); return }
      let currentVersion = draft.version || version
      for (const item of queue) {
        setQueue((old) => old.map((entry) => entry.id === item.id ? { ...entry, uploading: true } : entry))
        const images = await uploadClinicalImage(orderId, draft.id, roomId, currentVersion, item.localFile, item.key,
          (progress) => setQueue((old) => old.map((entry) => entry.id === item.id ? { ...entry, progress } : entry)), uploadController.current.signal)
        currentVersion = images.version
        setState({ ...images, loading: false })
        setQueue((old) => old.filter((entry) => entry.id !== item.id))
      }
      setNotice('Đã lưu ảnh vào kết quả nháp.')
    } catch (failure) {
      if (failure.name !== 'AbortError') { setError(failure.message); onError(failure) }
    } finally {
      setQueue((old) => old.map((entry) => ({ ...entry, uploading: false })))
      try { await onChanged() } catch (failure) { setError(failure.message); onError(failure) }
      lock.current = false
      setBusy(false)
      onBusyChange(false)
    }
  }
  async function remove(file) {
    if (lock.current || disabled || !window.confirm(`Xóa ảnh “${file.name}” khỏi kết quả nháp?`)) return
    lock.current = true
    setBusy(true)
    onBusyChange(true)
    setError('')
    try {
      setState({ ...await deleteClinicalImage(orderId, resultId, roomId, file.id, version), loading: false })
      await onChanged()
      setNotice('Đã xóa ảnh khỏi bản nháp.')
    } catch (failure) { setError(failure.message); onError(failure) }
    finally { lock.current = false; setBusy(false); onBusyChange(false) }
  }

  const unavailable = state.loading || state.failed || !state.available
  return <section className={styles.section} aria-labelledby='result-images-title'>
    <div className='flex flex-wrap items-center justify-between gap-3'><h3 id='result-images-title' className='font-semibold'><FontAwesomeIcon icon={faImage} className='mr-2' />Hình ảnh đính kèm <span className='font-normal text-clinical-muted'>(không bắt buộc)</span></h3><Button disabled={busy || state.loading} onClick={() => setRevision((old) => old + 1)}>Tải lại ảnh</Button></div>
    <p className='mt-2 text-sm text-clinical-muted'>JPG, JPEG, PNG · Tối đa 5 MiB/ảnh · Tối đa 5 ảnh/kết quả. Ảnh bệnh án được bảo vệ quyền truy cập.</p>
    {state.loading && <p role='status' className='mt-3'>Đang tải ảnh đính kèm...</p>}
    {!state.loading && !state.failed && !state.available && <p className={styles.message}>Chức năng ảnh tạm thời chưa sẵn sàng. Bạn vẫn có thể lưu kết quả không kèm ảnh.</p>}
    {error && <Notification as='p' type='error' inline role='alert' className={styles.error}>{error}</Notification>}
    {notice && <Notification as='p' type='success' role='status' className={styles.message}>{notice}</Notification>}
    {state.pendingCount > 0 && <p className={styles.message}>Có {state.pendingCount} ảnh đang xử lý. Hãy tải lại danh sách trước khi thử lại.</p>}
    {!state.loading && !state.files.length && !queue.length && <p className='mt-4 text-sm text-clinical-muted'>Chưa có ảnh đính kèm.</p>}
    <div className={styles.grid}>{state.files.map((file) => <article key={file.id} className={styles.item}>
      <ImagePreview file={file} orderId={orderId} resultId={resultId} roomId={roomId} onZoom={setZoom} onError={onError} />
      <p className='mt-2 break-all text-sm'>{file.name}</p><p className='my-2 text-xs text-clinical-muted'>Đã lưu · {Math.ceil(file.byteSize / 1024)} KiB</p>
      {!disabled && <Button disabled={busy} onClick={() => remove(file)} aria-label={`Xóa ảnh ${file.name}`}><FontAwesomeIcon icon={faTrash} />Xóa ảnh</Button>}
    </article>)}{queue.map((file) => <article key={file.id} className={styles.item}>
      <ImagePreview file={file} orderId={orderId} resultId={resultId} roomId={roomId} onZoom={setZoom} onError={onError} />
      <p className='mt-2 break-all text-sm'>{file.name}</p>
      <p className='my-2 text-sm' role={file.uploading ? 'status' : undefined}>{file.uploading ? (file.progress < 100 ? `Đang gửi ảnh: ${file.progress}%` : 'Đang lưu ảnh vào kết quả...') : 'Chưa lưu lên máy chủ'}</p>
      {file.uploading && <progress value={file.progress} max={100} aria-label={`Tiến trình tải ${file.name}`} className='w-full' />}
      <Button disabled={busy} onClick={() => setQueue((old) => old.filter((entry) => entry.id !== file.id))} aria-label={`Bỏ ảnh ${file.name}`}><FontAwesomeIcon icon={faXmark} />Bỏ ảnh đã chọn</Button>
    </article>)}</div>
    {!disabled && <div className={styles.actions}>
      <input ref={input} type='file' multiple accept='.jpg,.jpeg,.png,image/jpeg,image/png' className='sr-only' aria-label='Chọn ảnh đính kèm' disabled={busy || unavailable} onChange={(event) => { choose(event.target.files); event.target.value = '' }} />
      <Button disabled={busy || unavailable || state.files.length + queue.length + (state.pendingCount || 0) >= state.maxImages} onClick={() => input.current.click()}>Chọn ảnh</Button>
      <Button variant='primary' disabled={busy || unavailable || !queue.length} onClick={upload}>{busy ? 'Đang xử lý ảnh...' : (resultId ? 'Tải ảnh đã chọn' : 'Lưu nháp và tải ảnh')}</Button>
    </div>}
    {queue.length > 0 && <p className='mt-3 text-sm text-clinical-warning'>Ảnh đã chọn chưa được lưu. Tải ảnh hoặc bỏ lựa chọn trước khi tiếp tục.</p>}
    {zoom && <ZoomImage image={zoom} onClose={() => setZoom(null)} />}
  </section>
}
