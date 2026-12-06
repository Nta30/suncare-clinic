import { getToken } from './accountApi'

export async function getAdminDashboard(query, signal) {
  const response = await fetch(`/api/admin/dashboard?${new URLSearchParams(query)}`, {
    headers: { Authorization: `Bearer ${getToken()}`, Accept: 'application/json' },
    cache: 'no-store', signal: AbortSignal.any([signal, AbortSignal.timeout(30000)])
  })
  const body = await response.json().catch(() => null)
  if (!response.ok) throw Object.assign(new Error(body?.message || 'Không tải được Dashboard. Vui lòng thử lại.'), { status: response.status })
  if (!body) throw new Error('Máy chủ trả về dữ liệu không hợp lệ.')
  return body
}
