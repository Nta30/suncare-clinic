import { cashierRequest } from './billingApi'

export const getRefundRequests = (filters) => cashierRequest(`/refund-requests?${new URLSearchParams(filters)}`)
export const getRefundDetail = (id) => cashierRequest(`/refund-requests/${id}`)
export const sendRefundCommand = (command) => cashierRequest(`/refund-requests/${command.id}/${command.action}`, {
  method: 'POST',
  headers: { 'Content-Type': 'application/json', 'Idempotency-Key': command.key },
  body: JSON.stringify(command.body),
})
