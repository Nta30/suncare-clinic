"""Two real clone SQL writers, durable replay; restore clean backup afterwards."""
import json
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
from clone_sql import connection,verify_connection
from dry_run import snapshot,fingerprints,TestReader,sha
from validate_clone_writer import Reader
from sql_writer import Writer,credentials,replay
from sql_invariants import verify
from seed_plan import build_plan,digest
from full_without_v31 import acceptance
from restore_clean_clone import restore


def run():
    manifest=json.loads(Path('docs/implementation/DEMO_DATABASE_REBUILD_MANIFEST.json').read_text(encoding='utf-8'))
    source=TestReader()
    try:
        baseline=snapshot(source)
        if fingerprints(baseline)!=manifest['dataFingerprints']:raise ValueError('STOP source drift')
        try:verify_connection(source.connection)
        except ValueError:pass
        else:raise ValueError('Source accepted as writer target')
    finally:source.close()
    c=connection()
    try:
        if fingerprints(snapshot(Reader(c)))!=fingerprints(baseline):raise ValueError('Clone not clean')
    finally:c.rollback();c.close()
    plan=build_plan();secret=credentials();barrier=Barrier(2)
    def execute(index):
        conn=connection()
        try:
            barrier.wait(timeout=30)
            w=Writer(conn,baseline,manifest['approvedTemplateSnapshot'],'RACE'+str(index))
            result=w.build(plan,manifest,secret)
            if not result.get('replayed'):
                after=snapshot(Reader(conn));verify(conn,after,baseline,manifest);acceptance(conn,after,w)
            conn.commit()
            return {'replayed':bool(result.get('replayed')),'createdEncounters':result['inserted'].get('Encounter',0)}
        finally:conn.rollback();conn.close()
    try:
        with ThreadPoolExecutor(max_workers=2) as pool:results=list(pool.map(execute,range(2)))
        if sorted(r['createdEncounters'] for r in results)!=[0,60]:raise ValueError('Concurrent cohort duplicated')
        c=connection()
        try:
            if not replay(c,digest(plan)):raise ValueError('Durable replay missing')
            try:replay(c,sha({'conflict':True}))
            except ValueError:pass
            else:raise ValueError('Conflicting payload accepted')
            if c.execute("SELECT COUNT(*) FROM Encounter WHERE code LIKE 'DR03ENC%'").fetchone()[0]!=60:raise ValueError('Wrong committed total')
        finally:c.rollback();c.close()
        report={'concurrentFullWriters':results,'durableReplayNewConnection':'PASS','payloadConflict':'PASS',
                'sourceConnectionRejectedBeforeDml':'PASS','scope':'CLONE_ONLY_FULL_COMMIT_THEN_RESTORE_SOURCE_BACKUP'}
    finally:restore()
    c=connection()
    try:
        if fingerprints(snapshot(Reader(c)))!=fingerprints(baseline):raise ValueError('Clean restore hash mismatch')
        report['restoreAfterCommit']='PASS_ALL_TABLE_FINGERPRINTS'
    finally:c.rollback();c.close()
    Path('backend/target/demo-full-concurrency.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
    print(json.dumps(report))


if __name__=='__main__':run()
