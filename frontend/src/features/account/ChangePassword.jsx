import { useRef, useState } from 'react'
import { changePassword, getToken } from '../../services/accountApi'

const emptyForm = { currentPassword: '', newPassword: '', confirmPassword: '' }

export default function ChangePassword({ account, onSessionExpired, onPasswordChanged }) {
  const [form, setForm] = useState(emptyForm)
  const [visible, setVisible] = useState(false)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  const submitting = useRef(false)
  const minimum = account.accountType === 'STAFF' ? 12 : 8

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
    <section className='mt-6 rounded-2xl border border-clinical-border bg-white p-4 sm:p-6' aria-labelledby='change-password-heading'>
      <h2 id='change-password-heading' className='text-xl font-semibold text-clinical-ink'>Đổi mật khẩu</h2>
      <p className='mt-2 text-sm text-clinical-muted'>Cập nhật mật khẩu để bảo vệ tài khoản của bạn. Sau khi đổi, bạn cần đăng nhập lại trên mọi thiết bị.</p>
      <form onSubmit={submit} className='mt-5 max-w-2xl space-y-4' aria-busy={saving}>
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
        {error && <p role='alert' className='rounded-xl bg-rose-50 p-3 text-sm text-rose-700'>{error}</p>}
        <button type='submit' disabled={saving} className='rounded-xl bg-suncare-500 px-6 py-3 font-semibold text-clinical-ink hover:bg-suncare-400 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-suncare-700 disabled:cursor-wait disabled:opacity-60'>
          {saving ? 'Đang cập nhật…' : 'Cập nhật mật khẩu'}
        </button>
      </form>
    </section>
  )
}
