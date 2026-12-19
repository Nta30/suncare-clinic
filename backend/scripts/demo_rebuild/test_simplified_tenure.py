"""Clone-only tenure rehearsal, no schema change; always rolls back."""
import json
from datetime import datetime, timedelta
from pathlib import Path
from clone_sql import connection
from dry_run import TestReader, snapshot, fingerprints, canonical, sha
from validate_clone_writer import Reader
from seed_plan import build_plan

HEADS={3077:(4402,8201,141),3078:(4403,8202,142),503:(7140,11668,703),502:(7142,11670,704)}
MEMBERS={5168:(4402,3077),5169:(4403,3078),5170:(4404,3078),
         7628:(7139,503),7629:(7140,503),7630:(7141,502),7631:(7142,502)}


def run():
    manifest=json.loads(Path('docs/implementation/DEMO_DATABASE_REBUILD_MANIFEST.json').read_text(encoding='utf-8'))
    source=TestReader()
    try:
        original=snapshot(source)
        if fingerprints(original)!=manifest['dataFingerprints']:raise ValueError('STOP: source drift')
    finally:source.close()
    c=connection()
    try:
        before=snapshot(Reader(c));c.rollback()
        # The old clone contains previously approved number experiments. Never use
        # those tables/columns as evidence for a schema-preserving full writer.
        before_fp=fingerprints(before)
        for table in ('DepartmentHeadAssignment','StaffDepartment','WorkSchedule'):
            if before_fp[table]!=manifest['dataFingerprints'][table]:raise ValueError('Clone tenure baseline drift')
        edits=[]
        start=datetime(2026,10,5,17)
        for table,targets in [('DepartmentHeadAssignment',{v[2]:(v[0],dep) for dep,v in HEADS.items()}),('StaffDepartment',MEMBERS)]:
            for rid,(staff,dep) in targets.items():
                row=next(x for x in before['tables'][table] if x['id']==rid)
                if row['staff_id']!=staff or row['department_id']!=dep:raise ValueError('Wrong DEMO owner')
                # Only extend backward. Endpoints, IDs and the entire previously
                # effective interval remain unchanged, including future coverage.
                if row['valid_from']<start:raise ValueError('Unexpected existing start')
                overlaps=c.execute(f'SELECT COUNT(*) FROM {table} WHERE '+
                    ('department_id=?' if table=='DepartmentHeadAssignment' else 'staff_id=?')+
                    ' AND id<>? AND valid_from<? AND (valid_to IS NULL OR valid_to>?)',
                    dep if table=='DepartmentHeadAssignment' else staff,rid,row['valid_from'],start).fetchone()[0]
                if overlaps:raise ValueError('Proposed extension overlaps another row')
                c.execute(f'UPDATE {table} SET valid_from=? WHERE id=?',start,rid)
                edits.append({'table':table,'id':rid,'staffId':staff,'departmentId':dep,
                              'oldFromUtc':row['valid_from'],'newFromUtc':start,'unchangedToUtc':row['valid_to']})
        checks=[]
        for schedule in build_plan()['rows']['WorkSchedule']:
            dep=schedule['departmentId'];staff,account,term=HEADS[dep]
            lo=datetime.fromisoformat(schedule['start'])-timedelta(hours=7)
            hi=datetime.fromisoformat(schedule['end'])+timedelta(hours=17)
            head=c.execute('SELECT COUNT(*) FROM DepartmentHeadAssignment WHERE staff_id=? AND department_id=? AND valid_from<=? AND (valid_to IS NULL OR valid_to>=?)',staff,dep,lo,hi).fetchone()[0]
            member=c.execute('SELECT COUNT(*) FROM StaffDepartment WHERE staff_id=? AND department_id=? AND valid_from<=? AND (valid_to IS NULL OR valid_to>=?)',staff,dep,lo,hi).fetchone()[0]
            roles={r[0] for r in c.execute("SELECT r.code FROM Account a JOIN Staff s ON s.id=a.staff_id JOIN AccountRole ar ON ar.account_id=a.id JOIN Role r ON r.id=ar.role_id WHERE a.id=? AND s.id=? AND a.status='ACTIVE' AND s.is_active=1",account,staff)}
            if head!=1 or member!=1 or not {'DOCTOR','DEPARTMENT_HEAD'}<=roles:raise ValueError('Head coverage/role failed '+schedule['key'])
            checks.append({'key':schedule['key'],'singleTermCoverage':'PASS','headMembership':'PASS','activeRoles':'PASS'})
        for rid,(staff,dep) in MEMBERS.items():
            if c.execute('SELECT COUNT(*) FROM StaffDepartment WHERE id=? AND valid_from<=? AND valid_to>=?',rid,start,datetime(2026,12,6,17)).fetchone()[0]!=1:raise ValueError('Existing DEMO staff does not cover full period')
        after=snapshot(Reader(c))
        after_fp=fingerprints(after)
        for table in before['tables']:
            old={r['id']:r for r in before['tables'][table]} if table in ('DepartmentHeadAssignment','StaffDepartment') else None
            if old is not None:
                selected={e['id'] for e in edits if e['table']==table}
                for row in after['tables'][table]:
                    expected=dict(old[row['id']])
                    if row['id'] in selected:expected['valid_from']=start
                    # SQL rowversion changes automatically; no other payload may change.
                    if sha({k:v for k,v in row.items() if k!='version'})!=sha({k:v for k,v in expected.items() if k!='version'}):raise ValueError('Out-of-scope personnel change')
            elif before_fp[table]!=after_fp[table]:raise ValueError('Unexpected change '+table)
        c.rollback()
        if fingerprints(snapshot(Reader(c)))!=before_fp:raise ValueError('Rollback mismatch')
        report=canonical({'status':'TENURE_COMPONENT_PASS_FULL_WRITER_BLOCKED_SCHEMA_DEPENDENCY',
                          'sourceWrites':0,'schemaChanges':0,'proposedUpdates':edits,'checks36':checks,
                          'existingStaffMembership7':'PASS','rollback':'PASS_ALL_CLONE_TABLE_HASHES',
                          'scope':'SQL_PREDICATES_MATCH_CURRENT_REPOSITORY_NOT_HTTP_PUBLISH_ACCEPTANCE',
                          'fullWriter':'NOT_RUN_REQUIRES_PRIOR_V31_NUMBER_SCHEMA',
                          'dailyStt':'BLOCKED_NO_SOURCE_PERSISTENT_NUMBER_SCHEMA_NO_V31_ALLOWED'})
        Path('backend/target/demo-simplified-tenure.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
        print(json.dumps({'status':report['status'],'headUpdates':4,'membershipUpdates':7,'checks36':len(checks),'rollback':report['rollback']}))
    finally:c.rollback();c.close()


if __name__=='__main__':run()
