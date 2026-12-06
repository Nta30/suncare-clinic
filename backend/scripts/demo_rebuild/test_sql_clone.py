"""Explicit integration script; writes only on the clone and rolls business data back."""
import json
import uuid
from pathlib import Path
from clone_sql import connection,verify_connection
from dry_run import TestReader,snapshot,fingerprints,sha
from validate_clone_writer import Reader,execute_sample
from sql_writer import replay


def core_fingerprints():
    c=connection()
    try:return {t:v for t,v in fingerprints(snapshot(Reader(c))).items() if t not in ('DemoDailyCounter','DemoNumberReservation')}
    finally:c.rollback();c.close()


def test_all():
    report={}
    attempt=uuid.uuid4().hex[:12]
    source=TestReader()
    try:
        try:verify_connection(source.connection);raise AssertionError('Source accepted as writer target')
        except ValueError:report['sourceWriteGuard']='PASS_REJECTED_BEFORE_DML'
    finally:source.close()
    first=core_fingerprints()
    result=execute_sample('INTEGRATION_NORMAL_'+attempt)
    assert core_fingerprints()==first
    report['normal8Encounters24Cls']=result
    for name,kwargs,expected,message in [('afterReset',{'fail_after':'reset'},RuntimeError,'Injected failure after reset'),
                                 ('midway',{'fail_after':1},RuntimeError,'Injected failure midway'),
                                 ('missingReview',{'corrupt':'review'},ValueError,'Current result unreviewed'),
                                 ('wrongAllocation',{'corrupt':'money'},ValueError,'Payment/allocation mismatch')]:
        before=core_fingerprints()
        try:execute_sample('PROBE_'+name+'_'+attempt,sample_count=1,**kwargs);raise AssertionError('Probe not rejected: '+name)
        except expected as error:
            if isinstance(error,AssertionError):raise
            if message not in str(error):raise AssertionError('Wrong failure for '+name+': '+str(error)) from error
        assert core_fingerprints()==before,'Rollback failed '+name
        report[name]='PASS_REJECTED_AND_SQL_ROLLBACK_RESTORED_CORE_HASHES'
    c=connection();probe_id=None
    try:
        key='INDEPENDENT_REPLAY_PROBE03';payload=sha({'probe':3})
        assert not replay(c,payload,key)
        probe_id=c.execute("INSERT CommandReceipt(account_id,command_type,idempotency_key,request_hash,resource_type,resource_id) OUTPUT INSERTED.id VALUES(8063,'DEMO_REBUILD_COMMITTED',?,?,'WorkSchedule',3569)",key,payload).fetchone()[0]
        c.commit();c.close();c=connection()
        assert replay(c,payload,key)
        try:replay(c,sha({'different':True}),key);raise AssertionError('Conflicting replay accepted')
        except ValueError:pass
        c.rollback()
        report['durableReplayAcrossConnections']='PASS'
    finally:
        if probe_id:
            c.execute('DELETE CommandReceipt WHERE id=? AND idempotency_key=?',probe_id,'INDEPENDENT_REPLAY_PROBE03');c.commit()
        c.close()
    assert core_fingerprints()==first
    report['completeRebuild36Batches']='SEE_FULL_WITHOUT_V31_REPORT_FOR_60_CASE_ACCEPTANCE'
    Path('backend/target/demo-rebuild03-sql-tests.json').write_text(json.dumps(report,default=str,indent=2),encoding='utf-8')
    print(json.dumps({k:('PASS' if isinstance(v,dict) else v) for k,v in report.items()}))


if __name__=='__main__':test_all()
