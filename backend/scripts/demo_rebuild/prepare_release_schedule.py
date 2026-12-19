"""Business API only: two demo assignments for the approved morning slot."""
import json,uuid,urllib.request,urllib.error
from datetime import datetime,timezone
from pathlib import Path
from dry_run import TestReader


def run():
    backup=json.loads(Path('backend/target/release-p0-backup.json').read_text())
    if backup['verifyOnly']!='PASS' or not Path(backup['backup']).exists():raise ValueError('Fresh verified backup required')
    if (datetime.now(timezone.utc)-datetime.fromisoformat(backup['timeUtc'])).total_seconds()>3600:raise ValueError('Backup too old')
    accounts=json.loads(Path('backend/target/task01-local.json').read_text(encoding='utf-8-sig'))['accounts']
    dest=Path('backend/target/release-p0-schedules.json')
    if dest.exists():raise ValueError('Prior run exists; inspect and resume explicitly, never create duplicates')
    report={'date':'2026-12-07','shift':'08:00-12:00 Asia/Saigon','schedules':[],'backup':backup['backup']}
    tokens=[]
    def save():dest.write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
    def call(method,path,token=None,body=None,version=None,key=None):
        reader=TestReader()
        try:
            if reader.select('SELECT DB_NAME() name')[0]['name']!='SuncareClinicMigrationTest':raise ValueError('DB guard')
            sessions=reader.select("SELECT COUNT(*) n FROM sys.dm_exec_sessions WHERE host_process_id=16584 AND database_id=DB_ID()")
            if not sessions[0]['n']:raise ValueError('Known Test API process not connected')
        finally:reader.close()
        headers={'Accept':'application/json','Content-Type':'application/json'}
        if token:headers['Authorization']='Bearer '+token
        if version:headers['If-Match']='"'+version+'"'
        if key:headers['Idempotency-Key']=key
        request=urllib.request.Request('http://127.0.0.1:18081'+path,headers=headers,method=method,data=json.dumps(body).encode() if body is not None else None)
        try:
            with urllib.request.urlopen(request,timeout=40) as response:
                raw=response.read();return json.loads(raw) if raw else None
        except urllib.error.HTTPError as e:raise RuntimeError(str(e.code)+' '+path+' '+e.read().decode()) from e
    try:
        for role,dep,staff,room,mode in [('doctor',3077,4402,5038,'ONSITE'),('head',3078,4404,5039,'LAB')]:
            account=accounts[role]
            token=call('POST','/api/auth/login',body=account)['accessToken'];tokens.append(token)
            created=call('POST','/api/head/schedules',token,{'departmentId':dep,'periodStart':'2026-12-07','periodEnd':'2026-12-07'},key=str(uuid.uuid4()))
            item={'id':created['id'],'departmentId':dep,'staffId':staff,'roomId':room,'mode':mode,'status':'DRAFT'}
            report['schedules'].append(item);save()
            sid=created['id'];base='/api/head/schedules/'+str(sid)
            current=call('GET',base,token)
            assignment={'staffId':staff,'roomId':room,'mode':mode,'workSlots':[{'workDate':'2026-12-07','shiftId':551}]}
            if mode=='ONSITE':assignment.update(specialtyId=2033,capacity=24)
            call('POST',base+'/assignments',token,assignment,current['version'],str(uuid.uuid4()))
            current=call('GET',base,token)
            preview=call('POST',base+'/validate',token,version=current['version'])
            if preview.get('valid') is False:raise ValueError('Preview validation failed')
            call('POST',base+'/publish',token,{'confirmNonFuture':False},current['version'],str(uuid.uuid4()))
            current=call('GET',base,token)
            if current['status']!='PUBLISHED':raise ValueError('Not published')
            item['status']='PUBLISHED';item['assignments']=call('GET',base+'/assignments',token);save()
        patient=call('POST','/api/auth/login',body=accounts['patient'])['accessToken'];tokens.append(patient)
        available=call('GET','/api/appointments/onsite/availability?specialtyId=2033&doctorId=4402&dateFrom=2026-12-07&dateTo=2026-12-07',patient)
        if not available:raise ValueError('No patient availability after publish')
        report['patientAvailability']=available
        report['status']='PASS_PREPARED_FOR_REAL_SHIFT_NOT_E2E_VERIFIED';save()
        print(json.dumps({'status':report['status'],'schedules':[{k:v for k,v in s.items() if k!='assignments'} for s in report['schedules']]}))
    finally:
        for token in tokens:
            try:call('POST','/api/auth/logout',token)
            except Exception:pass


if __name__=='__main__':run()
