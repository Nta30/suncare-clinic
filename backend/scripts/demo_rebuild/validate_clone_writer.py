"""SQL validation harness. Connections/writes restricted by clone_sql identity guard."""
import argparse,json
from pathlib import Path
from copy import deepcopy
from clone_sql import connection,void_reservation
from dry_run import snapshot,fingerprints,check_read_only,sha
from seed_plan import build_plan,validate_plan
from sql_writer import Writer,credentials
from sql_invariants import verify


class Reader:
    def __init__(self,c):self.c=c
    def select(self,sql):
        check_read_only(sql)
        cur=self.c.execute(sql)
        return [dict(zip([x[0] for x in cur.description],row)) for row in cur.fetchall()]


def execute_sample(attempt,full=False,fail_after=None,commit=False,sample_count=8,corrupt=None):
    if sample_count<1 or sample_count>8:raise ValueError('Independent sample limited to first8 valid weekly groups')
    c=connection();writer=None
    try:
        baseline=snapshot(Reader(c));c.rollback()
        manifest=json.loads(Path('docs/implementation/DEMO_DATABASE_REBUILD_MANIFEST.json').read_text(encoding='utf-8'))
        plan=build_plan();validate_plan(plan)
        if not full:
            plan=deepcopy(plan)
            plan['rows']['WorkSchedule']=[r for r in plan['rows']['WorkSchedule'] if int(r['key'].split(':')[1])<sample_count]
            plan['rows']['Encounter']=plan['rows']['Encounter'][:sample_count]
        secret=credentials() # generated outside SQL transaction; never emitted in report
        writer=Writer(c,baseline,manifest['approvedTemplateSnapshot'],attempt)
        try:
            result=writer.build(plan,manifest,secret,fail_after=fail_after)
            if writer.build(plan,manifest,secret).get('replayed') is not True:raise ValueError('SQL writer replay failed')
            if corrupt:
                eid=next(iter(writer.ids['Encounter'].values()))
                if corrupt=='review':c.execute('DELETE ClinicalReview WHERE encounter_id=?',eid)
                elif corrupt=='money':c.execute("UPDATE PaymentAllocation SET amount=amount+1 WHERE id=(SELECT MIN(a.id) FROM PaymentAllocation a JOIN Payment p ON p.id=a.payment_id WHERE p.code LIKE 'DR03PAY%')")
                elif corrupt=='number':c.execute('UPDATE Encounter SET daily_number=daily_number+1000 WHERE id=?',eid)
                else:raise ValueError('Unknown corruption probe')
            result['invariants']=verify(c,snapshot(Reader(c)),baseline,manifest)
            if commit:c.commit()
            else:c.rollback()
        except BaseException:
            c.rollback()
            raise
        if not commit:
            for rid in writer.reservations:void_reservation(rid)
            now=snapshot(Reader(c))
            before_fp=fingerprints(baseline);after_fp=fingerprints(now)
            for table in before_fp:
                if table not in ('DemoDailyCounter','DemoNumberReservation') and before_fp[table]!=after_fp[table]:
                    raise ValueError('Business rollback hash mismatch: '+table)
            result['businessRollback']='PASS'
        return result
    except BaseException:
        if writer:
            for rid in writer.reservations:void_reservation(rid)
        raise
    finally:c.rollback();c.close()


if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--attempt',required=True);p.add_argument('--full',action='store_true')
    a=p.parse_args()
    r=execute_sample(a.attempt,full=a.full)
    Path('backend/target/demo-rebuild03-writer-sample.json').write_text(json.dumps(r,default=str,indent=2),encoding='utf-8')
    print(json.dumps({k:v for k,v in r.items() if k!='ids'}))
