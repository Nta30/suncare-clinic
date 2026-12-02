import { getToken } from './accountApi'

async function request(path, options = {}) {
  let response
  try {
    response = await fetch(`/api/appointments/online${path}`, {
      ...options,
      cache: 'no-store',
      signal: AbortSignal.timeout(45000),
      headers: { Accept: 'application/json', Authorization: `Bearer ${getToken()}`, ...options.headers },
    })
  } catch {
    throw new Error('Không nhận được phản hồi từ máy chủ. Hãy thử lại.')
  }
  const body = await response.json().catch(() => null)
  if (!response.ok) {
    throw Object.assign(new Error(body?.message || `Yêu cầu thất bại (HTTP ${response.status}).`), { status: response.status })
  }
  if (!body) throw new Error('Máy chủ trả về dữ liệu không hợp lệ.')
  return body
}

export const findOnlineSlots = (filters) => request(`/slots?${new URLSearchParams(filters)}`)
export const createOnlineHold = (booking, key) => request('/holds', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key },
  body: JSON.stringify(booking),
})
export const openOnlineMomo = (holdCode) => request(`/holds/${encodeURIComponent(holdCode)}/momo-checkout`, { method: 'POST' })
export const getOnlineHoldStatus = (holdCode) => request(`/holds/${encodeURIComponent(holdCode)}`)
export const reconcileOnlineHold = (holdCode) => request(`/holds/${encodeURIComponent(holdCode)}/momo-reconciliation`, { method: 'POST' })

export async function scanOnlineDemo(key, cashier = false) {
  const path = cashier ? '/api/cashier/invoices/demo-scan' : '/api/appointments/online/demo-scan'
  const response = await fetch(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ key }),
    signal: AbortSignal.timeout(15000),
  })
  const body = await response.json()
  if (!response.ok || !body.confirmed) throw new Error(body.message || 'Không xác nhận được thanh toán thử.')
}
