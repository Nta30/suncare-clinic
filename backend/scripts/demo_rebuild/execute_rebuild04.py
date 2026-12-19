"""One approved source-Test transaction. Clone guard stays unchanged by default."""
import hashlib,json
from datetime import datetime,timezone
from pathlib import Path
import pyodbc
from dry_run import snapshot,fingerprints,sha,canonical
from validate_clone_writer import Reader
from prepare_clone import ROOT,drain
from sql_writer import Writer,credentials
from full_without_v31 import acceptance
from sql_invariants import verify
from seed_plan import build_plan,digest

APPROVED='de102af09569353ea077174060ad74ca402069363d7595261c0d1196cd403a58'
SOURCE_ID='LAPTOP-LB9NCPGI\\SQLEXPRESS'


def guard(c):
    row=c.execute("SELECT DB_NAME(),CONVERT(nvarchar(256),SERVERPROPERTY('ServerName')),CONVERT(nvarchar(36),database_guid) FROM sys.database_recovery_status WHERE database_id=DB_ID()").fetchone()
    marker=json.loads((ROOT/'rebuild04-source-identity.json').read_text())
    if row[0]!='SuncareClinicMigrationTest' or row[1]!=SOURCE_ID or row[2].upper()!=marker['database_guid'].upper():
        raise ValueError('Source-Test identity guard failed')


def no_other_sessions(c):
    other=c.execute('SELECT session_id FROM sys.dm_exec_sessions WHERE is_user_process=1 AND database_id=DB_ID() AND session_id<>@@SPID').fetchall()
    if other:raise ValueError('Other Test sessions exist: '+str([r[0] for r in other]))


def run():
    path=Path('docs/implementation/DEMO_DATABASE_REBUILD_MANIFEST.json')
    manifest=json.loads(path.read_text(encoding='utf-8'))
    if manifest['manifestHash']!=APPROVED or sha({k:v for k,v in manifest.items() if k!='manifestHash'})!=APPROVED:
        raise ValueError('STOP: approved manifest hash mismatch')
    # Only change to approved writer is constructor injection of a target guard.
    writer_path=Path(__file__).with_name('sql_writer.py')
    old=writer_path.read_bytes()
    for newline in (b'\r\n',b'\n'):
        old=old.replace(b'attempt,target_guard=verify_connection):'+newline+b'        target_guard(c)',
                        b'attempt):'+newline+b'        verify_connection(c)')
    expected=manifest['withoutV31']['toolFingerprints']
    if hashlib.sha256(old).hexdigest()!=expected['sql_writer.py']:
        raise ValueError('STOP: business writer differs from approved version')
    for name in ('sql_invariants.py','seed_plan.py','full_without_v31.py'):
        if hashlib.sha256(writer_path.with_name(name).read_bytes()).hexdigest()!=expected[name]:
            raise ValueError('STOP: approved tool drift '+name)
    c=pyodbc.connect('DRIVER={ODBC Driver 17 for SQL Server};SERVER=127.0.0.1,1433;DATABASE=SuncareClinicMigrationTest;Trusted_Connection=yes;Encrypt=yes;TrustServerCertificate=yes;APP=SuncareRebuild04',autocommit=True)
    committed=False;report={}
    try:
        guard(c);no_other_sessions(c)
        before=snapshot(Reader(c))
        if fingerprints(before)!=manifest['dataFingerprints']:raise ValueError('STOP: source data drift')
        if sha({k:v for k,v in before.items() if k!='tables'})!=manifest['schemaFingerprint']:raise ValueError('STOP: schema drift')
        if digest(build_plan())!=manifest['seedPlanHash']:raise ValueError('STOP: seed plan drift')
        stamp=datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')
        backup=ROOT/('rebuild04-before-'+stamp+'.bak')
        if backup.exists():raise ValueError('Fresh backup path already exists')
        drain(c.execute('BACKUP DATABASE [SuncareClinicMigrationTest] TO DISK=? WITH COPY_ONLY,CHECKSUM',str(backup)))
        drain(c.execute('RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM',str(backup)))
        report={'approvedManifestHash':APPROVED,'backup':str(backup),
                'backupSha256':hashlib.file_digest(backup.open('rb'),'sha256').hexdigest(),
                'backupVerifyOnly':'PASS','writerFreeze':'TEST_BACKEND_STOPPED_NO_OTHER_DB_SESSIONS_TABLE_LOCKS',
                'sourceIdentity':json.loads((ROOT/'rebuild04-source-identity.json').read_text()),
                'startedAtUtc':stamp,'status':'PREPARED_NOT_COMMITTED'}
        evidence=Path('backend/target/rebuild04-execution.json')
        evidence.write_text(json.dumps(report,indent=2),encoding='utf-8')
        c.autocommit=False
        c.execute('SET XACT_ABORT ON')
        c.execute('SET LOCK_TIMEOUT 15000')
        for table in sorted(before['tables']):
            c.execute('SELECT COUNT_BIG(*) FROM dbo.['+table+'] WITH(TABLOCKX,HOLDLOCK)').fetchone()
        guard(c);no_other_sessions(c)
        locked=snapshot(Reader(c))
        if fingerprints(locked)!=manifest['dataFingerprints']:raise ValueError('STOP: source changed after backup')
        plan=build_plan();w=Writer(c,locked,manifest['approvedTemplateSnapshot'],'SOURCE04',target_guard=guard)
        result=w.build(plan,manifest,credentials())
        if result.get('replayed'):raise ValueError('STOP: source already rebuilt')
        expected_counts=manifest['validatedFullSqlCreateCounts']
        if result['inserted']!=expected_counts or sum(result['deleted'].values())!=284 or result['updated']!={'DepartmentHeadAssignment':4,'StaffDepartment':7}:
            raise ValueError('STOP: write counts differ from approved manifest')
        after=snapshot(Reader(c))
        checks=verify(c,after,locked,manifest);accepted=acceptance(c,after,w)
        comparisons={}
        for table in before['tables']:
            expected_count=len(before['tables'][table])+result['inserted'].get(table,0)-result['deleted'].get(table,0)
            actual=len(after['tables'][table])
            if expected_count!=actual:raise ValueError('STOP: per-table row count '+table)
            comparisons[table]={'before':len(before['tables'][table]),'insert':result['inserted'].get(table,0),
                                'delete':result['deleted'].get(table,0),'update':result['updated'].get(table,0),'after':actual}
        if sha({k:v for k,v in after.items() if k!='tables'})!=manifest['schemaFingerprint']:raise ValueError('STOP schema changed')
        if not w.build(plan,manifest,credentials()).get('replayed'):raise ValueError('STOP idempotency check failed')
        guard(c);no_other_sessions(c)
        report.update(status='VALIDATED_BEFORE_COMMIT',counts={k:v for k,v in result.items() if k!='ids'},
                      checks=checks,acceptance=accepted,tableCounts=comparisons,ids=result['ids'],
                      expectedCommittedFingerprints=fingerprints(after))
        evidence.write_text(json.dumps(canonical(report),ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
        c.commit();committed=True
        persisted=snapshot(Reader(c))
        if fingerprints(persisted)!=fingerprints(after):raise ValueError('Post-commit fingerprint differs')
        report['status']='COMMITTED_POSTCHECK_PASS'
        report['postCommitAllTableFingerprint']='PASS'
        evidence.write_text(json.dumps(canonical(report),ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
        print(json.dumps({'status':report['status'],'backup':str(backup),'insertRows':sum(result['inserted'].values()),'deleteRows':284,'updateRows':11,'acceptance':accepted}))
    except BaseException as error:
        if not c.autocommit:c.rollback()
        report.update(status='ERROR_AFTER_COMMIT_REQUIRES_REVIEW' if committed else 'STOPPED_NO_BUSINESS_COMMIT',error=str(error))
        Path('backend/target/rebuild04-execution.json').write_text(json.dumps(canonical(report),indent=2),encoding='utf-8')
        raise
    finally:c.close()


if __name__=='__main__':run()
