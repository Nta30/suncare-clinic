import test from 'node:test'
import assert from 'node:assert/strict'
import {
  clinicalTotals,
  canCancelClinicalOrder,
  encounterSteps,
  performingDepartment
} from './clinicalOrderState.js'

test('department is derived only from a valid room or a single supported department', () => {
  const service = {
    rooms: [
      { roomId: 1, departmentId: 4 },
      { roomId: 2, departmentId: 4 }
    ]
  }
  assert.equal(performingDepartment(service, ''), 4)
  assert.equal(performingDepartment(service, '2'), 4)
  assert.equal(performingDepartment(service, '999'), null)
  assert.equal(performingDepartment(null, ''), null)
  service.rooms.push({ roomId: 3, departmentId: 5 })
  assert.equal(performingDepartment(service, ''), null)
  assert.equal(performingDepartment(service, '3'), 5)
})
test('three/four steps preserve stable identities and billing is always last', () => {
  assert.deepEqual(
    encounterSteps(false).map(([key]) => key),
    ['clinical', 'treatment', 'invoices']
  )
  assert.deepEqual(
    encounterSteps(true).map(([key]) => key),
    ['clinical', 'orders', 'treatment', 'invoices']
  )
})
test('CLS totals preserve integer precision and use actual line allocation', () => {
  const rows = [
    {
      amount: '9007199254740993',
      paidAmount: '50000',
      outstandingAmount: '9007199254690993'
    }
  ]
  assert.deepEqual(clinicalTotals(rows), {
    total: 9007199254740993n,
    paid: 50000n,
    outstanding: 9007199254690993n
  })
})
test('only cancelled financial lines are excluded; expired paid orders keep their money', () => {
  assert.deepEqual(
    clinicalTotals([{ status: 'CANCELLED', lineStatus: 'ACTIVE', amount: '150000', paidAmount: '150000', outstandingAmount: '0' }, { lineStatus: 'CANCELLED' }]),
    { total: 150000n, paid: 150000n, outstanding: 0n }
  )
  assert.equal(clinicalTotals([{ amount: '150000', paidAmount: null }]), null)
})

test('manual cancellation is only offered for verified unpaid active pending orders', () => {
  const unpaid = { status: 'PENDING_PAYMENT', lineStatus: 'ACTIVE', invoiceStatus: 'ISSUED', paymentStatus: 'UNPAID', paidAmount: '0', fullyPaidAt: null }
  assert.equal(canCancelClinicalOrder(unpaid), true)
  assert.equal(canCancelClinicalOrder({ ...unpaid, invoiceStatus: 'DRAFT', paymentStatus: 'NOT_DUE' }), true)
  for (const patch of [
    { paymentStatus: 'PARTIAL', paidAmount: '50000' },
    { paymentStatus: 'PAID' }, { fullyPaidAt: '2026-12-04T00:00:00Z' },
    { paidAmount: null }, { lineStatus: 'CANCELLED' }, { invoiceStatus: 'VOID' },
    { status: 'READY' }, { status: 'ACCEPTED' }, { status: 'IN_PROGRESS' }, { status: 'CANCELLED' }
  ]) assert.equal(canCancelClinicalOrder({ ...unpaid, ...patch }), false)
  assert.equal(canCancelClinicalOrder(null), false)
})
