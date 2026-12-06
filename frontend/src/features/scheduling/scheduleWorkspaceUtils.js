export const today = () => new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10)
export const addDays = (day, count) => {
  const date = new Date(`${day}T12:00:00Z`)
  date.setUTCDate(date.getUTCDate() + count)
  return date.toISOString().slice(0, 10)
}
export const monday = (day) => addDays(day, -((new Date(`${day}T12:00:00Z`).getUTCDay() + 6) % 7))
export const dateLabel = (day) => new Date(`${day}T12:00:00Z`).toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', timeZone: 'UTC' })
export const statusLabel = { DRAFT: 'Bản nháp', PUBLISHED: 'Đã công bố', CANCELLED: 'Đã bỏ' }
export const utc = (value) => Date.parse(value.endsWith('Z') ? value : `${value}Z`)
export const interval = (day, shift) => [Date.parse(`${day}T${shift.localStart}+07:00`), Date.parse(`${day}T${shift.localEnd}+07:00`)]
export const overlaps = (a, start, end) => utc(a.startsAt) < end && start < utc(a.endsAt)
export function peakStaff(items, start, end) {
  const events = items.filter(a => overlaps(a, start, end)).flatMap(a => [
    [Math.max(start, utc(a.startsAt)), 1], [Math.min(end, utc(a.endsAt)), -1],
  ]).sort((a, b) => a[0] - b[0] || a[1] - b[1])
  let count = 0
  let peak = 0
  for (const [, change] of events) { count += change; peak = Math.max(peak, count) }
  return peak
}
