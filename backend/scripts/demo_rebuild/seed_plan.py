"""Deterministic in-memory DEMO scenarios. No SQL, HTTP, credentials or writer."""
from collections import Counter, defaultdict
from datetime import date, datetime, timedelta, timezone
from copy import deepcopy
import hashlib
import json

RUN_ID = 'suncare-demo-20261006-20261206-v2'
PERIODS = [('2026-10-06','2026-10-11'),('2026-10-12','2026-10-18'),
           ('2026-10-19','2026-10-25'),('2026-10-26','2026-11-01'),
           ('2026-11-02','2026-11-08'),('2026-11-09','2026-11-15'),
           ('2026-11-16','2026-11-22'),('2026-11-23','2026-11-29'),
           ('2026-11-30','2026-12-06')]
VN = timezone(timedelta(hours=7))


def build_plan():
    rows = defaultdict(list)
    commands = []

    def add(table, key, **values):
        row = {'key': key, **values}
        rows[table].append(row)
        return row

    def command(kind, resource, key):
        receipt_key = hashlib.sha256(f'{RUN_ID}:{kind}:{key}'.encode()).hexdigest()
        commands.append({'kind': kind, 'resource': resource, 'key': key,
                         'idempotencyKey': receipt_key})
        add('CommandReceipt', receipt_key, resource=resource, resourceKey=key, kind=kind)
        add('AuditEvent', receipt_key, resource=resource, resourceKey=key, kind=kind,
            provenance='PLANNED_TEST_IMPORT_NOT_PROVIDER_EVIDENCE')

    for p in range(30):
        key = f'patient:{p:02}'
        if p:
            add('Patient', key, simulated=True, fullName=f'DEMO Patient {p+1:02}',
                code=f'DEMO_REBUILD_PAT_{p+1:02}', birthDate=f'{1980+p}-01-01')
            add('Account', key, owner=key, role='PATIENT', loginName=f'demo.rebuild.patient{p+1:02}',credentials='EXTERNAL_AT_EXECUTION_ONLY')
            add('AccountRole', key, account=key, role='PATIENT')
        add('PatientHistory', key, patient=key, simulated=True)
        add('PatientAllergy', key, patient=key, allergenId=None,
            otherNote='DEMO: suspected environmental allergen, unverified self-report',
            severity='UNKNOWN', isActive=True)

    for kind, count, role in [('doctor',5,'DOCTOR'),('lab',1,'LAB_STAFF'),('cashier',1,'CASHIER')]:
        for n in range(count):
            key = f'new-{kind}:{n}'
            add('Staff', key, simulated=True, fullName=f'DEMO {kind.title()} {n+1:02}',
                code=f'DEMO_REBUILD_{kind.upper()}_{n+1:02}')
            add('Account', key, owner=key, role=role, loginName=f'demo.rebuild.{kind}{n+1:02}',credentials='EXTERNAL_AT_EXECUTION_ONLY')
            add('AccountRole', key, account=key, role=role)
            if kind == 'doctor':
                add('StaffSpecialty', key, staff=key, specialtyId=2033)

    slots = {}
    for w, (lo, hi) in enumerate(PERIODS):
        for dep in (3077,3078,503,502):
            key = f'week:{w}:department:{dep}'
            add('WorkSchedule', key, departmentId=dep, start=lo, end=hi, status='PUBLISHED')
            command('SCHEDULE_CREATE', 'WorkSchedule', key)
            day = date.fromisoformat(lo)
            while day <= date.fromisoformat(hi):
                # XN staff rests Tuesday; CDHA staff rests Wednesday. DEMO_LAB has 2 rotating staff.
                if not ((dep == 503 and day.weekday() == 1) or (dep == 502 and day.weekday() == 2)):
                    for shift, start_hour, end_hour in [(551,8,12),(590,14,18)]:
                        slot_no = (day-date(2026,10,6)).days*2+(shift==590)
                        staff = (f'doctor:{slot_no%6}' if dep == 3077 else
                                 f'lab-main:{slot_no%2}' if dep == 3078 else f'lab:{dep}')
                        if dep == 3077 and day == date(2026,12,6) and shift == 590:
                            staff = 'doctor:0'  # actual demo.doctor gets the open demo cases
                        room = {3077:5038,3078:5039,503:949,502:948}[dep]
                        akey = f'{key}:{day}:{shift}'
                        row = add('WorkAssignment', akey, schedule=key, departmentId=dep,
                                  staff=staff, roomId=room, shiftId=shift, date=str(day),
                                  startsAt=datetime.combine(day,datetime.min.time(),VN).replace(hour=start_hour).astimezone(timezone.utc).isoformat(),
                                  endsAt=datetime.combine(day,datetime.min.time(),VN).replace(hour=end_hour).astimezone(timezone.utc).isoformat(),
                                  capacity=24 if dep==3077 else None,
                                  mode='ONSITE' if dep==3077 else 'LAB')
                        slots[dep,str(day),shift] = row
                        command('SCHEDULE_ADD', 'WorkAssignment', akey)
                day += timedelta(days=1)
            command('SCHEDULE_PUBLISH', 'WorkSchedule', key)

    def assignment(dep, day, shift=551):
        return slots[dep,day,shift]['key']

    for n in range(60):
        patient = n if n<30 else (n-30)%30
        status = 'COMPLETED' if n<38 else 'IN_PROGRESS' if n<48 else 'WAITING_CLS' if n<50 else 'PLANNED'
        # 30 orders on 12 encounters; each weekly LAB batch has linked work.
        if n<9:
            day = str(date.fromisoformat(PERIODS[n][0])+timedelta(days=2 if n==0 else 3))
        elif n<38:
            day = str(date(2026,12,1)+timedelta(days=(n-9)%5))
        else:
            day = '2026-12-06'
        if n==9:day='2026-12-03'
        shift = 590 if n>=38 else 551
        key = f'encounter:{n:02}'
        add('Appointment', key, patient=f'patient:{patient:02}', assignment=assignment(3077,day,shift), date=day, status='COMPLETED' if status=='COMPLETED' else 'BOOKED')
        add('Encounter', key, appointment=key, patient=f'patient:{patient:02}', date=day, status=status)
        add('PrevisitResponse', key, appointment=key, simulated=True)
        add('AppointmentEvent', key+':booked', appointment=key, state='BOOKED')
        add('EncounterEvent', key+':planned', encounter=key, state='PLANNED')
        command('BOOK', 'Appointment', key)
        if status=='PLANNED':
            continue
        add('EncounterHistorySnapshot', key, encounter=key, patient=f'patient:{patient:02}')
        add('VitalSign', key, encounter=key, template='TASK01_APPROVED_VITALS')
        add('EncounterEvent', key+':start', encounter=key, state='IN_PROGRESS')
        command('START', 'Encounter', key)
        command('VITALS', 'VitalSign', key)
        add('Diagnosis', key, encounter=key, conceptCode='J06.9', simulated=True,
            type='FINAL' if status=='COMPLETED' else 'PRELIMINARY')
        command('DIAGNOSIS', 'Diagnosis', key)
        paid = status in ('COMPLETED','WAITING_CLS')
        add('Invoice', key, encounter=key, status='DRAFT' if n in (46,47) else 'ISSUED')
        # Amounts deliberately unresolved until historical existing price coverage passes.
        add('InvoiceLine', key+':exam', invoice=key, type='EXAMINATION', priceReference='EXISTING_EFFECTIVE_PRICE_REQUIRED')
        command('INVOICE_CREATE','Invoice',key)
        if n not in (46,47):command('INVOICE_ISSUE','Invoice',key)
        if paid:
            add('Payment', key, invoice=key, method='CASH', simulated=True, amountReference='SUM_EFFECTIVE_LINES')
            add('PaymentAllocation', key+':exam', payment=key, line=key+':exam')
            command('CASH','Payment',key)
        order_indexes = [0,1,2] if n<8 else [0,1] if n==8 else [0,2] if n==9 else [1] if n==48 else [2] if n==49 else []
        for service_index in order_indexes:
            service,dep = [(544,503),(568,502),(3048,3078)][service_index]
            order = key+':cls:'+str(service)
            result = order+':v1'
            result_status = 'DRAFT' if n==49 else 'PUBLISHED'
            order_status = 'IN_PROGRESS' if n==49 else 'COMPLETED'
            add('ClinicalOrder', order, encounter=key, serviceId=service, departmentId=dep,
                status=order_status, fullyPaid=True, paidDay=day, result=result)
            add('InvoiceLine', order, invoice=key, order=order, type='CLS', priceReference='EXISTING_EFFECTIVE_PRICE_REQUIRED')
            add('PaymentAllocation', order, payment=key, line=order)
            add('ClinicalQueueEntry', order, order=order, roomId={503:949,502:948,3078:5039}[dep],
                assignment=assignment(dep,day,shift), status='STARTED' if n==49 else 'DONE')
            add('ResultVersion', result, order=order, encounter=key, version=1, current=True,
                status=result_status, simulated=True)
            if service==544:
                for value in range(20):
                    add('ResultValue', result+f':value:{value}', result=result, template='TASK01_APPROVED_CBC', position=value)
            if service==568:
                add('FileObject', result+':image', source='OWNER_PROVIDED_IMAGE_REQUIRED', storage='SQL')
                add('ResultAttachment', result+':image', result=result, file=result+':image')
            states=['PENDING_PAYMENT','READY','QUEUED','ACCEPTED','IN_PROGRESS']
            if result_status=='PUBLISHED':states.append('COMPLETED')
            for state in states:add('ClinicalOrderEvent', order+':'+state, order=order, state=state)
            for action in ['ORDER','ACCEPT','LAB_START','RESULT_SAVE']:
                command(action, 'ClinicalOrder' if action!='RESULT_SAVE' else 'ResultVersion', order if action!='RESULT_SAVE' else result)
            if result_status=='PUBLISHED':
                command('RESULT_CONFIRM','ResultVersion',result)
                command('RESULT_PUBLISH','ResultVersion',result)
            if n<10:
                add('ClinicalReview', result, result=result, encounter=key, reviewedVersion=1)
                command('REVIEW','ResultVersion',result)
            else:
                add('EncounterEvent',key+':wait',encounter=key,state='WAITING_CLS')
        if n<10:
            add('EncounterEvent',key+':wait',encounter=key,state='WAITING_CLS')
            add('EncounterEvent',key+':resume',encounter=key,state='IN_PROGRESS')
        if status=='COMPLETED':
            if n<30:
                add('Prescription',key,encounter=key,status='ISSUED',template='EXISTING_APPROVED_RX309')
                add('PrescriptionItem',key,prescription=key,drugId=85,template='EXISTING_APPROVED_RX309')
                command('PRESCRIPTION_CREATE','Prescription',key)
                command('PRESCRIPTION_ISSUE','Prescription',key)
            add('EncounterEvent',key+':complete',encounter=key,state='COMPLETED')
            add('AppointmentEvent',key+':complete',appointment=key,state='COMPLETED')
            command('COMPLETE','Encounter',key)

    for p in range(30):
        command('HISTORY','PatientHistory',f'patient:{p:02}')
        command('ALLERGY','PatientAllergy',f'patient:{p:02}')
    return {'runId':RUN_ID,'rows':dict(rows),'commands':commands,
            'unresolvedTables':['StaffDepartment','DepartmentHeadAssignment','ServicePrice'],
            'writerImplemented':False,'databaseWritesAllowed':False}


def validate_plan(plan):
    rows = plan['rows']
    for table, values in rows.items():
        assert len({r['key'] for r in values})==len(values), f'duplicate {table}'
    assert len({c['idempotencyKey'] for c in plan['commands']})==len(plan['commands'])
    assert len(rows['Appointment'])==len(rows['Encounter'])==60
    assert len({r['encounter'] for r in rows['ClinicalOrder']})==12
    assert Counter(r['status'] for r in rows['Encounter'])=={'COMPLETED':38,'IN_PROGRESS':10,'WAITING_CLS':2,'PLANNED':10}
    index={t:{r['key']:r for r in values} for t,values in rows.items()}
    for enc in rows['Encounter']:
        key=enc['key'];assert key in index['Appointment']
        if enc['status'] in ('COMPLETED','WAITING_CLS'):
            assert key in index['Payment']
            lines=[r for r in rows['InvoiceLine'] if r['invoice']==key]
            for line in lines:assert line['key'] in index['PaymentAllocation']
        if enc['status']=='COMPLETED':
            assert index['Diagnosis'][key]['type']=='FINAL'
            assert index['Invoice'][key]['status']=='ISSUED'
            for order in rows['ClinicalOrder']:
                if order['encounter']==key:
                    assert index['ResultVersion'][order['result']]['status']=='PUBLISHED'
                    assert order['result'] in index['ClinicalReview']
    for review in rows['ClinicalReview']:
        result=index['ResultVersion'][review['result']]
        assert result['version']==review['reviewedVersion'] and result['encounter']==review['encounter']
    for queue in rows['ClinicalQueueEntry']:
        order=index['ClinicalOrder'][queue['order']]
        assignment=index['WorkAssignment'][queue['assignment']]
        assert order['fullyPaid'] and assignment['roomId']==queue['roomId']
        assert assignment['departmentId']==order['departmentId']
    for field in ('staff','roomId'):
        booked=set()
        for a in rows['WorkAssignment']:
            key=a['date'],a['shiftId'],a[field]
            assert key not in booked,f'overlap {field}: {key}'
            booked.add(key)
    for schedule in rows['WorkSchedule']:
        if schedule['departmentId']!=3077:
            assert any(index['WorkAssignment'][q['assignment']]['schedule']==schedule['key'] for q in rows['ClinicalQueueEntry']), 'unused LAB batch'
    assert not rows.get('PaymentRequest') and not rows.get('PaymentEvent')
    assert all(p['method']=='CASH' for p in rows['Payment'])
    return {'counts':{t:len(v) for t,v in sorted(rows.items())},
            'totalRows':sum(map(len,rows.values())),
            'tablesWithCreates':len(rows),'modelStructuralInvariants':'PASS',
            'monetaryInvariants':'BLOCKED_EXISTING_HISTORICAL_PRICE_COVERAGE',
            'sqlBusinessValidation':'NOT_EXECUTED',
            'unresolvedTables':plan['unresolvedTables']}


def digest(plan):
    return hashlib.sha256(json.dumps(plan,sort_keys=True,separators=(',',':')).encode()).hexdigest()


class SimulatedRollback(RuntimeError):
    pass


def rehearse_seed(plan, database=None, fail_after=None):
    """Virtual transaction with natural-key replay/conflict checks; never changes input."""
    original=deepcopy(database or {})
    working=deepcopy(original)
    applied=0
    try:
        for table,rows in plan['rows'].items():
            target=working.setdefault(table,{})
            for row in rows:
                key=row['key']
                if key in target and target[key]!=row:
                    raise ValueError('Replay payload conflict: '+table+'/'+key)
                target[key]=deepcopy(row)
                applied+=1
                if applied==fail_after:raise SimulatedRollback('Injected virtual failure')
        return working
    except BaseException:
        # Discard uncommitted working copy. No mutation of caller state or real DB.
        working=original
        raise
