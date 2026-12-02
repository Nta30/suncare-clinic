import { getToken } from './accountApi'

export async function reportVideoParticipation(appointmentId, connectionId, joined, accessToken) {
  const path = `/api/video/appointments/${encodeURIComponent(appointmentId)}/participation/${connectionId}`
  const authorization = `Bearer ${accessToken}`
  for (let attempt = 0; attempt < 3; attempt++) {
    const response = await fetch(path, {
      method: joined ? 'PUT' : 'DELETE',
      headers: { Authorization: authorization },
      keepalive: true,
      signal: AbortSignal.timeout(5000),
    }).catch(() => null)
    if (response?.ok) return
    if (response && response.status < 500) break
    if (attempt < 2) await new Promise((resolve) => setTimeout(resolve, 500 * (attempt + 1)))
  }
  throw new Error('Chưa đồng bộ được lịch sử kết nối video.')
}

export async function requestVideoToken(appointmentId, signal) {
  let response
  try {
    response = await fetch(`/api/video/appointments/${encodeURIComponent(appointmentId)}/token`, {
      method: 'POST',
      cache: 'no-store',
      signal: AbortSignal.any([signal, AbortSignal.timeout(15000)]),
      headers: { Accept: 'application/json', Authorization: `Bearer ${getToken()}` },
    })
  } catch {
    throw new Error('Không thể liên hệ máy chủ. Hãy thử kết nối lại.')
  }
  const body = await response.json().catch(() => null)
  if (!response.ok) {
    throw Object.assign(new Error(body?.message || 'Không thể lấy quyền vào phòng video.'), { status: response.status })
  }
  if (!body?.token || !body.url?.startsWith('wss://')) {
    throw new Error('Thông tin kết nối video không hợp lệ.')
  }
  return body
}
