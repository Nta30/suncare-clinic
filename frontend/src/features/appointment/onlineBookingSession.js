export const onlineBookingStorageKey = (accountId) => `suncare.online-booking.${accountId}`

export function readOnlineBooking(accountId) {
  try {
    const saved = JSON.parse(sessionStorage.getItem(onlineBookingStorageKey(accountId)))
    const date = saved?.command?.booking?.date
    if (saved?.command?.key && /^\d{4}-\d{2}-\d{2}$/.test(date) && Number.isFinite(Date.parse(date))) return saved
  } catch { /* An unreadable browser session has no recoverable request. */ }
  return null
}
