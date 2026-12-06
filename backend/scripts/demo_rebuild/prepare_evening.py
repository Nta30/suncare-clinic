"""Temporary Test-only afternoon extension. Business writes use existing APIs."""
import argparse,json,time,uuid,urllib.request,urllib.error
from datetime import datetime,timezone
from pathlib import Path
from dry_run import TestReader

DEST=Path('backend/target/release-evening.json')


def call(method,path,token=None,body=None,version=None,key=None):
    r=TestReader()
    try:
        if r.select('SELECT DB_NAME() name')[0]['name']!='SuncareClinicMigrationTest':raise ValueError('DB guard')
        if not r.select('SELECT COUNT(*) n FROM sys.dm_exec_sessions WHERE host_process_id=16584 AND database_id=DB_ID()')[0]['n']:raise ValueError('Known Test backend is not connected')
    finally:r.close()
    headers={'Content-Type':'application/json','Accept':'application/json'}
    if token:headers['Authorization']='Bearer '+token
    if version:headers['If-Match']='"'+version+'"'
    if key:headers['Idempotency-Key']=key
    request=urllib.request.Request('http://127.0.0.1:18081'+path,headers=headers,method=method,data=json.dumps(body).encode() if body is not None else None)
    try:
        with urllib.request.urlopen(request,timeout=40) as response:
            raw=response.read();return json.loads(raw) if raw else None
    except urllib.error.HTTPError as error:raise RuntimeError(str(error.code)+' '+path+' '+error.read().decode()) from error


def login(role):
    accounts=json.loads(Path('backend/target/task01-local.json').read_text(encoding='utf-8-sig'))['accounts']
    return call('POST','/api/auth/login',body=accounts[role])['accessToken']


def set_end(token,end,start=None):
    old=call('GET','/api/admin/scheduling/shifts/590',token)
    return call('PUT','/api/admin/scheduling/shifts/590',token,{k:old[k] for k in ['name','localStart','isActive','version']}|{'localEnd':end,'localStart':start or old['localStart']})


def save(report):DEST.write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')


def prepare(resume=False):
    if DEST.exists() and not resume:raise ValueError('Prior preparation exists; do not create duplicates')
    backup=json.loads(Path('backend/target/release-evening-backup.json').read_text())
    clone=json.loads(Path('backend/target/release-evening-clone.json').read_text())
    if backup['verifyOnly']!='PASS' or clone['cloneSqlRoundtrip']!='PASS':raise ValueError('Backup/clone checks required')
    tokens=[];report=json.loads(DEST.read_text(encoding='utf-8')) if resume else {'date':'2026-12-06','schedules':[],'backup':backup,'status':'PREPARING'}
    report['temporaryShift']='18:00-23:59 Asia/Saigon'
    try:
        admin=login('admin');tokens.append(admin)
        original=call('GET','/api/admin/scheduling/shifts/590',admin)
        if not resume:
            if original['localEnd'] not in ('18:00','18:00:00') or original['localStart'] not in ('14:00','14:00:00'):raise ValueError('Unexpected original shift')
            report['originalShift']=original;save(report)
        elif report['status']!='EXTENDED':raise ValueError('Unsupported resume state')
        # Before any new publication, prove real API can extend then restore.
        set_end(admin,'23:59:00','18:00:00');set_end(admin,'18:00:00','14:00:00')
        report['sourceApiRoundtripBeforeAssignments']='PASS';save(report)
        set_end(admin,'23:59:00','18:00:00');report['status']='EXTENDED';save(report)
        for role,dep,staff,room,mode in [('doctor',3077,4402,5038,'ONSITE'),('head',3078,4404,5039,'LAB')]:
            token=login(role);tokens.append(token)
            existing=next((s for s in report['schedules'] if s['mode']==mode),None)
            created=call('GET','/api/head/schedules/'+str(existing['id']),token) if existing else call('POST','/api/head/schedules',token,{'departmentId':dep,'periodStart':'2026-12-06','periodEnd':'2026-12-06','confirmNonFuture':True},key=str(uuid.uuid4()))
            base='/api/head/schedules/'+str(created['id'])
            item=existing or {'id':created['id'],'mode':mode,'staffId':staff,'roomId':room,'status':'DRAFT'}
            if not existing:report['schedules'].append(item)
            save(report)
            current=call('GET',base,token)
            body={'staffId':staff,'roomId':room,'mode':mode,'workSlots':[{'workDate':'2026-12-06','shiftId':590}],'confirmNonFuture':True}
            if mode=='ONSITE':body.update(specialtyId=2033,capacity=24)
            call('POST',base+'/assignments',token,body,current['version'],str(uuid.uuid4()))
            current=call('GET',base,token)
            preview=call('POST',base+'/validate',token,version=current['version'])
            if preview.get('valid') is False:raise ValueError('Publication preview failed')
            call('POST',base+'/publish',token,{'confirmNonFuture':True},current['version'],str(uuid.uuid4()))
            item['status']=call('GET',base,token)['status'];item['assignments']=call('GET',base+'/assignments',token);save(report)
            if item['status']!='PUBLISHED':raise ValueError('Not published')
        patient=login('patient');tokens.append(patient)
        report['availability']=call('GET','/api/appointments/onsite/availability?specialtyId=2033&doctorId=4402&dateFrom=2026-12-06&dateTo=2026-12-06',patient)
        if not report['availability']:raise ValueError('No same-day availability')
        report['status']='READY_UNTIL_23_59_RESTORE_PENDING';save(report)
        print(json.dumps({'status':report['status'],'scheduleIds':[s['id'] for s in report['schedules']]}))
    finally:
        for token in tokens:
            try:call('POST','/api/auth/logout',token)
            except Exception:pass


def restore_after_end():
    deadline=datetime(2026,12,6,16,59,5,tzinfo=timezone.utc)
    while datetime.now(timezone.utc)<deadline:time.sleep(min(30,(deadline-datetime.now(timezone.utc)).total_seconds()))
    report=json.loads(DEST.read_text(encoding='utf-8'));token=None
    try:
        token=login('admin')
        current=call('GET','/api/admin/scheduling/shifts/590',token)
        if current['localEnd'] not in ('23:59','23:59:00'):raise ValueError('Shift changed by another actor; restoration stopped')
        if current['localStart'] not in ('18:00','18:00:00'):raise ValueError('Shift start changed by another actor; restoration stopped')
        set_end(token,'18:00:00','14:00:00')
        report['restoreStatus']='PASS_14_00_18_00';report['status']='EXPIRED_AND_SHIFT_RESTORED';save(report)
        print('PASS: Test AFTERNOON restored to14:00-18:00')
    except Exception as error:
        report['restoreStatus']='BLOCKED';report['restoreError']=str(error);save(report);raise
    finally:
        if token:call('POST','/api/auth/logout',token)


if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--restore-after-end',action='store_true');parser.add_argument('--resume',action='store_true')
    args=parser.parse_args()
    if args.restore_after_end:restore_after_end()
    else:prepare(args.resume)
