import { getToken } from './accountApi'

async function request(path, signal, data, key, method = data ? 'POST' : 'GET') {
  let response
  try {
    response = await fetch(`/api/lab${path}`, {
      signal: signal ? AbortSignal.any([signal, AbortSignal.timeout(20000)]) : AbortSignal.timeout(20000),
      method,
      headers: {
        Accept: 'application/json', Authorization: `Bearer ${getToken()}`,
        ...(data ? { 'Content-Type': 'application/json', 'Idempotency-Key': key } : {})
      },
      ...(data ? { body: JSON.stringify(data) } : {}),
      cache: 'no-store'
    })
  } catch (error) {
    if (signal?.aborted) throw error
    throw new Error('Không nhận được phản hồi. Hãy tải lại để kiểm tra trạng thái trước khi thử lại.', { cause: error })
  }
  let body
  try {
    body = JSON.parse(await response.text(), (name, value, context) => {
      if (name !== 'numericValue' || typeof value !== 'number') return value
      // decimal(18,6) can exceed JavaScript precision: keep the server's digits.
      if (context?.source) return context.source
      if (Number.isSafeInteger(value)) return String(value)
      throw new Error('Trình duyệt không đọc chính xác kết quả số. Hãy cập nhật trình duyệt.')
    })
  } catch (cause) {
    throw Object.assign(new Error(cause instanceof SyntaxError ? 'Phản hồi không hợp lệ. Hãy thử tải lại dữ liệu.' : cause.message), { status: response.ok ? undefined : response.status })
  }
  if (!response.ok) {
    const error = new Error(body?.message || 'Không tải được dữ liệu cận lâm sàng.')
    error.status = response.status
    error.code = body?.code
    error.fieldErrors = body?.fieldErrors
    throw error
  }
  return body
}

export const getLabAssignments = (signal, current = true) => request(`/assignments?current=${current}`, signal)
export const getLabQueue = (roomId, signal) => request(`/orders?roomId=${roomId}`, signal)
export const getLabCounts = (roomId, signal) => request(`/counts?roomId=${roomId}`, signal)
export const getLabOrder = (id, roomId, signal) => request(`/orders/${id}?roomId=${roomId}`, signal)
export const actOnLabOrder = (id, action, data, key) => request(`/orders/${id}/${action}`, null, data, key)
export const getLabResultConfiguration = (id, roomId, signal) => request(`/orders/${id}/result-config?roomId=${roomId}`, signal)
export const getLabResult = (id, roomId, signal) => request(`/orders/${id}/result?roomId=${roomId}`, signal)
export const saveLabResultDraft = (id, data, key) => request(`/orders/${id}/result/draft`, null, data, key, 'PUT')
export const transitionLabResult = (id, resultId, action, data, key) => request(`/orders/${id}/results/${resultId}/${action}`, null, data, key)
export const getLabHistory = (page, signal) => request(`/history?page=${page}`, signal)
export const getLabHistoryOrder = (id, roomId, signal) => request(`/history/${id}?roomId=${roomId}`, signal)
