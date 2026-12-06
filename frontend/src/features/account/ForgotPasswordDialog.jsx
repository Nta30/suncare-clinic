import { useCallback, useEffect, useRef, useState } from 'react'
import Button from '../../components/ui/Button'
import FormDialog from '../../components/ui/FormDialog'
import Notification from '../../components/ui/Notification'
import { requestPasswordReset, resetForgottenPassword, verifyPasswordResetOtp } from '../../services/accountApi'

const inputClass = 'mt-2 min-h-11 w-full rounded-xl border border-clinical-border-strong bg-white px-3 py-2 focus-visible:outline-2 focus-visible:outline-suncare-700'
const emptyDigits = () => Array(6).fill('')

export default function ForgotPasswordDialog({ initialLoginName, initialRequest, onClose, onSuccess }) {
  const [loginName, setLoginName] = useState(initialLoginName || '')
  const [phase, setPhase] = useState(initialRequest ? 'otp' : 'identity')
  const [challenge, setChallenge] = useState(null)
  const [grant, setGrant] = useState(null)
  const [digits, setDigits] = useState(emptyDigits)
  const [password, setPassword] = useState('')
  const [confirmation, setConfirmation] = useState('')
  const [visible, setVisible] = useState(false)
  const [busy, setBusy] = useState(Boolean(initialRequest))
  const [error, setError] = useState('')
  const [resendUntil, setResendUntil] = useState(0)
  const [now, setNow] = useState(Date.now)
  const pending = useRef(Boolean(initialRequest))
  const otpInputs = useRef([])
  const passwordInput = useRef(null)
  const remaining = Math.max(0, Math.ceil((resendUntil - now) / 1000))

  const acceptChallenge = useCallback((result) => {
    if (!result?.challengeId || !result.maskedEmail) throw new Error('Chưa nhận được yêu cầu xác nhận hợp lệ. Hãy thử lại.')
    setChallenge(result)
    setPhase('otp')
    setGrant(null)
    setDigits(emptyDigits())
    setPassword('')
    setConfirmation('')
    setVisible(false)
    setError('')
    const time = Date.now()
    setNow(time)
    setResendUntil(time + 60000)
  }, [])

  const showFailure = useCallback((failure) => {
    setError(failure.message)
    if (failure.status === 429) {
      const time = Date.now()
      setNow(time)
      setResendUntil(time + 60000)
    }
  }, [])

  // The login button starts this request once, including under StrictMode.
  useEffect(() => {
    if (!initialRequest) return undefined
    let active = true
    initialRequest.then((result) => {
      if (!active) return
      if (result.failure) throw result.failure
      acceptChallenge(result.data)
    }).catch((failure) => {
      if (!active) return
      showFailure(failure)
      setPhase('identity')
    }).finally(() => {
      if (active) { pending.current = false; setBusy(false) }
    })
    return () => { active = false }
  }, [initialRequest, acceptChallenge, showFailure])

  useEffect(() => {
    if (!resendUntil) return undefined
    const timer = window.setInterval(() => {
      const time = Date.now()
      setNow(time)
      if (time >= resendUntil) window.clearInterval(timer)
    }, 1000)
    return () => window.clearInterval(timer)
  }, [resendUntil])

  useEffect(() => {
    if (phase === 'otp' && challenge) otpInputs.current[0]?.focus({ preventScroll: true })
    if (phase === 'password') passwordInput.current?.focus({ preventScroll: true })
  }, [phase, challenge])

  async function send(event) {
    event.preventDefault()
    if (pending.current || remaining) return
    if (!loginName.trim()) { setError('Nhập tên đăng nhập để nhận mã.'); return }
    pending.current = true
    setBusy(true)
    setError('')
    try { acceptChallenge(await requestPasswordReset({ loginName: loginName.trim() })) }
    catch (failure) { showFailure(failure) }
    finally { pending.current = false; setBusy(false) }
  }

  function enterDigits(index, text) {
    const raw = text.replace(/\D/g, '').slice(0, 6)
    const start = raw.length === 6 ? 0 : index
    const numbers = raw.slice(0, 6 - start)
    setDigits((previous) => {
      const next = [...previous]
      if (!numbers) next[start] = ''
      else Array.from(numbers).forEach((digit, offset) => { next[start + offset] = digit })
      return next
    })
    setError('')
    if (numbers) otpInputs.current[Math.min(start + numbers.length, 5)]?.focus()
  }

  function digitKey(event, index) {
    if (event.key === 'Backspace') {
      event.preventDefault()
      const target = digits[index] ? index : Math.max(0, index - 1)
      setDigits((previous) => previous.map((digit, position) => position === target ? '' : digit))
      otpInputs.current[target]?.focus()
    } else if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
      event.preventDefault()
      otpInputs.current[Math.max(0, Math.min(5, index + (event.key === 'ArrowLeft' ? -1 : 1)))]?.focus()
    }
  }

  async function verify(event) {
    event.preventDefault()
    if (pending.current || !challenge || digits.some((digit) => !digit)) return
    pending.current = true
    setBusy(true)
    setError('')
    try {
      const result = await verifyPasswordResetOtp({ challengeId: challenge.challengeId, otp: digits.join('') })
      if (!result.resetToken || !result.passwordMinimum) throw new Error('Chưa xác minh được mã. Hãy yêu cầu mã mới.')
      setGrant(result)
      setDigits(emptyDigits())
      setPhase('password')
    } catch (failure) { showFailure(failure) }
    finally { pending.current = false; setBusy(false) }
  }

  async function save(event) {
    event.preventDefault()
    if (pending.current || !grant) return
    setError('')
    if (password !== confirmation) { setError('Xác nhận mật khẩu mới không khớp.'); return }
    if (new TextEncoder().encode(password).length > 72) { setError('Mật khẩu tối đa 72 byte UTF-8.'); return }
    pending.current = true
    setBusy(true)
    try {
      await resetForgottenPassword({ challengeId: challenge.challengeId, resetToken: grant.resetToken, newPassword: password, confirmPassword: confirmation })
      setPassword('')
      setConfirmation('')
      setGrant(null)
      onSuccess()
    } catch (failure) { showFailure(failure) }
    finally { pending.current = false; setBusy(false) }
  }

  return <FormDialog titleId='forgot-password-title' busy={busy} onClose={onClose}>
    <h2 id='forgot-password-title' className='pr-12 text-xl font-bold'>{phase === 'password' ? 'Đặt mật khẩu mới' : 'Quên mật khẩu'}</h2>
    <p className='mt-2 text-sm text-clinical-muted'>{phase === 'identity'
      ? 'Nhập tên đăng nhập. Mã xác nhận sẽ được gửi tới email đã lưu khi đăng ký tài khoản.'
      : phase === 'otp' ? 'Xác minh email trước khi đặt mật khẩu mới.' : 'Email đã được xác minh. Nhập mật khẩu mới để tiếp tục.'}</p>
    {error && <Notification type='error' inline className='mt-4 text-sm text-clinical-danger'>{error}</Notification>}
    {phase === 'identity' && <form onSubmit={send} className='mt-5 space-y-4'>
      <label className='block text-sm font-semibold'>Tên đăng nhập<input required disabled={busy} maxLength={100} autoComplete='username' value={loginName} onChange={(event) => setLoginName(event.target.value)} className={inputClass} /></label>
      <p className='text-sm text-clinical-muted'>Không áp dụng tài khoản quản trị viên. Nếu không còn truy cập email, hãy liên hệ quản trị viên.</p>
      <div className='flex flex-wrap gap-2'><Button type='submit' variant='primary' disabled={busy || remaining > 0}>{busy ? 'Đang gửi yêu cầu…' : remaining ? `Gửi lại sau ${remaining}s` : 'Gửi mã xác nhận'}</Button><Button data-dialog-close disabled={busy} onClick={onClose}>Hủy</Button></div>
    </form>}
    {phase === 'otp' && <form onSubmit={verify} className='mt-5 space-y-5'>
      <div className='rounded-xl bg-clinical-leaf-soft p-4 text-sm'>
        <p>{challenge ? 'Nhận mã xác nhận qua email:' : 'Đang gửi yêu cầu xác nhận…'}</p>
        {challenge && <><p className='mt-1 break-all font-bold text-clinical-ink'>{challenge.maskedEmail}</p><p className='mt-2 text-xs text-clinical-muted'>{challenge.message}</p></>}
      </div>
      <fieldset disabled={busy || !challenge}>
        <legend className='mb-3 text-sm font-semibold'>Nhập mã OTP gồm 6 chữ số</legend>
        <div className='grid max-w-sm grid-cols-6 gap-2'>
          {digits.map((digit, index) => <input key={index} ref={(element) => { otpInputs.current[index] = element }}
            type='text' inputMode='numeric' autoComplete={index === 0 ? 'one-time-code' : 'off'} maxLength={6}
            aria-label={`Chữ số OTP thứ ${index + 1}`} aria-describedby='otp-help' value={digit}
            onFocus={(event) => event.currentTarget.select()} onChange={(event) => enterDigits(index, event.target.value)}
            onKeyDown={(event) => digitKey(event, index)} onPaste={(event) => { event.preventDefault(); enterDigits(index, event.clipboardData.getData('text')) }}
            className='aspect-square min-h-10 w-full min-w-0 rounded-xl border border-clinical-border-strong bg-white text-center text-2xl font-bold tabular-nums focus-visible:border-suncare-700 focus-visible:outline-2 focus-visible:outline-suncare-700 disabled:opacity-60' />)}
        </div>
      </fieldset>
      <p id='otp-help' className='text-xs leading-5 text-clinical-muted'>Mã dùng một lần, hết hạn sau 10 phút từ lúc yêu cầu. Tối đa 5 lần nhập sai. Kiểm tra cả thư rác nếu chưa thấy email.</p>
      <div className='flex flex-wrap gap-2'><Button type='submit' variant='primary' disabled={busy || !challenge || digits.some((digit) => !digit)}>{busy ? 'Đang xử lý…' : 'Xác nhận mã OTP'}</Button><Button disabled={busy || remaining > 0} onClick={send}>{remaining ? `Gửi lại sau ${remaining}s` : 'Gửi lại mã'}</Button></div>
      <Button disabled={busy} onClick={() => { setPhase('identity'); setChallenge(null); setGrant(null); setDigits(emptyDigits()); setError('') }}>Dùng tài khoản khác</Button>
    </form>}
    {phase === 'password' && <form onSubmit={save} className='mt-5 space-y-4'>
      <fieldset disabled={busy} className='space-y-4'>
        <label className='block text-sm font-semibold'>Mật khẩu mới<input ref={passwordInput} required type={visible ? 'text' : 'password'} minLength={grant.passwordMinimum} maxLength={72} autoComplete='new-password' value={password} onChange={(event) => setPassword(event.target.value)} className={inputClass} /></label>
        <label className='block text-sm font-semibold'>Nhập lại mật khẩu mới<input required type={visible ? 'text' : 'password'} minLength={grant.passwordMinimum} maxLength={72} autoComplete='new-password' value={confirmation} onChange={(event) => setConfirmation(event.target.value)} className={inputClass} /></label>
        <label className='flex min-h-11 items-center gap-2 text-sm'><input type='checkbox' checked={visible} onChange={(event) => setVisible(event.target.checked)} />Hiển thị mật khẩu</label>
      </fieldset>
      <p className='text-xs leading-5 text-clinical-muted'>Tối thiểu {grant.passwordMinimum} ký tự, tối đa 72 ký tự và 72 byte UTF-8. Mật khẩu mới phải khác mật khẩu cũ. Đổi thành công sẽ đăng xuất các phiên cũ.</p>
      <div className='flex flex-wrap gap-2'><Button type='submit' variant='primary' disabled={busy}>{busy ? 'Đang cập nhật…' : 'Lưu mật khẩu mới'}</Button><Button data-dialog-close disabled={busy} onClick={onClose}>Hủy</Button></div>
      <Button disabled={busy || remaining > 0} onClick={send}>{remaining ? `Nhận mã mới sau ${remaining}s` : 'Nhận mã xác nhận mới'}</Button>
    </form>}
  </FormDialog>
}
