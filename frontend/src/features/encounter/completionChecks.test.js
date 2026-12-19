import test from 'node:test'
import assert from 'node:assert/strict'
import { completionChecks } from './completionChecks.js'

const eligible = () => ({
  encounterId: 1,
  clinical: { diagnoses: [{ diagnosisType: 'FINAL' }] },
  billing: { invoices: [{ invoice: { status: 'ISSUED', lines: [{ lineType: 'EXAMINATION', status: 'ACTIVE' }] }, paymentStatus: 'PAID' }] },
  prescriptions: [], blockers: [],
})

test('AT18: no prescription with saved FINAL and paid examination passes when actual orders are empty', () => {
  const rows = completionChecks({ ...eligible(), orders: [], results: [] })
  assert.deepEqual(rows.slice(0, 4).map((row) => row.status), ['pass', 'pass', 'pass', 'pass'])
  assert.equal(rows[4].status, 'pass')
})
test('AT34: unpaid, partially allocated or draft examination invoices fail', () => {
  for (const paymentStatus of ['UNPAID', 'PARTIAL', 'NOT_DUE']) {
    const data = eligible()
    data.billing.invoices[0].paymentStatus = paymentStatus
    assert.equal(completionChecks(data)[1].status, 'fail')
  }
  const data = eligible()
  data.billing.invoices[0].invoice.status = 'DRAFT'
  assert.equal(completionChecks(data)[1].status, 'fail')
  data.billing.invoices = []
  assert.equal(completionChecks(data)[1].status, 'fail')
})
test('PRELIMINARY and cancelled examination lines cannot satisfy completion', () => {
  const data = eligible()
  data.clinical.diagnoses[0].diagnosisType = 'PRELIMINARY'
  data.billing.invoices[0].invoice.lines[0].status = 'CANCELLED'
  assert.equal(completionChecks(data)[0].status, 'fail')
  assert.equal(completionChecks(data)[1].status, 'fail')
})
test('draft prescriptions and unsaved input fail with specific reasons', () => {
  const data = eligible()
  data.prescriptions = [{ status: 'DRAFT' }]
  data.blockers = ['Chẩn đoán đang soạn.']
  const rows = completionChecks(data)
  assert.equal(rows[2].status, 'fail')
  assert.equal(rows[3].detail, 'Chẩn đoán đang soạn.')
  data.prescriptions[0].status = 'ISSUED'
  assert.equal(completionChecks(data)[2].status, 'pass')
})
test('never infer order absence from paid or cancelled invoice lines', () => {
  const data = eligible()
  data.billing.invoices[0].invoice.lines.push({ lineType: 'CLS', status: 'CANCELLED' })
  assert.equal(completionChecks(data)[4].status, 'warning')
})
test('missing API data remains warning rather than fabricated success', () => {
  const rows = completionChecks({})
  assert.deepEqual(rows.map((row) => row.status), ['warning', 'warning', 'warning', 'pass', 'warning'])
})

test('unfinished orders block even with paid invoices and reviewed results', () => {
  const data = eligible()
  data.orders = [{ status: 'PENDING_PAYMENT', paymentStatus: 'UNPAID' }, { status: 'READY', paymentStatus: 'PAID' }]
  const cls = completionChecks(data)[4]
  assert.equal(cls.status, 'fail')
  assert.match(cls.detail, /2 chỉ định chưa hoàn thành/)
  data.orders = []
  assert.equal(completionChecks(data)[4].status, 'pass')
})

test('current published version must have its own review for the correct Encounter', () => {
  const data = { ...eligible(), orders: [{ id: 10, status: 'COMPLETED' }], results: [
    { orderId: 10, resultId: 20, current: false, review: { encounterId: 1, resultVersionId: 20 } },
    { orderId: 10, resultId: 21, current: true, review: null },
  ] }
  assert.equal(completionChecks(data)[4].status, 'fail')
  data.results[1].review = { encounterId: 2, resultVersionId: 21 }
  assert.equal(completionChecks(data)[4].status, 'fail')
  data.results[1].review = { encounterId: 1, resultVersionId: 20 }
  assert.equal(completionChecks(data)[4].status, 'fail')
  data.results[1].review.resultVersionId = 21
  assert.equal(completionChecks(data)[4].status, 'pass')
  data.orders.push({ id: 11, status: 'COMPLETED' })
  assert.equal(completionChecks(data)[4].status, 'fail')
})

test('expired cancelled orders keep active paid lines and unallocated MoMo does not block', () => {
  const data = { ...eligible(), orders: [{ id: 10, status: 'CANCELLED' }], results: [] }
  data.billing.invoices[0].invoice.lines.push({ lineType: 'CLS', status: 'ACTIVE' })
  data.billing.unallocatedAmount = '50000'
  assert.ok(completionChecks(data).every(row => row.status === 'pass'))
})

test('missing result configuration remains unverified for completed orders', () => {
  assert.equal(completionChecks({ ...eligible(), orders: [{ id: 10, status: 'COMPLETED' }] })[4].status, 'warning')
})
