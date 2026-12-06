import { lazy, Suspense, useCallback, useEffect, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faHeartPulse, faCalendarCheck, faClipboard, faMoneyBill, faGear, faRightFromBracket } from '@fortawesome/free-solid-svg-icons'
import AccountForm from './features/account/AccountForm'
import PersonalProfile from './features/account/PersonalProfile'
import ChangePassword from './features/account/ChangePassword'
import StaffManagement from './features/account/StaffManagement'
import OrganizationManagement from './features/organization/OrganizationManagement'
import RoomManagement from './features/organization/RoomManagement'
import ClinicalServiceManagement from './features/clinical/ClinicalServiceManagement'
import SchedulingCatalogManagement from './features/scheduling/SchedulingCatalogManagement'
import clinicReception from './assets/clinic-reception-illustration.jpg'
import { clearToken, getCurrentAccount, getToken, login, logout, registerPatient, saveToken } from './services/accountApi'

const DepartmentScheduleManagement = lazy(() => import('./features/scheduling/DepartmentScheduleManagement'))
const StaffAssignments = lazy(() => import('./features/organization/StaffAssignments'))
const OnsiteAppointmentSearch = lazy(() => import('./features/appointment/OnsiteAppointmentSearch'))
const AppointmentSchedule = lazy(() => import('./features/appointment/AppointmentSchedule'))
const PatientMedicalRecords = lazy(() => import('./features/medicalrecord/PatientMedicalRecords'))
const PatientDashboard = lazy(() => import('./features/medicalrecord/PatientDashboard'))
const HeadDashboard = lazy(() => import('./features/reporting/HeadDashboard'))
const CashierDashboard = lazy(() => import('./features/reporting/CashierDashboard'))
const LabDashboard = lazy(() => import('./features/reporting/LabDashboard'))
const DoctorDashboard = lazy(() => import('./features/reporting/DoctorDashboard'))
const AdminDashboard = lazy(() => import('./features/reporting/AdminDashboard'))
const LabTimetable = lazy(() => import('./features/clinical/LabTimetable'))
const DoctorTimetable = lazy(() => import('./features/appointment/DoctorTimetable'))
const DoctorEncounters = lazy(() => import('./features/encounter/DoctorEncounters'))
const AllergenManagement = lazy(() => import('./features/encounter/AllergenManagement'))
const DrugManagement = lazy(() => import('./features/prescription/DrugManagement'))
const LabWorkspace = lazy(() => import('./features/clinical/LabWorkspace'))
const CashierPayments = lazy(() => import('./features/billing/CashierPayments'))

const roleLabels = {
  PATIENT: 'Bệnh nhân', DOCTOR: 'Bác sĩ', LAB_STAFF: 'Nhân viên cận lâm sàng',
  DEPARTMENT_HEAD: 'Trưởng khoa', CASHIER: 'Thu ngân', SYSTEM_ADMIN: 'Quản trị viên',
}

const plannedLinks = [
  { title: 'Lịch khám được giao', icon: faCalendarCheck, roles: ['DOCTOR', 'DEPARTMENT_HEAD'], mode: 'doctor-appointments' },
  { title: 'Khám trực tiếp', icon: faClipboard, roles: ['DOCTOR'], mode: 'doctor-encounters' },
  { title: 'Tiếp nhận cận lâm sàng', icon: faClipboard, roles: ['LAB_STAFF'], mode: 'lab-workspace' },
  { title: 'Thu phí', icon: faMoneyBill, roles: ['CASHIER'], mode: 'cashier-payments', description: 'Tra cứu hóa đơn và xác nhận thanh toán tiền mặt' },
  { title: 'Quản trị', icon: faGear, roles: ['SYSTEM_ADMIN'] },
]

function selectedClinicalPortal(account) {
  try { return sessionStorage.getItem(`suncare.portal.${account.accountId}`) === 'doctor' ? 'doctor' : 'head' } catch { return 'head' }
}

function signedInMode(account) {
  if (account.roles.includes('SYSTEM_ADMIN')) return 'admin-dashboard'
  if (account.roles.includes('PATIENT') && window.location.hash.startsWith('#medical-records')) return 'patient-medical-records'
  if (account.roles.includes('PATIENT')) return 'patient-dashboard'
  if (account.roles.includes('LAB_STAFF')) return 'lab-dashboard'
  if (account.roles.includes('DEPARTMENT_HEAD') && selectedClinicalPortal(account) === 'head') return 'head-dashboard'
  if (account.roles.includes('DOCTOR')) return 'doctor-dashboard'
  if (account.roles.includes('CASHIER')) return 'cashier-dashboard'
  return 'home'
}

function App() {
  const [mode, setMode] = useState('home')
  const [doctorEntry, setDoctorEntry] = useState(null)
  const [labEntry, setLabEntry] = useState(null)
  const [cashierEntry, setCashierEntry] = useState(null)
  const [headEntry, setHeadEntry] = useState(null)
  const [account, setAccount] = useState(null)
  const [authState, setAuthState] = useState(getToken() ? 'loading' : 'guest')
  const [authError, setAuthError] = useState('')
  const [passwordChanged, setPasswordChanged] = useState(false)
  const [logoutBusy, setLogoutBusy] = useState(false)
  const [logoutError, setLogoutError] = useState('')
  const [authClosing, setAuthClosing] = useState(false)
  const logoutDialogRef = useRef(null)
  const authExitTimerRef = useRef(null)
  const dialogExitTimerRef = useRef(null)

  useEffect(() => () => {
    window.clearTimeout(authExitTimerRef.current)
    window.clearTimeout(dialogExitTimerRef.current)
  }, [])

  useEffect(() => {
    const token = getToken()
    if (!token) return
    let active = true
    getCurrentAccount(token).then((current) => {
      if (active) {
        setAccount(current)
        setAuthState('signedIn')
        setMode(signedInMode(current))
      }
    }).catch((error) => {
      if (!active) return
      if (error.status === 401) {
        clearToken()
        setMode('login')
        setAuthError('Phiên đăng nhập đã hết hạn hoặc backend vừa được khởi động lại. Hãy đăng nhập lại để tiếp tục.')
        setAuthState('guest')
      }
      else { setAuthState('error'); setAuthError(error.message) }
    })
    return () => { active = false }
  }, [])

  useEffect(() => {
    if (authState === 'signedIn' && mode !== 'patient-medical-records' && window.location.hash.startsWith('#medical-records')) {
      window.history.replaceState(null, '', window.location.pathname + window.location.search)
    }
  }, [mode, authState])

  async function handleLogin(credentials) {
    const result = await login(credentials)
    const current = await getCurrentAccount(result.accessToken)
    saveToken(result.accessToken)
    setAuthClosing(true)
    await new Promise((resolve) => window.setTimeout(resolve, 180))
    setAccount(current)
    setDoctorEntry(null)
    setLabEntry(null)
    setCashierEntry(null)
    setMode(signedInMode(current))
    setAuthState('signedIn')
    setAuthError('')
    setAuthClosing(false)
  }

  function changeMode(nextMode) {
    window.clearTimeout(authExitTimerRef.current)
    if (authState === 'guest' && (mode === 'login' || mode === 'register') && nextMode === 'home') {
      setAuthClosing(true)
      authExitTimerRef.current = window.setTimeout(() => {
        setMode('home')
        setAuthClosing(false)
      }, 180)
      return
    }
    setAuthClosing(false)
    setMode(nextMode)
  }

  async function handleLogout() {
    setLogoutBusy(true)
    setLogoutError('')
    try {
      await logout(getToken())
      clearToken()
      setAccount(null)
      setAuthState('guest')
      setMode('home')
      closeLogoutDialog()
    } catch (error) { setLogoutError(error.message) }
    finally { setLogoutBusy(false) }
  }

  function openLogoutDialog() {
    setLogoutError('')
    logoutDialogRef.current?.classList.remove('logout-dialog--closing')
    logoutDialogRef.current?.showModal()
  }

  function closeLogoutDialog() {
    const dialog = logoutDialogRef.current
    if (!dialog?.open) return
    dialog.classList.add('logout-dialog--closing')
    window.clearTimeout(dialogExitTimerRef.current)
    dialogExitTimerRef.current = window.setTimeout(() => {
      dialog.close()
      dialog.classList.remove('logout-dialog--closing')
    }, window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 180)
  }

  async function refreshAccount() {
    setAuthError('')
    try {
      setAccount(await getCurrentAccount(getToken()))
    } catch (error) {
      if (error.status === 401) {
        clearToken()
        setAccount(null)
        setAuthState('guest')
        setMode('home')
      }
      setAuthError(error.message)
    }
  }

  const handleSessionExpired = useCallback((message = 'Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại để tiếp tục.') => {
    setPasswordChanged(false)
    clearToken()
    setAccount(null)
    setAuthState('guest')
    setMode('login')
    setAuthError(message)
  }, [])

  function chooseClinicalPortal(portal, entry = null) {
    try { sessionStorage.setItem(`suncare.portal.${account.accountId}`, portal) } catch { /* Navigation remains available without storage. */ }
    setHeadEntry(entry)
    setMode(portal === 'head' ? 'head-dashboard' : 'doctor-dashboard')
  }

  const availableLinks = plannedLinks.filter((link) => account?.roles.some((role) => link.roles.includes(role)))

  return (
      <div className={`flex flex-col bg-clinical-canvas text-clinical-ink ${authState === 'signedIn' && ['onsite-search', 'department-schedule'].includes(mode) ? 'min-h-svh xl:h-svh xl:overflow-hidden' : 'min-h-svh'}`}>
      <header className="shrink-0 border-b border-suncare-200 bg-suncare-50">
        <div className="flex flex-wrap items-center justify-between gap-4 px-4 py-4 sm:px-8 lg:px-14">
          <div className="flex items-center gap-3 text-suncare-900">
            <span className="grid h-11 w-11 place-items-center rounded-xl bg-suncare-400 text-clinical-ink"><FontAwesomeIcon icon={faHeartPulse} /></span>
            <span className="text-lg font-extrabold tracking-wide">SUNCARE <span className="text-clinical-leaf">CLINIC</span></span>
          </div>
          <nav className="flex w-full flex-wrap items-center gap-1 text-sm font-semibold sm:w-auto sm:gap-3" aria-label="Điều hướng tài khoản">
            <button onClick={() => changeMode('home')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Giới thiệu</button>
            {authState === 'signedIn' ? <>
              {account?.roles.includes('DEPARTMENT_HEAD') && <>
                <button onClick={() => chooseClinicalPortal('head')} aria-current={mode === 'head-dashboard' ? 'page' : undefined} className={`rounded-lg px-3 py-2 hover:bg-suncare-100 ${mode === 'head-dashboard' ? 'bg-suncare-100 text-suncare-700' : ''}`}>Dashboard trưởng khoa</button>
                {account.roles.includes('DOCTOR') && <label className='flex items-center gap-2 text-xs'>Portal<select aria-label='Portal đang sử dụng' value={selectedClinicalPortal(account)} onChange={event => chooseClinicalPortal(event.target.value)} className='min-h-11 rounded-lg border border-clinical-border-strong bg-white px-2'><option value='head'>Trưởng khoa</option><option value='doctor'>Bác sĩ</option></select></label>}
              </>}
              {account?.roles.includes('CASHIER') && <button onClick={() => setMode('cashier-dashboard')} aria-current={mode === 'cashier-dashboard' ? 'page' : undefined} className={`rounded-lg px-3 py-2 hover:bg-suncare-100 ${mode === 'cashier-dashboard' ? 'bg-suncare-100 text-suncare-700' : ''}`}>Dashboard thu ngân</button>}
              {account?.roles.includes('LAB_STAFF') && <button onClick={() => setMode('lab-dashboard')} aria-current={mode === 'lab-dashboard' ? 'page' : undefined} className={`rounded-lg px-3 py-2 hover:bg-suncare-100 ${mode === 'lab-dashboard' ? 'bg-suncare-100 text-suncare-700' : ''}`}>Dashboard LAB</button>}
              {account?.roles.includes('DOCTOR') && <button onClick={() => chooseClinicalPortal('doctor')} aria-current={mode === 'doctor-dashboard' ? 'page' : undefined} className={`rounded-lg px-3 py-2 hover:bg-suncare-100 ${mode === 'doctor-dashboard' ? 'bg-suncare-100 text-suncare-700' : ''}`}>Dashboard bác sĩ</button>}
              <button onClick={() => setMode('account')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Tài khoản</button>
              {account?.roles.includes('PATIENT') &&
                <button onClick={() => setMode('patient-dashboard')} aria-current={mode === 'patient-dashboard' ? 'page' : undefined} className={`rounded-lg px-3 py-2 hover:bg-suncare-100 ${mode === 'patient-dashboard' ? 'bg-suncare-100 text-suncare-700' : ''}`}>Trang chủ</button>}
              {account?.roles.includes('SYSTEM_ADMIN') &&
                <button onClick={() => setMode('admin-dashboard')} aria-current={mode === 'admin-dashboard' ? 'page' : undefined} className={`rounded-lg px-3 py-2 hover:bg-suncare-100 ${mode === 'admin-dashboard' ? 'bg-suncare-100 text-suncare-700' : ''}`}>Dashboard</button>}
              {account?.permissions.includes('ACCOUNT_MANAGE') &&
                <button onClick={() => setMode('staff')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Quản lý nhân viên</button>}
              {account?.permissions.includes('CATALOG_MANAGE') &&
                <button onClick={() => setMode('organization')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Khoa và chuyên khoa</button>}
              {account?.permissions.includes('CATALOG_MANAGE') &&
                <button onClick={() => setMode('rooms')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Phòng</button>}
              {account?.permissions.includes('CATALOG_MANAGE') &&
                <button onClick={() => setMode('services')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Dịch vụ & giá CLS</button>}
              {account?.permissions.includes('CATALOG_MANAGE') &&
                <button onClick={() => setMode('allergens')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Chất gây dị ứng</button>}
              {account?.permissions.includes('CATALOG_MANAGE') &&
                <button onClick={() => setMode('drugs')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Thuốc</button>}
              {account?.permissions.includes('CATALOG_MANAGE') &&
                <button onClick={() => setMode('scheduling-catalog')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Ca & giá khám</button>}
              {account?.permissions.includes('ACCOUNT_MANAGE') &&
                <button onClick={() => setMode('assignments')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Phân công</button>}
              {account?.permissions.includes('SCHEDULE_PUBLISH_DEPARTMENT') &&
                <button onClick={() => { try { sessionStorage.setItem(`suncare.portal.${account.accountId}`, 'head') } catch { /* Optional preference. */ } setHeadEntry(null); setMode('department-schedule') }} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Lịch khoa</button>}
              {account?.roles.includes('PATIENT') &&
                <button onClick={() => setMode('onsite-search')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Tìm lịch khám</button>}
              {account?.roles.includes('PATIENT') &&
                <button onClick={() => setMode('patient-appointments')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Lịch hẹn của tôi</button>}
              {account?.roles.includes('PATIENT') &&
                <button onClick={() => { window.location.hash = 'medical-records'; setMode('patient-medical-records') }} aria-current={mode === 'patient-medical-records' ? 'page' : undefined} className={`rounded-lg px-3 py-2 hover:bg-suncare-100 ${mode === 'patient-medical-records' ? 'bg-suncare-100 text-suncare-700' : ''}`}>Lịch sử khám</button>}
              {account?.roles.some((role) => ['DOCTOR', 'LAB_STAFF'].includes(role)) &&
                <button onClick={() => setMode(account.roles.includes('LAB_STAFF') ? 'lab-timetable' : 'doctor-appointments')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Lịch được giao</button>}
              {account?.roles.includes('DOCTOR') &&
                <button onClick={() => { setDoctorEntry(null); setMode('doctor-encounters') }} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Khám trực tiếp</button>}
              {account?.roles.includes('LAB_STAFF') &&
                <button onClick={() => { setLabEntry(null); setMode('lab-workspace') }} className='rounded-lg px-3 py-2 hover:bg-suncare-100'>Cận lâm sàng</button>}
              {account?.roles.includes('CASHIER') &&
                <button onClick={() => { setCashierEntry(null); setMode('cashier-payments') }} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Thu phí</button>}
              <button onClick={openLogoutDialog} className="rounded-lg bg-suncare-100 px-3 py-2 hover:bg-suncare-200">Đăng xuất</button>
            </> : <>
              <button onClick={() => changeMode('login')} className="rounded-lg px-3 py-2 hover:bg-suncare-100">Đăng nhập</button>
              <button onClick={() => changeMode('register')} className="rounded-lg bg-suncare-400 px-4 py-2 text-clinical-ink hover:bg-suncare-500">Đăng ký</button>
            </>}
          </nav>
        </div>
      </header>

      <main className={authState === 'guest' ? 'flex w-full flex-1 flex-col' : ['head-dashboard', 'cashier-dashboard', 'lab-dashboard', 'doctor-dashboard', 'patient-dashboard', 'admin-dashboard', 'patient-medical-records', 'patient-appointments', 'doctor-appointments', 'doctor-encounters', 'allergens', 'drugs', 'cashier-payments', 'lab-workspace', 'lab-timetable'].includes(mode) ? 'w-full flex-1 px-4 py-6 sm:px-6 sm:py-8 lg:px-8' : mode === 'onsite-search' ? 'flex w-full flex-1 flex-col px-3 py-3 sm:px-5 lg:px-8 xl:min-h-0 xl:overflow-hidden' : mode === 'department-schedule' ? 'flex min-h-0 w-full flex-1 flex-col px-3 py-3 sm:px-5 lg:px-8 xl:overflow-hidden' : 'mx-auto w-full max-w-6xl flex-1 px-4 py-6 sm:px-6 sm:py-10'}>
        {authState === 'signedIn' && mode === 'drugs' && account?.permissions.includes('CATALOG_MANAGE') &&
          <Suspense fallback={<p role='status'>Đang tải danh mục thuốc...</p>}>
            <DrugManagement key={account.accountId} onSessionExpired={handleSessionExpired} />
          </Suspense>}
        {authState === 'signedIn' && mode === 'head-dashboard' && account?.roles.includes('DEPARTMENT_HEAD') &&
          <Suspense fallback={<p role='status'>Dashboard...</p>}><HeadDashboard onSessionExpired={handleSessionExpired}
            onNavigate={entry => { setHeadEntry(entry); setMode('department-schedule') }} /></Suspense>}
        {authState === 'signedIn' && mode === 'cashier-dashboard' && account?.roles.includes('CASHIER') &&
          <Suspense fallback={<p role='status'>Dashboard...</p>}><CashierDashboard onSessionExpired={handleSessionExpired}
            onNavigate={entry => { setCashierEntry(entry); setMode('cashier-payments') }} /></Suspense>}
        {authState === 'signedIn' && mode === 'lab-dashboard' && account?.roles.includes('LAB_STAFF') &&
          <Suspense fallback={<p role='status'>Đang tải Dashboard...</p>}><LabDashboard onSessionExpired={handleSessionExpired}
            onNavigate={(target, entry) => { setLabEntry(entry || null); setMode(target) }} /></Suspense>}
        {authState === 'signedIn' && mode === 'doctor-dashboard' && account?.roles.includes('DOCTOR') &&
          <Suspense fallback={<p role='status'>Đang tải Dashboard...</p>}><DoctorDashboard onSessionExpired={handleSessionExpired}
            onNavigate={(target, entry) => { setDoctorEntry(entry || null); setMode(target) }} /></Suspense>}
        {authState === 'signedIn' && mode === 'admin-dashboard' && account?.roles.includes('SYSTEM_ADMIN') &&
          <Suspense fallback={<p role='status'>Đang tải Dashboard...</p>}><AdminDashboard onSessionExpired={handleSessionExpired} /></Suspense>}
        {authState === 'signedIn' && mode === 'patient-dashboard' && account?.roles.includes('PATIENT') &&
          <Suspense fallback={<p role='status'>Đang tải trang chủ...</p>}><PatientDashboard onSessionExpired={handleSessionExpired}
            onNavigate={(target) => { if (target === 'patient-medical-records') window.location.hash = 'medical-records'; setMode(target) }}
            onOpenRecord={(id, tab) => { window.location.hash = `medical-records?encounter=${encodeURIComponent(id)}&tab=${tab}`; setMode('patient-medical-records') }} /></Suspense>}
        {authError && <div role={passwordChanged ? 'status' : 'alert'} className={`mb-6 rounded-xl border p-4 ${passwordChanged ? 'border-clinical-border bg-clinical-leaf-soft text-clinical-success' : 'border-rose-200 bg-rose-50 text-rose-700'}`}>{authError}</div>}
        {authState === 'loading' && <p role="status" className="rounded-2xl bg-white p-6">Đang kiểm tra phiên đăng nhập...</p>}
        {authState === 'error' && <button onClick={() => window.location.reload()} className="rounded-xl bg-suncare-700 px-5 py-3 text-white">Thử kết nối lại</button>}
        {authState === 'guest' && (mode === 'login' || mode === 'register') &&
          <AccountForm mode={mode} closing={authClosing} onModeChange={changeMode} onLogin={handleLogin} onRegister={registerPatient} />}
        {authState === 'guest' && mode === 'home' && <>
          <section className="bg-suncare-100 md:grid md:min-h-[34rem] md:grid-cols-[0.92fr_1.08fr]">
            <div className="flex flex-col justify-center px-5 py-12 sm:px-10 lg:px-14 lg:py-20">
              <p className="font-semibold text-suncare-700">Suncare Clinic · Chăm sóc ngoại trú</p>
              <h1 className="mt-4 max-w-2xl text-4xl font-bold leading-tight sm:text-5xl lg:text-6xl">Chăm sóc sức khỏe bắt đầu từ sự an tâm.</h1>
              <p className="mt-6 max-w-xl text-base leading-8 text-clinical-muted">Suncare xây dựng hành trình khám ngoại trú tại một cơ sở: từ đăng ký tài khoản, đặt lịch, thăm khám đến theo dõi kết quả. Bạn có thể bắt đầu bằng tài khoản bệnh nhân.</p>
              <div className="mt-8 flex flex-wrap gap-3">
                <button onClick={() => changeMode('register')} className="rounded-xl bg-suncare-400 px-5 py-3 font-semibold text-clinical-ink hover:bg-suncare-500">Đăng ký tài khoản</button>
                <button onClick={() => changeMode('login')} className="rounded-xl border border-suncare-700 px-5 py-3 font-semibold text-suncare-700 hover:bg-suncare-200">Đăng nhập</button>
              </div>
            </div>
            <div className="relative min-h-72 sm:min-h-96 md:min-h-full">
              <img src={clinicReception} alt="Minh họa không gian tiếp đón tại một phòng khám" className="absolute inset-0 h-full w-full object-cover" />
            </div>
          </section>
          <section className="bg-clinical-leaf-soft px-5 py-12 sm:px-10 lg:px-14 lg:py-16" aria-labelledby="care-title">
            <div className="grid gap-8 lg:grid-cols-[0.8fr_1.2fr] lg:gap-16">
              <div>
                <h2 id="care-title" className="max-w-md text-3xl font-bold leading-tight sm:text-4xl">Một hành trình khám được thiết kế rõ từng bước</h2>
                <p className="mt-4 max-w-md leading-7 text-clinical-muted">Đặt lịch qua Website hoặc Android và đến khám trực tiếp tại phòng khám Suncare.</p>
              </div>
              <div className="grid gap-5 sm:grid-cols-2">
                <article className="border-l-4 border-clinical-leaf pl-5">
                  <h3 className="text-xl font-bold">Khám trực tiếp</h3>
                  <p className="mt-3 leading-7 text-clinical-muted">Theo quy trình dự kiến, bệnh nhân chọn chuyên khoa, ngày và ca khám. Hệ thống phân bác sĩ phù hợp với lịch đã công bố.</p>
                </article>
                <article className="border-l-4 border-suncare-600 pl-5">
                  <h3 className="text-xl font-bold">Thanh toán tại phòng khám</h3>
                  <p className="mt-3 leading-7 text-clinical-muted">Thanh toán phí khám và cận lâm sàng bằng tiền mặt hoặc MoMo qua mã QR trên hóa đơn.</p>
                </article>
              </div>
            </div>
          </section>
          <div className="grid md:grid-cols-2">
            <section className="bg-clinical-gold-soft px-5 py-12 sm:px-10 lg:px-14" aria-labelledby="departments-title">
              <FontAwesomeIcon icon={faHeartPulse} className="text-2xl text-clinical-leaf" aria-hidden="true" />
              <h2 id="departments-title" className="mt-5 text-2xl font-bold">Khoa và chuyên khoa</h2>
              <p className="mt-3 max-w-lg leading-7 text-clinical-muted">Danh mục cụ thể đang được cập nhật. Khi được công bố, bạn sẽ có thể xem chuyên khoa trước khi chọn lịch khám.</p>
            </section>
            <section className="bg-suncare-200 px-5 py-12 sm:px-10 lg:px-14" aria-labelledby="doctors-title">
              <FontAwesomeIcon icon={faClipboard} className="text-2xl text-suncare-700" aria-hidden="true" />
              <h2 id="doctors-title" className="mt-5 text-2xl font-bold">Đội ngũ bác sĩ</h2>
              <p className="mt-3 max-w-lg leading-7 text-clinical-muted">Thông tin bác sĩ và lịch làm việc đang được cập nhật. Suncare sẽ hiển thị danh sách sau khi có dữ liệu được xác nhận.</p>
            </section>
          </div>
        </>}
        {authState === 'signedIn' && mode === 'home' && <>
          <section className="rounded-2xl border border-suncare-200 bg-suncare-100 p-7 text-clinical-ink sm:p-10">
            <p className="text-sm font-semibold text-suncare-700">Suncare Clinic</p>
            <h1 className="mt-3 text-3xl font-bold sm:text-4xl">{account ? `Xin chào, ${account.loginName}` : 'Chào mừng đến Suncare Clinic'}</h1>
            <p className="mt-4 max-w-2xl text-sm leading-7 text-clinical-muted">Các chức năng dành cho tài khoản của bạn sẽ xuất hiện tại đây khi được triển khai.</p>
          </section>
          {account && <section className="mt-8 grid gap-5 lg:grid-cols-[1fr_1.3fr]">
            <article className="rounded-2xl border border-clinical-border bg-white p-6">
              <h2 className="text-lg font-bold">Tài khoản hiện tại</h2>
              <p className="mt-3 text-sm text-clinical-muted">Mã tài khoản: {account.accountId}</p>
              <p className="mt-2 text-sm text-clinical-muted">Vai trò: {account.roles.map((role) => roleLabels[role] || role).join(', ') || 'Chưa được cấp vai trò'}</p>
              <button onClick={refreshAccount} className="mt-5 text-sm font-semibold text-suncare-700 hover:underline">Làm mới quyền</button>
            </article>
            <article className="rounded-2xl border border-clinical-border bg-white p-6">
              <h2 className="text-lg font-bold">Điều hướng theo vai trò</h2>
              {availableLinks.length === 0 ? <p className="mt-3 text-sm text-clinical-muted">Chưa có mục phù hợp với vai trò hiện tại.</p> :
                <div className="mt-4 grid gap-3 sm:grid-cols-2">{availableLinks.map((link) => link.mode
                  ? <button key={link.title} type="button" onClick={() => { if (link.mode === 'doctor-encounters') setDoctorEntry(null); if (link.mode === 'lab-workspace') setLabEntry(null); if (link.mode === 'cashier-payments') setCashierEntry(null); setMode(link.mode) }} className="rounded-xl bg-clinical-canvas p-4 text-left text-sm hover:bg-suncare-50 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-suncare-700"><FontAwesomeIcon icon={link.icon} className="mr-2 text-suncare-700" />{link.title}<p className="mt-1 text-xs text-clinical-muted">{link.description || 'Mở danh sách lịch khám được phân cho bạn'}</p></button>
                  : <div key={link.title} className="rounded-xl bg-clinical-canvas p-4 text-sm"><FontAwesomeIcon icon={link.icon} className="mr-2 text-suncare-700" />{link.title}<p className="mt-1 text-xs text-clinical-muted">Sẽ triển khai ở bước sau</p></div>)}</div>}
            </article>
          </section>}
        </>}
        {authState === 'signedIn' && mode === 'account' &&
          <><PersonalProfile account={account} onSessionExpired={handleSessionExpired} />
            <ChangePassword key={account.accountId} account={account} onSessionExpired={handleSessionExpired}
              onPasswordChanged={(message) => { handleSessionExpired(message); setPasswordChanged(true) }} /></>}
        {authState === 'signedIn' && mode === 'staff' && account?.permissions.includes('ACCOUNT_MANAGE') &&
          <StaffManagement currentAccountId={account.accountId} onSessionExpired={handleSessionExpired} />}
        {authState === 'signedIn' && mode === 'organization' && account?.permissions.includes('CATALOG_MANAGE') &&
          <OrganizationManagement onSessionExpired={handleSessionExpired} />}
        {authState === 'signedIn' && mode === 'rooms' && account?.permissions.includes('CATALOG_MANAGE') &&
          <RoomManagement onSessionExpired={handleSessionExpired} />}
        {authState === 'signedIn' && mode === 'assignments' && account?.permissions.includes('ACCOUNT_MANAGE') &&
          <Suspense fallback={<p role='status' className='rounded-xl border border-clinical-border bg-white p-6'>Đang tải phân công...</p>}>
            <StaffAssignments onSessionExpired={handleSessionExpired} />
          </Suspense>}
        {authState === 'signedIn' && mode === 'services' && account?.permissions.includes('CATALOG_MANAGE') &&
          <ClinicalServiceManagement onSessionExpired={handleSessionExpired} />}
        {authState === 'signedIn' && mode === 'allergens' && account?.permissions.includes('CATALOG_MANAGE') &&
          <Suspense fallback={<p role='status'>Đang tải danh mục...</p>}><AllergenManagement onSessionExpired={handleSessionExpired} /></Suspense>}
        {authState === 'signedIn' && mode === 'scheduling-catalog' && account?.permissions.includes('CATALOG_MANAGE') &&
          <SchedulingCatalogManagement onSessionExpired={handleSessionExpired} />}
        {authState === 'signedIn' && mode === 'department-schedule' && account?.permissions.includes('SCHEDULE_PUBLISH_DEPARTMENT') &&
          <Suspense fallback={<p role="status" className="rounded-xl border border-clinical-border bg-white p-6">Đang tải màn hình phân lịch...</p>}>
            <DepartmentScheduleManagement initialEntry={headEntry} account={account} onSessionExpired={handleSessionExpired} />
          </Suspense>}
        {authState === 'signedIn' && mode === 'patient-medical-records' && account?.roles.includes('PATIENT') &&
          <Suspense fallback={<p role='status'>Đang tải hồ sơ y tế...</p>}><PatientMedicalRecords onSessionExpired={handleSessionExpired} /></Suspense>}
        {authState === 'signedIn' && mode === 'onsite-search' && account?.roles.includes('PATIENT') &&
          <Suspense fallback={<p role='status' className='rounded-xl border border-clinical-border bg-white p-6'>Đang tải tìm lịch...</p>}>
            <OnsiteAppointmentSearch onSessionExpired={handleSessionExpired} />
          </Suspense>}
        {authState === 'signedIn' && mode === 'patient-appointments' && account?.roles.includes('PATIENT') &&
          <Suspense fallback={<p role='status' className='rounded-xl border border-clinical-border bg-white p-6'>Đang tải lịch hẹn...</p>}>
            <AppointmentSchedule account={account} onSessionExpired={handleSessionExpired} />
          </Suspense>}
        {authState === 'signedIn' && mode === 'doctor-appointments' && account?.roles.includes('DOCTOR') &&
          <Suspense fallback={<p role='status' className='rounded-xl border border-clinical-border bg-white p-6'>Đang tải lịch được giao...</p>}>
            <DoctorTimetable key={account.accountId} account={account} onSessionExpired={handleSessionExpired} />
          </Suspense>}
        {authState === 'signedIn' && mode === 'doctor-encounters' && account?.roles.includes('DOCTOR') &&
          <Suspense fallback={<p role='status' className='p-6'>Đang tải màn khám...</p>}>
            <DoctorEncounters key={`${account.accountId}-${JSON.stringify(doctorEntry)}`} initialEntry={doctorEntry}
              onSessionExpired={handleSessionExpired} />
          </Suspense>}
        {authState === 'signedIn' && mode === 'lab-timetable' && account?.roles.includes('LAB_STAFF') &&
          <Suspense fallback={<p role='status'>Đang tải lịch được giao...</p>}>
            <LabTimetable key={account.accountId} onSessionExpired={handleSessionExpired} />
          </Suspense>}
        {authState === 'signedIn' && mode === 'lab-workspace' && account?.roles.includes('LAB_STAFF') &&
          <Suspense fallback={<p role='status'>Đang tải cận lâm sàng...</p>}>
            <LabWorkspace initialEntry={labEntry} key={`${account.accountId}-${JSON.stringify(labEntry)}`} account={account} onSessionExpired={handleSessionExpired} />
          </Suspense>}
        {authState === 'signedIn' && mode === 'cashier-payments' && account?.roles.includes('CASHIER') &&
          <Suspense fallback={<p role='status'>Đang tải màn thu phí...</p>}>
            <CashierPayments initialEntry={cashierEntry} key={`${account.accountId}-${JSON.stringify(cashierEntry)}`} accountId={account.accountId} onSessionExpired={handleSessionExpired} />
          </Suspense>}
      </main>
      <dialog ref={logoutDialogRef} aria-labelledby="logout-title" aria-describedby="logout-description"
        onCancel={(event) => { event.preventDefault(); if (!logoutBusy) closeLogoutDialog() }}
        onClick={(event) => { if (event.target === event.currentTarget && !logoutBusy) closeLogoutDialog() }}
        className="logout-dialog m-auto w-[min(27rem,calc(100%-2rem))] overflow-hidden rounded-2xl border border-clinical-border bg-white p-0 text-clinical-ink shadow-2xl backdrop:bg-clinical-ink/60">
        <div className="p-6 sm:p-7">
          <div className="flex items-start gap-4">
            <span className="grid h-12 w-12 shrink-0 place-items-center rounded-xl bg-suncare-100 text-lg text-suncare-700" aria-hidden="true"><FontAwesomeIcon icon={faRightFromBracket} /></span>
            <div>
              <h2 id="logout-title" className="text-xl font-bold">Bạn muốn đăng xuất?</h2>
              <p id="logout-description" className="mt-2 text-sm leading-6 text-clinical-muted">Bạn có thể đăng nhập lại bất cứ lúc nào để tiếp tục sử dụng tài khoản.</p>
            </div>
          </div>
          {logoutError && <p role="alert" className="mt-5 rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{logoutError}</p>}
        </div>
        <div className="grid grid-cols-2 gap-3 border-t border-clinical-border bg-clinical-canvas px-6 py-4 sm:px-7">
          <button type="button" autoFocus disabled={logoutBusy} onClick={closeLogoutDialog} className="min-h-11 rounded-xl border border-clinical-border-strong bg-white px-3 font-semibold hover:bg-suncare-50 disabled:opacity-60">Ở lại</button>
          <button type="button" disabled={logoutBusy} onClick={handleLogout} className="min-h-11 rounded-xl bg-suncare-400 px-3 font-semibold text-clinical-ink hover:bg-suncare-500 disabled:opacity-60">{logoutBusy ? 'Đang xử lý...' : 'Đăng xuất'}</button>
        </div>
      </dialog>
    </div>
  )
}

export default App

