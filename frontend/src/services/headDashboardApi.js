import { getToken } from './accountApi'

export async function getHeadDashboard(query, signal) {
  let response
  try {
    response = await fetch(`/api/head/dashboard?${new URLSearchParams(query)}`, {
      headers: { Authorization: `Bearer ${getToken()}`, Accept: 'application/json' },
      cache: 'no-store', signal: AbortSignal.any([signal, AbortSignal.timeout(30000)])
    })
  } catch (error) {
    if (signal.aborted) throw error
    throw new Error('Không tải được trang chủ. Kiểm tra kết nối và thử lại.', { cause: error })
  }
  const body = await response.json().catch(() => null)
  if (!response.ok) throw Object.assign(new Error(body?.message || 'Không tải được Dashboard trưởng khoa.'), { status: response.status })
  if (!body) throw new Error('Máy chủ trả về dữ liệu không hợp lệ.')
  return body
}
