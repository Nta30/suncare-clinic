import { getToken } from './accountApi'

const root = '/api/patient/medical-records'
async function read(path, signal, image = false) {
  const token = getToken()
  if (!token) throw Object.assign(new Error('Phiên đăng nhập đã hết hạn.'), { status: 401 })
  let response
  try {
    response = await fetch(`${root}${path}`, {
      headers: { Authorization: `Bearer ${token}`, Accept: image ? 'image/*' : 'application/json' },
      cache: 'no-store', signal: signal ? AbortSignal.any([signal, AbortSignal.timeout(30000)]) : AbortSignal.timeout(30000)
    })
  } catch (error) {
    if (signal?.aborted) throw error
    throw new Error('Không tải được hồ sơ y tế. Kiểm tra kết nối và thử lại.', { cause: error })
  }
  if (!response.ok) {
    const body = await response.json().catch(() => null)
    throw Object.assign(new Error(body?.message || 'Không tải được hồ sơ được công bố.'), { status: response.status, code: body?.code })
  }
  if (image) {
    if (!['image/png', 'image/jpeg'].includes(response.headers.get('Content-Type')?.split(';')[0])) throw new Error('Máy chủ trả về ảnh không hợp lệ.')
    return response.blob()
  }
  // Preserve SQL decimal text, including large result values and prescription quantities.
  return JSON.parse(await response.text(), (key, value, context) => {
    if (!['numericValue', 'quantity'].includes(key) || typeof value !== 'number') return value
    if (context?.source) return context.source
    if (Number.isSafeInteger(value)) return String(value)
    throw new Error('Trình duyệt chưa hỗ trợ đọc chính xác giá trị số. Vui lòng cập nhật trình duyệt.')
  })
}

export const getMedicalRecords = (query, signal) => read(`?${new URLSearchParams(query)}`, signal)
export const getMedicalRecord = (id, signal) => read(`/${encodeURIComponent(id)}`, signal)
export const getMedicalRecordImages = (id, resultId, signal) => read(`/${id}/results/${resultId}/attachments`, signal)
export const readMedicalRecordImage = (id, resultId, fileId, signal) => read(`/${id}/results/${resultId}/attachments/${fileId}/content`, signal, true)
