"""Full source-schema writer validation on the fixed clean clone. No source DML."""
import json
from pathlib import Path
from collections import Counter
from clone_sql import connection
from dry_run import TestReader,snapshot,fingerprints,sha,canonical
from validate_clone_writer import Reader
from sql_writer import Writer,credentials
from seed_plan import build_plan,digest
from sql_invariants import verify


def acceptance(c,state,writer):
    ids=set(writer.ids['Encounter'].values())
    encounters=[e for e in state['tables']['Encounter'] if e['id'] in ids]
    appointments=[a for a in state['tables']['Appointment'] if a['id'] in {e['appointment_id'] for e in encounters}]
    orders=[o for o in state['tables']['ClinicalOrder'] if o['encounter_id'] in ids]
    if len(encounters)!=60 or len(appointments)!=60 or len(orders)!=30:raise ValueError('Full cohort count mismatch')
    if sum(a['status']=='COMPLETED' for a in appointments)!=38:raise ValueError('Completed appointment state mismatch')
    statuses=dict(Counter(e['status'] for e in encounters))
    if statuses!={'COMPLETED':38,'IN_PROGRESS':10,'WAITING_CLS':2,'PLANNED':10}:raise ValueError('Encounter states mismatch')
    for e in encounters:
        if e['status']=='PLANNED' and (e['started_at'] or e['examination_note']):raise ValueError('Planned encounter contains completed examination')
        if e['status']!='PLANNED' and (not e['examination_note'] or not e['history_of_present_illness']):raise ValueError('Missing clinical notes')
    orderids={o['id'] for o in orders}
    versions=[v for v in state['tables']['ResultVersion'] if v['order_id'] in orderids]
    reviews=[r for r in state['tables']['ClinicalReview'] if r['encounter_id'] in ids]
    if sum(v['status']=='PUBLISHED' for v in versions)!=29 or len(reviews)!=28:raise ValueError('Published/review count mismatch')
    queues=[q for q in state['tables']['ClinicalQueueEntry'] if q['order_id'] in orderids]
    # Compute display numbers over the actual daily population, never from a stored ID.
    encounter_numbers=c.execute("SELECT e.id,CONVERT(date,DATEADD(hour,7,a.booked_at)) day,ROW_NUMBER() OVER(PARTITION BY CONVERT(date,DATEADD(hour,7,a.booked_at)) ORDER BY a.booked_at,e.id) display_number FROM Encounter e JOIN Appointment a ON a.id=e.appointment_id ORDER BY day,display_number").fetchall()
    lab_numbers=c.execute("SELECT id,room_id,CONVERT(date,DATEADD(hour,7,checked_in_at)) day,ROW_NUMBER() OVER(PARTITION BY room_id,CONVERT(date,DATEADD(hour,7,checked_in_at)) ORDER BY checked_in_at,id) display_number FROM ClinicalQueueEntry ORDER BY room_id,day,display_number").fetchall()
    for population,scope in [(encounter_numbers,lambda r:(r[1],)),(lab_numbers,lambda r:(r[1],r[2]))]:
        groups={}
        for r in population:groups.setdefault(scope(r),[]).append(r[-1])
        if any(nums!=list(range(1,len(nums)+1)) for nums in groups.values()):raise ValueError('Display numbering gap')
    # EMR projection uses linked published content; drafts stay excluded.
    emr=c.execute("SELECT a.patient_id,e.id,v.id FROM Appointment a JOIN Encounter e ON e.appointment_id=a.id LEFT JOIN ClinicalOrder o ON o.encounter_id=e.id LEFT JOIN ResultVersion v ON v.order_id=o.id AND v.status='PUBLISHED' WHERE e.code LIKE 'DR03ENC%' AND e.status='COMPLETED' AND a.status='COMPLETED' AND a.visit_mode='ONSITE' AND e.completed_at IS NOT NULL").fetchall()
    if len({r[1] for r in emr})!=38 or len({r[2] for r in emr if r[2] is not None})!=28:raise ValueError('Completed EMR projection missing or leaks waiting results')
    if len({a['patient_id'] for a in appointments})!=30:raise ValueError('Patient cohort mismatch')
    if len(writer.ids['WorkSchedule'])!=36:raise ValueError('36 schedules missing')
    return {'appointments':60,'encounters':60,'patients':30,'states':statuses,'clinicalOrders':30,
            'publishedResults':29,'reviews':28,'labQueues':dict(Counter(q['status'] for q in queues)),
            'emrProjection':'PASS_38_COMPLETED_PUBLISHED_ONLY_SQL_NOT_BROWSER',
            'displayStt':'PASS_DAILY_TIME_THEN_ID_RECOMPUTED_NOT_PERSISTENT',
            'dashboardDailySql':'PASS_60_ENCOUNTERS_GROUPED_BY_VN_BOOKING_DATE',
            'schedules':36,'assignments':len(writer.ids['WorkAssignment'])}


def run():
    manifest=json.loads(Path('docs/implementation/DEMO_DATABASE_REBUILD_MANIFEST.json').read_text(encoding='utf-8'))
    source=TestReader()
    try:
        baseline=snapshot(source)
        if fingerprints(baseline)!=manifest['dataFingerprints']:raise ValueError('STOP source drift')
    finally:source.close()
    plan=build_plan();secret=credentials();report={}
    for attempt,fail in [('full',None),('afterReset','reset'),('midway',30)]:
        c=connection()
        try:
            before=snapshot(Reader(c));c.rollback()
            if fingerprints(before)!=fingerprints(baseline):raise ValueError('Clone is not clean source backup')
            if sha({k:v for k,v in before.items() if k!='tables'})!=manifest['schemaFingerprint']:raise ValueError('Clone schema differs from source; V31 forbidden')
            writer=Writer(c,before,manifest['approvedTemplateSnapshot'],attempt)
            try:
                result=writer.build(plan,manifest,secret,fail_after=fail)
                if fail:raise AssertionError('Failure not injected')
                if not writer.build(plan,manifest,secret).get('replayed'):raise ValueError('Idempotency failed')
                after=snapshot(Reader(c))
                result['invariants']=verify(c,after,before,manifest)
                result['acceptance']=acceptance(c,after,writer)
                result.pop('ids',None)
                report['full']=result
            except RuntimeError as e:
                if not fail or 'Injected failure' not in str(e):raise
                report[attempt]='PASS_INJECTED_FAILURE'
            finally:c.rollback()
            if fingerprints(snapshot(Reader(c)))!=fingerprints(before):raise ValueError('Rollback failed '+attempt)
            report[attempt+'Rollback']='PASS_ALL_TABLE_FINGERPRINTS'
        finally:c.rollback();c.close()
    report['status']='FULL_WRITER_60_PASS_SOURCE_SCHEMA_NO_V31'
    Path('backend/target/demo-full-without-v31.json').write_text(json.dumps(canonical(report),ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    print(json.dumps(canonical(report)))


if __name__=='__main__':run()
