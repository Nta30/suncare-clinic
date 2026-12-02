async function requestAppointments(path, token, method = 'GET', payload) {
  let response
  try {
    response = await fetch(path, {
      method,
      signal: AbortSignal.timeout(20000),
      ...(payload === undefined ? {} : { body: JSON.stringify(payload) }),
      headers: {
        Accept: 'application/json',
        Authorization: `Bearer ${token}`,
        ...(payload === undefined ? {} : { 'Content-Type': 'application/json' }),
      },
      cache: 'no-store',
    })
  } catch {
    throw new Error('Không kết nối được máy chủ. Hãy thử tải lại sau.')
  }

  const body = await response.json().catch(() => null)
  if (!response.ok) {
    const error = new Error(response.status === 502 || response.status === 503
      ? 'Không kết nối được backend. Hãy kiểm tra Spring Boot đang chạy rồi thử lại.'
      : body?.message || `Không tải được lịch hẹn (HTTP ${response.status}).`)
    error.status = response.status
    error.code = body?.code
    error.fieldErrors = body?.fieldErrors
    throw error
  }
  if (body == null || typeof body !== 'object') throw new Error('Máy chủ trả về dữ liệu lịch khám không hợp lệ.')
  return body
}

function appointmentList(path, token) {
  return requestAppointments(path, token).then((body) => {
    if (!Array.isArray(body)) throw new Error('Máy chủ trả về danh sách lịch không hợp lệ.')
    return body
  })
}

export function getPatientAppointments(token) {
  return appointmentList('/api/patient/appointments', token)
}

export function getDoctorAppointments(token) {
  return appointmentList('/api/doctor/appointments', token)
}

export function getPatientAppointment(token, appointmentId) {
  return requestAppointments(`/api/patient/appointments/${appointmentId}`, token)
}

export function cancelOnlineAppointment(token, appointmentId) {
  return requestAppointments(`/api/patient/appointments/${appointmentId}/cancel`, token, 'POST')
}

export function getOnlineCancellation(token, appointmentId) {
  return requestAppointments(`/api/patient/appointments/${appointmentId}/cancel`, token)
}

export function getOnlinePrevisit(token, appointmentId, isDoctor = false) {
  return requestAppointments(`/api/${isDoctor ? 'doctor' : 'patient'}/appointments/${appointmentId}/previsit`, token)
}

export function submitOnlinePrevisit(token, appointmentId, declaration) {
  return requestAppointments(`/api/patient/appointments/${appointmentId}/previsit`, token, 'POST', declaration)
}

export function getDoctorAppointment(token, appointmentId) {
  return requestAppointments(`/api/doctor/appointments/${appointmentId}`, token)
}

export function getDoctorTimetable(token, from, to) {
  return appointmentList(`/api/doctor/appointments/timetable?${new URLSearchParams({ from, to })}`, token)
}

export function getDoctorShiftSlots(token, assignmentId) {
  return appointmentList(`/api/doctor/appointments/timetable/${assignmentId}/slots`, token)
}

export function getDoctorSlotPatient(token, slotId) {
  return requestAppointments(`/api/doctor/appointments/timetable/slots/${slotId}/patient`, token)
}
