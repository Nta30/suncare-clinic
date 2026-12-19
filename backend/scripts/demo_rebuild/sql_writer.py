"""Historical DEMO writer for the pinned restored clone ONLY; not a production API.

Every lifecycle change is sequenced and guarded. Old evidence/catalog rows are preserved except eleven approved DEMO tenure extensions.
All business work is one SQL transaction; daily numbers are display-only.
"""
from collections import Counter,defaultdict
from datetime import datetime,timedelta,timezone,date
from decimal import Decimal
from pathlib import Path
import json,os,secrets
import bcrypt

from clone_sql import request_key,verify_connection
from dry_run import sha,check_read_only,foreign_key_edges
from seed_plan import build_plan,validate_plan,digest

VN=timezone(timedelta(hours=7))
RUN='DEMO_REBUILD03_V1'


def replay(c,expected_hash,key=RUN):
    row=c.execute("SELECT request_hash,resource_id FROM CommandReceipt WITH(UPDLOCK,HOLDLOCK) WHERE account_id=8063 AND command_type='DEMO_REBUILD_COMMITTED' AND idempotency_key=?",key).fetchone()
    if row:
        if row[0]!=expected_hash:raise ValueError('Rebuild replay payload conflict')
        if not c.execute('SELECT COUNT(*) FROM WorkSchedule WHERE id=?',row[1]).fetchone()[0]:raise ValueError('Rebuild receipt target missing')
        return True
    return False


def rows(c,table):
    cursor=c.execute('SELECT * FROM dbo.['+table+']')
    return [dict(zip([x[0] for x in cursor.description],r)) for r in cursor.fetchall()]


def credentials():
    dest=Path(os.environ['LOCALAPPDATA'])/'SuncareClinicDemo'/'rebuild03'/'clone-credentials.local.json'
    dest.parent.mkdir(parents=True,exist_ok=True)
    if dest.exists():return json.loads(dest.read_text(encoding='utf-8'))
    result={}
    for account in build_plan()['rows']['Account']:
        password=secrets.token_urlsafe(20)
        result[account['key']]={'loginName':account['loginName'],'password':password,
                               'passwordHash':bcrypt.hashpw(password.encode(),bcrypt.gensalt(rounds=10)).decode()}
    dest.write_text(json.dumps(result,indent=2),encoding='utf-8')
    return result


class Writer:
    def __init__(self,c,baseline,templates,attempt,target_guard=verify_connection):
        target_guard(c)
        self.c=c;self.before=baseline;self.templates=templates;self.attempt=attempt
        self.inserted=Counter();self.deleted=Counter();self.updated=Counter();self.reservations=[]
        self.ids=defaultdict(dict);self.events=Counter()
        self.numbers={}

    def insert(self,table,**values):
        allowed=set(self.before['tables'])|{'DemoNumberReservation','DemoDailyCounter'}
        if table not in allowed:raise ValueError('Unknown table')
        columns=list(values)
        if not all(k.replace('_','').isalnum() for k in columns):raise ValueError('Invalid column')
        id_column=table not in ('AccountRole','StaffSpecialty','DepartmentSpecialty','ResultAttachment')
        sql='INSERT dbo.['+table+'] ('+','.join('['+k+']' for k in columns)+') '
        if id_column:sql+='OUTPUT INSERTED.id '
        sql+='VALUES ('+','.join('?' for _ in columns)+')'
        cur=self.c.execute(sql,*values.values());rid=cur.fetchone()[0] if id_column else None
        self.inserted[table]+=1
        if table in {'StaffDepartment','DepartmentHeadAssignment','ServicePrice','PatientHistory','PatientAllergy',
                     'WorkAssignment','ClinicalOrder','ResultVersion','ClinicalReview','FileObject','Diagnosis',
                     'VitalSign','Prescription','Invoice'}:
            actor=next((values[k] for k in ('recorded_by','ordered_by','authored_by','reviewed_by','uploaded_by','prescribed_by','issued_by') if values.get(k)),8063)
            self.audit('DEMO_IMPORT_'+table.upper(),table,rid,actor)
        return rid

    def copy(self,table,sample,**changes):
        original=next(r for r in self.before['tables'][table] if r.get('id')==sample)
        value={k:v for k,v in original.items() if k not in ('id','version','created_at','updated_at','business_day','daily_number')}
        unknown=set(changes)-set(original)-{'business_day','daily_number'}
        if unknown:raise ValueError('Wrong columns '+str(unknown))
        value.update(changes)
        return self.insert(table,**value)

    def audit(self,action,table,rid,actor=8063):
        self.insert('AuditEvent',actor_id=actor,actor_type='USER',action=action,
                    entity_type=table,entity_id=rid,occurred_at=datetime.now(timezone.utc).replace(tzinfo=None),
                    correlation_id=RUN,reason='DEMO historical import: simulated timeline; not provider evidence')

    def transition(self,table,rid,old,new,when,actor,**fields):
        current=self.c.execute('SELECT status FROM ['+table+'] WITH(UPDLOCK,HOLDLOCK) WHERE id=?',rid).fetchone()
        if not current or current[0]!=old:raise ValueError('Invalid transition '+table+':'+str(current))
        fields={'status':new,**fields,'updated_at':when}
        self.c.execute('UPDATE ['+table+'] SET '+','.join('['+k+']=?' for k in fields)+' WHERE id=?',*fields.values(),rid)
        if table=='Encounter':
            self.insert('EncounterEvent',encounter_id=rid,from_status=old,to_status=new,actor_id=actor,occurred_at=when)
        elif table=='ClinicalOrder':
            self.insert('ClinicalOrderEvent',order_id=rid,from_status=old,to_status=new,actor_id=actor,occurred_at=when)
        self.audit('DEMO_'+new,table,rid,actor)

    def reset(self,manifest):
        selected={t['table']:t['deleteIds'] for t in manifest['reset']['tables'] if t['deleteRows']}
        layers=[['AppointmentEvent','ClinicalOrderEvent','ClinicalQueueEntry','ClinicalReview','CommandReceipt','Diagnosis','EncounterEvent','EncounterHistorySnapshot','EncounterSymptom','PaymentAllocation','PaymentEvent','PrescriptionItem','PrevisitResponse','ResultAttachment','ResultValue','VitalSign'],
                ['InvoiceLine','Payment','Prescription','ResultVersion'],['ClinicalOrder','PaymentRequest'],['FileObject','Invoice'],['Encounter'],['Appointment'],['WorkAssignment'],['WorkSchedule']]
        for layer in layers:
            for table in layer:
                for key in sorted(selected.get(table,[]),reverse=True):
                    if table=='ResultAttachment':cur=self.c.execute('DELETE dbo.ResultAttachment WHERE result_version_id=? AND file_id=?',*key)
                    else:cur=self.c.execute('DELETE dbo.['+table+'] WHERE id=?',key)
                    if cur.rowcount!=1:raise ValueError('Reset row missing '+table)
                    self.deleted[table]+=1
        if sum(self.deleted.values())!=284:raise ValueError('Reset count mismatch')

    def provision(self,plan,secret):
        role_ids={r['code']:r['id'] for r in self.before['tables']['Role']}
        self.ids['Patient']['patient:00']=3799
        for p in plan['rows']['Patient']:
            n=int(p['key'].split(':')[1])
            pid=self.copy('Patient',3799,code=p['code'],full_name=p['fullName'],birth_date=p['birthDate'],
                          phone=f'0918{n:06}',email=f'patient{n:02}@suncare-demo.invalid',identity_number=None)
            self.ids['Patient'][p['key']]=pid
        for s in plan['rows']['Staff']:
            n=len(self.ids['Staff'])+1
            sid=self.copy('Staff',4402,code=s['code'],full_name=s['fullName'],phone=f'0928{n:06}',
                          email=f'staff{n:02}@suncare-demo.invalid',professional_license=f'DEMO-R03-{n:02}')
            self.ids['Staff'][s['key']]=sid
        for a in plan['rows']['Account']:
            value=secret[a['key']];patient=a['role']=='PATIENT'
            aid=self.copy('Account',8200 if patient else 8201,login_name=value['loginName'],password_hash=value['passwordHash'],
                          account_type='PATIENT' if patient else 'STAFF',
                          patient_id=self.ids['Patient'][a['owner']] if patient else None,
                          staff_id=None if patient else self.ids['Staff'][a['owner']],last_login_at=None)
            self.ids['Account'][a['key']]=aid
            self.insert('AccountRole',account_id=aid,role_id=role_ids[a['role']],granted_by=8063,granted_at=datetime.now(timezone.utc).replace(tzinfo=None))
            self.audit('DEMO_ACCOUNT_CREATED','Account',aid)
        for row in plan['rows']['StaffSpecialty']:
            self.insert('StaffSpecialty',staff_id=self.ids['Staff'][row['staff']],specialty_id=2033,is_active=True)
        self.doctors=[4402]+[self.ids['Staff'][f'new-doctor:{i}'] for i in range(5)]
        self.lab_staff={'lab-main:0':4404,'lab-main:1':self.ids['Staff']['new-lab:0'],'lab:503':7139,'lab:502':7141}
        accounts={r['staff_id']:r['id'] for r in self.before['tables']['Account'] if r['staff_id']}
        accounts.update({self.ids['Staff'][k]:v for k,v in self.ids['Account'].items() if k in self.ids['Staff']})
        self.staff_accounts=accounts
        self.cashier=self.ids['Account']['new-cashier:0']

    def foundation(self):
        start=datetime(2026,10,5,17);end=datetime(2026,12,6,17)
        from test_simplified_tenure import MEMBERS,HEADS
        for table,targets in [('StaffDepartment',MEMBERS),('DepartmentHeadAssignment',{v[2]:(v[0],dep) for dep,v in HEADS.items()})]:
            for rid,(staff,dep) in targets.items():
                old=next(r for r in self.before['tables'][table] if r['id']==rid)
                if old['staff_id']!=staff or old['department_id']!=dep or old['valid_from']<start:raise ValueError('Tenure owner/baseline conflict')
                key='department_id' if table=='DepartmentHeadAssignment' else 'staff_id'
                value=dep if key=='department_id' else staff
                if self.c.execute('SELECT COUNT(*) FROM '+table+' WITH(UPDLOCK,HOLDLOCK) WHERE '+key+'=? AND id<>? AND valid_from<? AND (valid_to IS NULL OR valid_to>?)',value,rid,old['valid_from'],start).fetchone()[0]:raise ValueError('Tenure overlap')
                self.c.execute('UPDATE '+table+' SET valid_from=? WHERE id=?',start,rid)
                self.updated[table]+=1
                self.audit('DEMO_EXTEND_TENURE',table,rid)
        for sid in self.doctors[1:]:self.insert('StaffDepartment',staff_id=sid,department_id=3077,valid_from=start,valid_to=end,is_primary=True)
        self.insert('StaffDepartment',staff_id=self.lab_staff['lab-main:1'],department_id=3078,valid_from=start,valid_to=end,is_primary=True)
        for service,doctor in [(3047,4402),(544,None),(568,None),(3048,None)]:
            old=sorted([r for r in self.before['tables']['ServicePrice'] if r['service_id']==service and r['doctor_id']==doctor],key=lambda r:r['valid_from'])[0]
            self.copy('ServicePrice',old['id'],valid_from=start,valid_to=old['valid_from'])
        sample=next(r for r in self.before['tables']['ServicePrice'] if r['service_id']==3047 and r['doctor_id']==4402)
        for doctor in self.doctors[1:]:self.copy('ServicePrice',sample['id'],doctor_id=doctor,valid_from=start,valid_to=None)

    def membership(self,staff,department,start,end):
        found=self.c.execute('SELECT COUNT(*) FROM StaffDepartment WHERE staff_id=? AND department_id=? AND valid_from<=? AND (valid_to IS NULL OR valid_to>=?)',staff,department,start,end).fetchone()[0]
        if found!=1:raise ValueError('Membership not effective')

    def price(self,service,doctor,start,end):
        found=self.c.execute('SELECT id,amount FROM ServicePrice WHERE service_id=? AND (doctor_id=? OR (doctor_id IS NULL AND ? IS NULL)) AND valid_from<=? AND (valid_to IS NULL OR valid_to>=?)',service,doctor,doctor,start,end).fetchall()
        if len(found)!=1 or found[0][1]<=0:raise ValueError('Price missing, overlapping or nonpositive')
        return found[0][0],Decimal(found[0][1])

    def schedules(self,plan):
        heads={3077:(4402,8201),3078:(4403,8202),503:(7140,11668),502:(7142,11670)}
        self.assignment_rows={}
        for row in plan['rows']['WorkSchedule']:
            dep=row['departmentId'];head,account=heads[dep]
            start=datetime.fromisoformat(row['start'])-timedelta(hours=7)
            end=datetime.fromisoformat(row['end'])+timedelta(hours=17)
            self.membership(head,dep,start,end)
            if self.c.execute('SELECT COUNT(*) FROM DepartmentHeadAssignment WHERE staff_id=? AND department_id=? AND valid_from<=? AND (valid_to IS NULL OR valid_to>=?)',head,dep,start,end).fetchone()[0]!=1:
                raise ValueError('HEAD_TERM_OUTSIDE_PERIOD: one unchanged term must cover the full batch')
            sid=self.copy('WorkSchedule',2516,department_id=dep,period_start=row['start'],period_end=row['end'],status='DRAFT',published_at=None,published_by=None)
            self.ids['WorkSchedule'][row['key']]=sid
            self.audit('DEMO_SCHEDULE_DRAFT','WorkSchedule',sid,account)
            for a in [a for a in plan['rows']['WorkAssignment'] if a['schedule']==row['key']]:
                actor=self.doctors[int(a['staff'].split(':')[1])] if a['mode']=='ONSITE' else self.lab_staff[a['staff']]
                at=datetime.fromisoformat(a['startsAt']).replace(tzinfo=None);until=datetime.fromisoformat(a['endsAt']).replace(tzinfo=None)
                expected_role='DOCTOR' if a['mode']=='ONSITE' else 'LAB_STAFF'
                if self.c.execute("SELECT COUNT(*) FROM Account ac JOIN Staff st ON st.id=ac.staff_id JOIN AccountRole ar ON ar.account_id=ac.id JOIN Role r ON r.id=ar.role_id WHERE st.id=? AND st.is_active=1 AND ac.status='ACTIVE' AND r.code=?",actor,expected_role).fetchone()[0]!=1:raise ValueError('Staff role inactive or unavailable')
                room=self.c.execute('SELECT department_id,room_type,is_active FROM Room WHERE id=?',a['roomId']).fetchone()
                if not room or room[0]!=dep or not room[2] or room[1]!=('CONSULTATION' if a['mode']=='ONSITE' else 'LAB'):raise ValueError('Wrong/inactive room')
                if a['mode']=='ONSITE' and not self.c.execute('SELECT COUNT(*) FROM StaffSpecialty ss JOIN Specialty s ON s.id=ss.specialty_id JOIN DepartmentSpecialty ds ON ds.specialty_id=s.id WHERE ss.staff_id=? AND s.id=2033 AND ds.department_id=? AND ss.is_active=1 AND s.is_active=1 AND ds.is_active=1',actor,dep).fetchone()[0]:raise ValueError('Doctor specialty unavailable')
                self.membership(actor,dep,at,until)
                if self.c.execute("SELECT COUNT(*) FROM WorkAssignment WHERE status='ACTIVE' AND staff_id=? AND starts_at<? AND ends_at>?",actor,until,at).fetchone()[0]:raise ValueError('Staff assignment overlap')
                if a['mode']=='ONSITE':self.price(3047,actor,at,until)
                aid=self.copy('WorkAssignment',4929,schedule_id=sid,staff_id=actor,room_id=a['roomId'],specialty_id=2033 if a['mode']=='ONSITE' else None,
                              work_date=a['date'],shift_id=a['shiftId'],mode=a['mode'],starts_at=at,ends_at=until,capacity=a['capacity'])
                self.ids['WorkAssignment'][a['key']]=aid;self.assignment_rows[a['key']]={**a,'id':aid,'staffId':actor,'start':at,'end':until}
            self.transition('WorkSchedule',sid,'DRAFT','PUBLISHED',start,account,published_at=start,published_by=account)

    def profiles(self):
        for key,pid in self.ids['Patient'].items():
            self.insert('PatientHistory',patient_id=pid,history_type='PERSONAL',description='DEMO historical self-reported history; simulated data',recorded_by=8201,recorded_at=datetime(2026,10,5,17),is_active=True)
            self.insert('PatientAllergy',patient_id=pid,substance='DEMO unverified environmental allergen',reaction='DEMO self report, not clinically verified',severity='UNKNOWN',recorded_by=8201,is_active=True,allergen_id=None,other_note='DEMO unverified environmental allergen')

    def encounter(self,plan,scenario):
        key=scenario['key'];a=next(a for a in plan['rows']['Appointment'] if a['key']==key)
        assignment=self.assignment_rows[a['assignment']];staff=assignment['staffId'];doctor=self.staff_accounts[staff]
        start=assignment['start'];end=assignment['end'];when=lambda minutes:start+timedelta(minutes=minutes)
        patient=self.ids['Patient'][scenario['patient']]
        count=self.c.execute('SELECT COUNT(*) FROM Appointment WHERE onsite_assignment_id=?',assignment['id']).fetchone()[0]
        if count>=assignment['capacity']:raise ValueError('Patient capacity exceeded')
        price_id,fee=self.price(3047,staff,start,end)
        patient_name=self.c.execute('SELECT full_name FROM Patient WHERE id=?',patient).fetchone()[0]
        apid=self.copy('Appointment',2828,code='DR03APT'+key.split(':')[1],patient_id=patient,doctor_id=staff,department_id=3077,specialty_id=2033,onsite_assignment_id=assignment['id'],price_id=price_id,examination_amount=fee,status='BOOKED',booked_at=when(0))
        eid=self.copy('Encounter',2787,code='DR03ENC'+key.split(':')[1],appointment_id=apid,status='PLANNED',started_at=None,completed_at=None,treatment_plan=None,followup_note=None,
                      chief_complaint='DEMO: cough and sore throat; simulated record',history_of_present_illness=None,examination_note=None)
        self.ids['Encounter'][key]=eid
        patient_account=self.ids['Account'].get(scenario['patient'],8200)
        self.insert('AppointmentEvent',appointment_id=apid,event_type='BOOKED',actor_id=patient_account,occurred_at=when(0))
        self.insert('EncounterEvent',encounter_id=eid,from_status=None,to_status='PLANNED',actor_id=patient_account,occurred_at=when(0))
        self.copy('PrevisitResponse',next(r['id'] for r in self.before['tables']['PrevisitResponse']),appointment_id=apid,submitted_by=self.ids['Account'].get(scenario['patient'],8200),submitted_at=when(0))
        self.audit('DEMO_BOOKED','Appointment',apid,doctor)
        if scenario['status']=='PLANNED':return
        self.transition('Encounter',eid,'PLANNED','IN_PROGRESS',when(1),doctor,started_at=when(1))
        self.c.execute('UPDATE Encounter SET history_of_present_illness=?,examination_note=? WHERE id=?',
                       'DEMO: symptoms for five days; software demonstration only',
                       'DEMO: mild throat redness, equal air entry; simulated examination',eid)
        self.insert('EncounterHistorySnapshot',encounter_id=eid,history_text='DEMO historical self-reported history; simulated data',allergy_text='DEMO unverified environmental allergen: UNKNOWN',recorded_by=doctor,recorded_at=when(1))
        self.copy('VitalSign',self.before['tables']['VitalSign'][0]['id'],encounter_id=eid,recorded_by=doctor,measured_at=when(2))
        orders=[]
        for o in [o for o in plan['rows']['ClinicalOrder'] if o['encounter']==key]:
            service=o['serviceId'];dep=o['departmentId'];room={503:949,502:948,3078:5039}[dep]
            if not self.c.execute('SELECT COUNT(*) FROM RoomService rs JOIN Room r ON r.id=rs.room_id WHERE rs.room_id=? AND rs.service_id=? AND rs.is_active=1 AND r.is_active=1 AND r.department_id=?',room,service,dep).fetchone()[0]:raise ValueError('Unsupported service/room')
            pid,amount=self.price(service,None,start,end)
            oid=self.copy('ClinicalOrder',2345,code='DR03CLS'+key.split(':')[1]+'S'+str(service),encounter_id=eid,service_id=service,performing_department_id=dep,requested_room_id=room,ordered_by=doctor,status='PENDING_PAYMENT',fully_paid_at=None,expires_at=None,started_at=None,completed_at=None)
            self.ids['ClinicalOrder'][o['key']]=oid
            self.insert('ClinicalOrderEvent',order_id=oid,from_status=None,to_status='PENDING_PAYMENT',actor_id=doctor,occurred_at=when(3))
            orders.append((o,oid,pid,amount,room))
        draft=key in ('encounter:46','encounter:47')
        total=fee+sum((x[3] for x in orders),Decimal(0))
        invoice=self.copy('Invoice',2746,code='DR03INV'+key.split(':')[1],patient_id=patient,encounter_id=eid,status='DRAFT',issued_by=doctor,issuer_type='STAFF',issued_at=None,patient_name_snapshot=patient_name,total_amount=total)
        line=self.copy('InvoiceLine',next(r['id'] for r in self.before['tables']['InvoiceLine'] if r['invoice_id']==2746 and r['line_type']=='EXAMINATION'),invoice_id=invoice,line_no=1,order_id=None,service_id=3047,price_id=price_id,unit_price=fee,amount=fee)
        line_amounts=[(line,fee)]
        for index,(o,oid,pid,amount,room) in enumerate(orders,2):
            s=next(s for s in self.before['tables']['Service'] if s['id']==o['serviceId'])
            line=self.copy('InvoiceLine',next(r['id'] for r in self.before['tables']['InvoiceLine'] if r['order_id']==2345),invoice_id=invoice,line_no=index,order_id=oid,service_id=o['serviceId'],price_id=pid,service_name=s['name'],unit_price=amount,amount=amount)
            line_amounts.append((line,amount))
        if not draft:self.transition('Invoice',invoice,'DRAFT','ISSUED',when(4),doctor,issued_by=doctor,issued_at=when(4))
        paid=scenario['status'] in ('COMPLETED','WAITING_CLS')
        if paid:
            payment=self.copy('Payment',1650,code='DR03PAY'+key.split(':')[1],invoice_id=invoice,amount=total,paid_at=when(5),confirmed_by=self.cashier,idempotency_key=request_key(RUN+':CASH:'+key))
            for line,amount in line_amounts:self.insert('PaymentAllocation',payment_id=payment,invoice_line_id=line,amount=amount)
            self.audit('DEMO_CASH_CONFIRMED','Payment',payment,self.cashier)
            for o,oid,pid,amount,room in orders:self.transition('ClinicalOrder',oid,'PENDING_PAYMENT','READY',when(5),doctor,fully_paid_at=when(5),expires_at=when(5)+timedelta(days=10))
        if orders:
            if not paid:raise ValueError('Unpaid LAB execution forbidden')
            self.transition('Encounter',eid,'IN_PROGRESS','WAITING_CLS',when(5),doctor)
        for o,oid,pid,amount,room in orders:
            queue=next(q for q in plan['rows']['ClinicalQueueEntry'] if q['order']==o['key'])
            duty=self.assignment_rows[queue['assignment']];labstaff=duty['staffId'];lab=self.staff_accounts[labstaff]
            if not (duty['start']<=when(10)<when(60)<duty['end']) or duty['roomId']!=room:raise ValueError('LAB shift/room invalid')
            self.membership(labstaff,o['departmentId'],duty['start'],duty['end'])
            self.transition('ClinicalOrder',oid,'READY','QUEUED',when(10),lab)
            qid=self.insert('ClinicalQueueEntry',order_id=oid,room_id=room,checked_in_by=lab,checked_in_at=when(10),status='WAITING')
            self.transition('ClinicalOrder',oid,'QUEUED','ACCEPTED',when(11),lab)
            self.transition('ClinicalQueueEntry',qid,'WAITING','ACCEPTED',when(11),lab,accepted_by=labstaff,accepted_at=when(11))
            self.transition('ClinicalOrder',oid,'ACCEPTED','IN_PROGRESS',when(12),lab,started_at=when(12))
            self.transition('ClinicalQueueEntry',qid,'ACCEPTED','STARTED',when(12),lab)
            rv=next(v for v in plan['rows']['ResultVersion'] if v['key']==o['result'])
            rid=self.copy('ResultVersion',595 if o['serviceId']!=568 else 596,order_id=oid,status='DRAFT',authored_by=lab,confirmed_by=None,confirmed_at=None,published_by=None,published_at=None,description='DEMO simulated report, not an interpretation of the image',conclusion='DEMO software validation only')
            if o['serviceId']==544:
                for value in self.before['tables']['ResultValue']:
                    if value['result_version_id']==595:self.copy('ResultValue',value['id'],result_version_id=rid)
            if o['serviceId']==568:
                fid=self.copy('FileObject',219,uploaded_by=lab)
                self.insert('ResultAttachment',result_version_id=rid,file_id=fid)
            if rv['status']=='PUBLISHED':
                self.transition('ResultVersion',rid,'DRAFT','CONFIRMED',when(30),lab,confirmed_by=lab,confirmed_at=when(30))
                self.transition('ResultVersion',rid,'CONFIRMED','PUBLISHED',when(40),lab,published_by=lab,published_at=when(40))
                self.transition('ClinicalOrder',oid,'IN_PROGRESS','COMPLETED',when(40),lab,completed_at=when(40))
                self.transition('ClinicalQueueEntry',qid,'STARTED','DONE',when(40),lab,closed_at=when(40))
                if scenario['status']=='COMPLETED':
                    sample=self.before['tables']['ClinicalReview'][0]
                    self.copy('ClinicalReview',sample['id'],result_version_id=rid,encounter_id=eid,reviewed_by=doctor,reviewed_at=when(50))
        if scenario['status']=='COMPLETED':
            if orders:self.transition('Encounter',eid,'WAITING_CLS','IN_PROGRESS',when(51),doctor)
            self.copy('Diagnosis',next(r['id'] for r in self.before['tables']['Diagnosis'] if r['encounter_id']==2787),encounter_id=eid,diagnosis_type='FINAL',recorded_by=doctor)
            self.c.execute('UPDATE Encounter SET treatment_plan=?,followup_note=? WHERE id=?','DEMO symptomatic treatment and observation','DEMO followup',eid)
            if key in {p['key'] for p in plan['rows']['Prescription']}:
                rx=self.copy('Prescription',309,code='DR03RX'+key.split(':')[1],encounter_id=eid,status='DRAFT',prescribed_by=doctor,issued_at=None)
                self.copy('PrescriptionItem',self.before['tables']['PrescriptionItem'][0]['id'],prescription_id=rx)
                self.transition('Prescription',rx,'DRAFT','ISSUED',when(55),doctor,issued_at=when(55))
            self.transition('Encounter',eid,'IN_PROGRESS','COMPLETED',when(60),doctor,completed_at=when(60))
            self.transition('Appointment',apid,'BOOKED','COMPLETED',when(60),doctor)
            self.insert('AppointmentEvent',appointment_id=apid,event_type='COMPLETED',actor_id=doctor,occurred_at=when(60))
        else:self.copy('Diagnosis',self.before['tables']['Diagnosis'][0]['id'],encounter_id=eid,diagnosis_type='PRELIMINARY',recorded_by=doctor)

    def build(self,plan,manifest,secret,fail_after=None):
        lock=self.c.execute("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource='DEMO_REBUILD03_WRITER',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=120000; SELECT @r").fetchone()[0]
        if lock<0:raise ValueError('Rebuild writer lock unavailable')
        if replay(self.c,digest(plan)):return {'replayed':True,'inserted':{},'deleted':{}}
        self.reset(manifest)
        if fail_after=='reset':raise RuntimeError('Injected failure after reset')
        self.provision(plan,secret);self.foundation();self.schedules(plan);self.profiles()
        for index,scenario in enumerate(plan['rows']['Encounter']):
            self.encounter(plan,scenario)
            if fail_after==index+1:raise RuntimeError('Injected failure midway')
        first=next(iter(self.ids['WorkSchedule'].values()))
        self.insert('CommandReceipt',account_id=8063,command_type='DEMO_REBUILD_COMMITTED',idempotency_key=RUN,request_hash=digest(plan),resource_type='WorkSchedule',resource_id=first)
        return {'inserted':dict(self.inserted),'deleted':dict(self.deleted),'updated':dict(self.updated),'ids':dict(self.ids),'reservationCount':0}
