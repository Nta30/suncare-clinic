import { getToken } from './accountApi'

async function request(path = '', method = 'GET', data, idempotencyKey, signal) {
  const token = getToken()
  if (!token) {
    const error = new Error('Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.')
    error.status = 401
    throw error
  }
  let response
  try {
    response = await fetch(path.startsWith('/api/') ? path : `/api/doctor/encounters${path}`, {
      method,
      headers: { Accept: 'application/json', Authorization: `Bearer ${token}`, ...(data ? { 'Content-Type': 'application/json' } : {}), ...(idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {}) },
      ...(data ? { body: JSON.stringify(data) } : {}),
      cache: 'no-store',
      signal: signal || (method === 'GET' ? AbortSignal.timeout(20000) : undefined),
    })
  } catch (failure) {
    if (failure.name === 'TimeoutError') throw new Error(method === 'GET' ? 'Tải dữ liệu quá thời gian chờ. Hãy thử lại.' : 'Chưa nhận được phản hồi. Hãy thử lại cùng yêu cầu để xác minh kết quả.', { cause: failure })
    throw new Error('Không kết nối được máy chủ. Hãy thử lại sau.', { cause: failure })
  }
  let body
  try {
    body = (path.includes('/invoices') || path.includes('/clinical-orders') || path.includes('/clinical-results') || path.endsWith('/billing-summary'))
      ? JSON.parse(await response.text(), (key, value, context) => {
        if (!['amount', 'totalAmount', 'unitPrice', 'outstandingAmount', 'numericValue'].includes(key) || typeof value !== 'number') return value
        if (context?.source) return context.source
        if (Number.isSafeInteger(value)) return String(value)
        throw new Error(key === 'numericValue' ? 'Trình duyệt không đọc chính xác kết quả số. Hãy cập nhật trình duyệt.' : 'Trình duyệt không đọc chính xác số tiền này. Hãy cập nhật trình duyệt.')
      })
      : await response.json()
  } catch (failure) {
    if (!(failure instanceof SyntaxError)) throw failure
    body = null
  }
  if (!response.ok) {
    const error = new Error(body?.message || `Không xử lý được yêu cầu (HTTP ${response.status}).`)
    error.status = response.status
    error.code = body?.code
    error.fieldErrors = body?.fieldErrors || {}
    throw error
  }
  if (!body || typeof body !== 'object') throw new Error('Máy chủ trả về dữ liệu lượt khám không hợp lệ.')
  return body
}

export function getEncounterWorklist(filters) {
  return request(`?${new URLSearchParams(filters)}`).then((body) => {
    if (!Array.isArray(body.items) || !Number.isInteger(body.page) || !Number.isInteger(body.totalElements)) throw new Error('Danh sách lượt khám không hợp lệ.')
    return body
  })
}

export function getEncounter(id) {
  return request(`/${id}`)
}

export function startEncounter(id) {
  return request(`/${id}/start`, 'POST', { presenceConfirmed: true }, undefined, AbortSignal.timeout(20000))
}

export function completeEncounter(id) {
  return request(`/${id}/complete`, 'POST', { completionConfirmed: true }, undefined, AbortSignal.timeout(20000))
}

export function savePatientHistory(encounterId, itemId, data) {
  return request(`/${encounterId}/histories${itemId == null ? '' : `/${itemId}`}`, itemId == null ? 'POST' : 'PUT', data)
}

export function savePatientAllergy(encounterId, itemId, data) {
  return request(`/${encounterId}/allergies${itemId == null ? '' : `/${itemId}`}`, itemId == null ? 'POST' : 'PUT', data)
}

export const getEncounterClinical = (id) => request(`/${id}/clinical`)
export const getEncounterDocument = (id, prescriptionId) => request(`/${id}/clinical/print-detail${prescriptionId == null ? '' : `?prescriptionId=${prescriptionId}`}`)
export const getClinicalOrders = (id, signal) => request(`/${id}/clinical-orders`, 'GET', undefined, undefined, signal ? AbortSignal.any([signal, AbortSignal.timeout(20000)]) : AbortSignal.timeout(20000))
export const getClinicalOrderOptions = (id, search, signal) => request(`/${id}/clinical-orders/options?${new URLSearchParams({ search })}`, 'GET', undefined, undefined, signal ? AbortSignal.any([signal, AbortSignal.timeout(20000)]) : AbortSignal.timeout(20000))
export const createClinicalOrder = (id, data, key) => request(`/${id}/clinical-orders`, 'POST', data, key, AbortSignal.timeout(20000))
export const getClinicalOrderCancellation = (id, orderId, signal) => request(`/${id}/clinical-orders/${orderId}/cancellation`, 'GET', undefined, undefined,
  signal ? AbortSignal.any([signal, AbortSignal.timeout(20000)]) : AbortSignal.timeout(20000))
export const cancelClinicalOrder = (id, orderId, body, key) => request(`/${id}/clinical-orders/${orderId}/cancel`, 'POST', body, key, AbortSignal.timeout(20000))
export const searchSymptoms = (search, signal) => request(`/api/doctor/symptoms?${new URLSearchParams({ search })}`, 'GET', undefined, undefined,
  signal ? AbortSignal.any([signal, AbortSignal.timeout(15000)]) : AbortSignal.timeout(15000))
export const getEncounterInvoices = (id) => request(`/${id}/invoices`)
export const getInvoicePrintDetail = (id, invoiceId, signal) => request(`/${id}/invoices/${invoiceId}/print-detail`, 'GET', undefined, undefined,
  signal ? AbortSignal.any([signal, AbortSignal.timeout(20000)]) : AbortSignal.timeout(20000))
export const getEncounterBillingSummary = (id) => request(`/${id}/billing-summary`)
export const createExaminationInvoice = (id, key) => request(`/${id}/invoices`, 'POST', undefined, key)
export const issueExaminationInvoice = (id, invoiceId, version, key) => request(`/${id}/invoices/${invoiceId}/issue`, 'POST', { version }, key)
export const saveEncounterNotes = (id, data) => request(`/${id}/clinical/notes`, 'PUT', data)
export const recordVitalSign = (id, data, key) => request(`/${id}/clinical/vitals`, 'POST', data, key)
export const saveDiagnosis = (id, diagnosisId, data, key) => request(`/${id}/clinical/diagnoses${diagnosisId == null ? '' : `/${diagnosisId}`}`, diagnosisId == null ? 'POST' : 'PUT', data, key)
export const searchDiagnosisConcepts = (search, page = 1, groups = false, signal) => request(
  `/api/doctor/diagnosis-concepts/search?${new URLSearchParams({ search, page, groups })}`,
  'GET', undefined, undefined,
  signal ? AbortSignal.any([signal, AbortSignal.timeout(15000)]) : AbortSignal.timeout(15000),
)
export const getPreviousEncounters = (contextId, page = 1) => request(`/${contextId}/history?${new URLSearchParams({ page })}`)
export const getPreviousEncounter = (contextId, id) => request(`/${contextId}/history/${id}`)

const reviewSignal = (signal) => signal ? AbortSignal.any([signal, AbortSignal.timeout(20000)]) : AbortSignal.timeout(20000)
export const getClinicalResults = (id, signal) => request(`/${id}/clinical-results`, 'GET', undefined, undefined, reviewSignal(signal))
export const getClinicalResult = (id, resultId, signal) => request(`/${id}/clinical-results/${resultId}`, 'GET', undefined, undefined, reviewSignal(signal))
export const reviewClinicalResult = (id, resultId, body, key) => request(`/${id}/clinical-results/${resultId}/review`, 'POST', body, key, reviewSignal())
export async function readDoctorClinicalImage(id, resultId, fileId, signal) {
  let response
  try {
    response = await fetch(`/api/doctor/encounters/${id}/clinical-results/${resultId}/attachments/${fileId}/content`, {
      headers: { Authorization: `Bearer ${getToken()}` }, signal: reviewSignal(signal), cache: 'no-store',
    })
  } catch (error) {
    if (signal?.aborted) throw error
    throw new Error('Không tải được ảnh kết quả. Hãy thử xem lại.', { cause: error })
  }
  if (!response.ok) {
    const body = await response.json().catch(() => null)
    throw Object.assign(new Error(body?.message || 'Không tải được ảnh kết quả.'), { status: response.status, code: body?.code })
  }
  return response.blob()
}

export const prepareInvoiceMomo = (encounterId, invoiceId) => request(`/${encounterId}/invoices/${invoiceId}/momo-checkout`, 'POST', undefined, undefined, AbortSignal.timeout(45000))
