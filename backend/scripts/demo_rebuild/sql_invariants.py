"""Postconditions must pass before a historical clone transaction can commit."""
from decimal import Decimal
from dry_run import foreign_key_edges,sha


def verify(c,state,baseline,manifest):
    _,orphans,missing=foreign_key_edges(state)
    if orphans or missing:raise ValueError('FK or CommandReceipt orphan')
    deleted={t['table']:set(str(k) for k in t['deleteIds']) for t in manifest['reset']['tables']}
    for table,old_rows in baseline['tables'].items():
        if table in ('DemoDailyCounter','DemoNumberReservation'):continue
        current_hashes={sha(row) for row in state['tables'][table]}
        for row in old_rows:
            key=[row['result_version_id'],row['file_id']] if table=='ResultAttachment' else row.get('id')
            if str(key) in deleted.get(table,set()):continue
            approved={'DepartmentHeadAssignment':{141,142,703,704},'StaffDepartment':{5168,5169,5170,7628,7629,7630,7631}}
            if row.get('id') in approved.get(table,set()):
                current=next(r for r in state['tables'][table] if r['id']==row['id'])
                expected={**row,'valid_from':__import__('datetime').datetime(2026,10,5,17)}
                if sha({k:v for k,v in current.items() if k!='version'})!=sha({k:v for k,v in expected.items() if k!='version'}):raise ValueError('Unauthorized tenure change')
                continue
            # Tables with composite PK but no id use their complete old payload.
            if sha(row) not in current_hashes:
                raise ValueError('Protected baseline changed: '+table)
    invoices=[r for r in state['tables']['Invoice'] if r['code'].startswith('DR03INV')]
    debt=Decimal(0);paid=Decimal(0)
    for invoice in invoices:
        lines=[r for r in state['tables']['InvoiceLine'] if r['invoice_id']==invoice['id']]
        if sum((r['amount'] for r in lines),Decimal(0))!=invoice['total_amount']:raise ValueError('Invoice total mismatch')
        if sum(r['line_type']=='EXAMINATION' for r in lines)!=1:raise ValueError('Duplicate/missing examination fee')
        line_ids={r['id'] for r in lines}
        allocation=sum((r['amount'] for r in state['tables']['PaymentAllocation'] if r['invoice_line_id'] in line_ids),Decimal(0))
        debt+=invoice['total_amount']-allocation
        payments=[r for r in state['tables']['Payment'] if r['invoice_id']==invoice['id']]
        if sum((r['amount'] for r in payments),Decimal(0))!=allocation:raise ValueError('Payment/allocation mismatch')
        paid+=allocation
        for line in lines:
            price=next(r for r in state['tables']['ServicePrice'] if r['id']==line['price_id'])
            if line['unit_price']!=price['amount'] or line['quantity']*line['unit_price']!=line['amount']:raise ValueError('Price snapshot mismatch')
            allocated=sum((r['amount'] for r in state['tables']['PaymentAllocation'] if r['invoice_line_id']==line['id']),Decimal(0))
            if allocated>line['amount']:raise ValueError('Over allocation')
    for e in [r for r in state['tables']['Encounter'] if r['code'].startswith('DR03ENC')]:
        status=e['status'];orders=[r for r in state['tables']['ClinicalOrder'] if r['encounter_id']==e['id']]
        inv=[i for i in invoices if i['encounter_id']==e['id']]
        if status in ('COMPLETED','WAITING_CLS'):
            for i in inv:
                p=sum((r['amount'] for r in state['tables']['Payment'] if r['invoice_id']==i['id'] and r['status']=='CONFIRMED'),Decimal(0))
                if p!=i['total_amount']:raise ValueError('Completed/waiting encounter still owes money')
        if status=='COMPLETED':
            if not any(r['encounter_id']==e['id'] and r['diagnosis_type']=='FINAL' for r in state['tables']['Diagnosis']):raise ValueError('Missing FINAL')
            if any(r['encounter_id']==e['id'] and r['status']=='DRAFT' for r in state['tables']['Prescription']):raise ValueError('Draft prescription at complete')
            for o in orders:
                versions=[r for r in state['tables']['ResultVersion'] if r['order_id']==o['id']]
                result=max(versions,key=lambda r:r['version_no'])
                if result['status']!='PUBLISHED' or not any(r['result_version_id']==result['id'] and r['encounter_id']==e['id'] for r in state['tables']['ClinicalReview']):raise ValueError('Current result unreviewed')
        snapshots=[r for r in state['tables']['EncounterHistorySnapshot'] if r['encounter_id']==e['id']]
        if len(snapshots)!=(0 if status=='PLANNED' else 1):raise ValueError('Snapshot not unique')
        for o in orders:
            queues=[q for q in state['tables']['ClinicalQueueEntry'] if q['order_id']==o['id']]
            if o['fully_paid_at'] is None or o['expires_at']-o['fully_paid_at']!=__import__('datetime').timedelta(days=10):raise ValueError('CLS paid deadline invalid')
            if o['started_at'] is not None and o['started_at']>=o['expires_at']:raise ValueError('CLS started outside validity')
            for q in queues:
                if q['accepted_by'] is None:raise ValueError('Accepted LAB actor missing')
                duty=[a for a in state['tables']['WorkAssignment'] if a['staff_id']==q['accepted_by'] and a['room_id']==q['room_id'] and a['starts_at']<=q['accepted_at']<a['ends_at']]
                if len(duty)!=1:raise ValueError('LAB not on duty')
    return {'fkAndReceipts':'PASS','oldRowsPreserved':'PASS','invoicePriceAllocation':'PASS',
            'encounterClinicalReviewSnapshot':'PASS','labDutyValidity':'PASS',
            'paidAmount':str(paid),'outstandingAmount':str(debt)}
