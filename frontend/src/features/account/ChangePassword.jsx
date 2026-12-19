import Notification from '../../components/ui/Notification'
import { useRef, useState } from 'react'
import { changePassword, getToken } from '../../services/accountApi'
import Button from '../../components/ui/Button'
import FormDialog from '../../components/ui/FormDialog'

const emptyForm = { currentPassword: '', newPassword: '', confirmPassword: '' }

export default function ChangePassword({ account, onSessionExpired, onPasswordChanged }) {
  const [form, setForm] = useState(emptyForm)
  const [open, setOpen] = useState(false)
  const [visible, setVisible] = useState(false)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  const submitting = useRef(false)
  const minimum = account.accountType === 'STAFF' ? 12 : 8

  function close() {
    if (submitting.current) return
    setOpen(false)
    setForm(emptyForm)
    setVisible(false)
    setError('')
  }

  async function submit(event) {
    event.preventDefault()
    if (submitting.current) return
    setError('')
    if (form.newPassword !== form.confirmPassword) {
      setError('Xác nhận mật khẩu mới không khớp.')
      return
    }
    if (new TextEncoder().encode(form.newPassword).length > 72) {
      setError('Mật khẩu mới không được vượt quá 72 byte UTF-8.')
      return
    }
    if (form.newPassword === form.currentPassword) {
      setError('Mật khẩu mới phải khác mật khẩu hiện tại.')
      return
    }
    submitting.current = true
    setSaving(true)
    try {
      await changePassword(getToken(), form)
      setForm(emptyForm)
      setVisible(false)
      setOpen(false)
      onPasswordChanged('Đã đổi mật khẩu thành công. Tất cả phiên cũ đã được đăng xuất. Vui lòng đăng nhập lại bằng mật khẩu mới.')
    } catch (failure) {
      if (failure.status === 401) {
        onSessionExpired()
      } else {
        setError(Object.values(failure.fieldErrors || {}).join(' ') || failure.message)
      }
    } finally {
      submitting.current = false
      setSaving(false)
    }
  }

  return (
    <div className='mt-6'>
      <Button onClick={() => setOpen(true)}>Đổi mật khẩu</Button>
      {open && <FormDialog titleId='change-password-heading' busy={saving} onClose={close}>
      <h2 id='change-password-heading' className='pr-12 text-xl font-semibold text-clinical-ink'>Đổi mật khẩu</h2>
      <p className='mt-2 text-sm text-clinical-muted'>Sau khi đổi, bạn cần đăng nhập lại trên mọi thiết bị.</p>
      <form onSubmit={submit} className='mt-5 space-y-4' aria-busy={saving}>
        <fieldset disabled={saving} className='min-w-0 space-y-4'>
          {[
            ['currentPassword', 'Mật khẩu hiện tại', 'current-password'],
            ['newPassword', 'Mật khẩu mới', 'new-password'],
            ['confirmPassword', 'Xác nhận mật khẩu mới', 'new-password'],
          ].map(([name, label, autocomplete]) => (
            <div key={name}>
              <label htmlFor={`change-${name}`} className='mb-2 block text-sm font-semibold text-clinical-ink'>{label} <span aria-hidden='true'>*</span></label>
              <input id={`change-${name}`} name={name} type={visible ? 'text' : 'password'} autoComplete={autocomplete}
                required minLength={name === 'currentPassword' ? 1 : minimum} maxLength={72}
                value={form[name]} onChange={(event) => setForm({ ...form, [name]: event.target.value })}
                aria-describedby='password-policy' className='w-full rounded-xl border border-clinical-border-strong bg-white px-4 py-3 text-clinical-ink focus:outline-2 focus:outline-offset-2 focus:outline-suncare-700' />
            </div>
          ))}
          <label className='flex w-fit items-center gap-3 text-sm text-clinical-ink'>
            <input type='checkbox' checked={visible} onChange={(event) => setVisible(event.target.checked)} className='h-4 w-4 accent-suncare-700' />
            Hiển thị mật khẩu
          </label>
        </fieldset>
        <p id='password-policy' className='rounded-xl bg-clinical-canvas p-4 text-sm text-clinical-muted'>Tối thiểu {minimum} ký tự, tối đa 72 ký tự và 72 byte UTF-8. Mật khẩu mới phải khác mật khẩu hiện tại.</p>
        {error && <Notification as='p' type='error' inline role='alert' className='rounded-xl bg-rose-50 p-3 text-sm text-rose-700'>{error}</Notification>}
        <div className='flex flex-wrap gap-2'><Button type='submit' variant='primary' disabled={saving}>
          {saving ? 'Đang cập nhật…' : 'Cập nhật mật khẩu'}
        </Button><Button data-dialog-close disabled={saving} onClick={close}>Hủy</Button></div>
      </form>
      </FormDialog>}
    </div>
  )
}
