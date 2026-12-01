import { getToken } from './accountApi'

const path = (orderId, resultId) => `/api/lab/orders/${orderId}/results/${resultId}/attachments`
async function checked(response) {
  if (response.ok) return response
  const body = await response.json().catch(() => null)
  throw Object.assign(new Error(body?.message || 'Chưa xử lý được ảnh đính kèm.'), { status: response.status, code: body?.code })
}
async function request(url, options = {}) {
  try {
    return await checked(await fetch(url, { ...options, cache: 'no-store',
      signal: options.signal ? AbortSignal.any([options.signal, AbortSignal.timeout(45000)]) : AbortSignal.timeout(45000),
      headers: { Authorization: `Bearer ${getToken()}`, ...options.headers } }))
  } catch (error) {
    if (error.status || options.signal?.aborted) throw error
    throw new Error('Không nhận được phản hồi xử lý ảnh. Hãy tải lại danh sách trước khi thử lại.', { cause: error })
  }
}
export const getClinicalImagePolicy = (signal) => request('/api/lab/media-policy', { signal }).then((response) => response.json())
export const getClinicalImages = (orderId, resultId, roomId, signal) => request(`${path(orderId, resultId)}?roomId=${roomId}`, { signal }).then((response) => response.json())
export const readClinicalImage = (orderId, resultId, roomId, fileId, signal) => request(`${path(orderId, resultId)}/${fileId}/content?roomId=${roomId}`, { signal }).then((response) => response.blob())
export const deleteClinicalImage = (orderId, resultId, roomId, fileId, version) => request(`${path(orderId, resultId)}/${fileId}`, {
  method: 'DELETE', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ roomId, version })
}).then((response) => response.json())

export function uploadClinicalImage(orderId, resultId, roomId, version, file, key, onProgress, signal) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest()
    const body = new FormData()
    body.append('file', file)
    body.append('roomId', roomId)
    body.append('version', version)
    xhr.open('POST', path(orderId, resultId))
    xhr.timeout = 120000
    xhr.setRequestHeader('Authorization', `Bearer ${getToken()}`)
    xhr.setRequestHeader('Idempotency-Key', key)
    xhr.upload.onprogress = (event) => { if (event.lengthComputable) onProgress(Math.round(event.loaded * 100 / event.total)) }
    const abort = () => xhr.abort()
    const done = () => signal?.removeEventListener('abort', abort)
    xhr.onload = () => {
      done()
      let response
      try { response = JSON.parse(xhr.responseText) } catch { reject(new Error('Phản hồi upload không hợp lệ. Hãy tải lại danh sách.')); return }
      if (xhr.status >= 200 && xhr.status < 300) resolve(response)
      else reject(Object.assign(new Error(response?.message || 'Tải ảnh không thành công.'), { status: xhr.status, code: response?.code }))
    }
    xhr.onerror = xhr.ontimeout = () => { done(); reject(new Error('Mất phản hồi tải ảnh. Hãy tải lại danh sách trước khi thử lại.')) }
    xhr.onabort = () => { done(); reject(new DOMException('Đã dừng tải ảnh.', 'AbortError')) }
    signal?.addEventListener('abort', abort, { once: true })
    if (signal?.aborted) { done(); reject(new DOMException('Đã dừng tải ảnh.', 'AbortError')); return }
    xhr.send(body)
  })
}
