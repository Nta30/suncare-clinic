import { getToken } from './accountApi'

export async function getLabDashboard(signal) {
  let response
  try {
    response = await fetch('/api/lab/dashboard', {
      headers: { Authorization: `Bearer ${getToken()}`, Accept: 'application/json' },
      cache: 'no-store', signal: AbortSignal.any([signal, AbortSignal.timeout(30000)])
    })
  } catch (error) {
    if (signal.aborted) throw error
    throw new Error('Không tải được trang chủ. Kiểm tra kết nối và thử lại.', { cause: error })
  }
  const body = await response.json().catch(() => null)
  if (!response.ok) throw Object.assign(new Error(body?.message || 'Không tải được Dashboard LAB.'), { status: response.status })
  if (!body) throw new Error('Máy chủ trả về dữ liệu không hợp lệ.')
  return body
}
