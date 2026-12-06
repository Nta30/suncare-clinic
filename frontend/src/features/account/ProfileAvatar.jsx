import Notification from '../../components/ui/Notification'
import { useEffect, useId, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faUpload } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { getToken, updateProfileAvatar } from '../../services/accountApi'

const maxBytes = 5 * 1024 * 1024
const mimeTypes = ['image/jpeg', 'image/png']

export default function ProfileAvatar({ profile, disabled, saving, onSaving, onSaved, onSessionExpired, onReload, upload = updateProfileAvatar }) {
  const title = useId()
  const input = useRef(null)
  const pending = useRef(false)
  const [candidate, setCandidate] = useState(null)
  const [ready, setReady] = useState(false)
  const [failedUrl, setFailedUrl] = useState(null)
  const [error, setError] = useState('')
  const [stale, setStale] = useState(false)
  const previewUrl = candidate?.url
  const initials = profile.fullName.trim().split(/\s+/).slice(0, 2).map((part) => Array.from(part)[0]).join('').toLocaleUpperCase('vi') || '?'

  useEffect(() => {
    if (!previewUrl) return undefined
    return () => URL.revokeObjectURL(previewUrl)
  }, [previewUrl])

  function clearCandidate() {
    setCandidate(null)
    setReady(false)
  }

  function select(event) {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file) return
    clearCandidate()
    setError('')
    if ((file.type && !mimeTypes.includes(file.type)) || !/\.(jpe?g|png)$/i.test(file.name) || !file.size) {
      setError('Chọn ảnh JPEG hoặc PNG hợp lệ.')
    } else if (file.size > maxBytes) {
      setError('Ảnh đại diện tối đa 5 MiB.')
    } else {
      setCandidate({ file, url: URL.createObjectURL(file) })
    }
  }

  function validateDimensions(event) {
    const { naturalWidth, naturalHeight } = event.currentTarget
    if (naturalWidth > 4096 || naturalHeight > 4096) {
      clearCandidate()
      setError('Ảnh đại diện tối đa 4.096 px mỗi chiều.')
    } else setReady(true)
  }

  async function save() {
    if (!candidate || !ready || disabled || saving || stale || pending.current) return
    pending.current = true
    onSaving(true)
    setError('')
    try {
      const saved = await upload(getToken(), candidate.file, profile.version)
      if (!saved.avatarUrl || !saved.version) throw new Error('Chưa xác minh được ảnh đã lưu. Hãy tải lại hồ sơ.')
      clearCandidate()
      onSaved(saved)
    } catch (failure) {
      if (failure.status === 401) onSessionExpired()
      else {
        const needsReload = failure.status === 409 || !failure.status
        setStale(needsReload)
        setError(failure.status === 409
          ? 'Hồ sơ đã thay đổi. Hãy tải lại trước khi lưu ảnh.'
          : !failure.status
            ? 'Chưa xác minh được ảnh đã lưu. Hãy tải lại hồ sơ để kiểm tra trước khi thử tiếp.'
            : failure.message)
      }
    } finally {
      pending.current = false
      onSaving(false)
    }
  }

  return (
    <section aria-labelledby={title} aria-busy={saving} className='mb-6 flex flex-wrap items-start gap-4 rounded-2xl border border-clinical-border bg-clinical-canvas p-4 sm:gap-6 sm:p-5'>
      <div className='grid size-24 shrink-0 place-items-center overflow-hidden rounded-full bg-clinical-leaf-soft font-bold text-clinical-success ring-2 ring-white sm:size-28'>
        {candidate
          ? <img key={candidate.url} src={candidate.url} alt='Xem trước ảnh đại diện chưa lưu' className='size-full object-cover'
            onLoad={validateDimensions} onError={() => { clearCandidate(); setError('Không mở được ảnh đã chọn.') }} />
          : profile.avatarUrl && profile.avatarUrl !== failedUrl
          ? <img src={profile.avatarUrl} alt='Ảnh đại diện hiện tại' className='size-full object-cover' onError={() => setFailedUrl(profile.avatarUrl)} />
          : <span className='text-2xl' aria-label='Ảnh đại diện mặc định'>{initials}</span>}
      </div>
      <div className='min-w-0 flex-1 basis-52 space-y-3'>
        <div>
          <h2 id={title} className='text-lg font-bold'>Quản lý ảnh đại diện</h2>
          <p className='mt-1 text-sm text-clinical-muted'>JPEG hoặc PNG · Tối đa 5 MiB và 4.096 px mỗi chiều.</p>
        </div>
        <input ref={input} type='file' accept='.jpg,.jpeg,.png,image/jpeg,image/png' className='hidden' onChange={select} />
        <div className='flex flex-wrap gap-2'>
          <Button variant={candidate ? 'outline' : 'primary'} disabled={disabled || saving || stale} onClick={() => input.current.click()}>
            <FontAwesomeIcon icon={faUpload} aria-hidden='true' /> Chọn ảnh mới
          </Button>
          {candidate && <>
            <Button variant='primary' disabled={disabled || saving || stale || !ready} onClick={save}>Lưu ảnh đại diện</Button>
            <Button disabled={saving} onClick={() => { clearCandidate(); if (!stale) setError('') }}>Hủy chọn ảnh</Button>
          </>}
        </div>
        {candidate && <p role='status' className='break-all text-sm text-clinical-muted'>
          {candidate.file.name} · Ảnh xem trước, chưa lưu.
        </p>}
        {saving && <p role='status' className='text-sm font-semibold text-clinical-muted'>Đang tải và lưu ảnh đại diện…</p>}
        {disabled && !saving && <p className='text-sm text-clinical-muted'>Lưu hoặc đóng phần chỉnh sửa hồ sơ để thay ảnh.</p>}
        {error && <Notification as='p' type='error' inline role='alert' className='text-sm font-semibold text-clinical-danger'>{error}</Notification>}
        {stale && onReload && <Button disabled={disabled || saving} onClick={onReload}>Tải lại hồ sơ</Button>}
      </div>
    </section>
  )
}
