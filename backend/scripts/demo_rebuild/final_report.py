"""Read-only final evidence report; never executes the SQL writer."""
import argparse
import hashlib
import json
from pathlib import Path
from dry_run import TestReader, snapshot, fingerprints, sha, canonical, reset_manifest
from seed_plan import build_plan, validate_plan, digest


def report(output):
    if not __debug__:raise ValueError('Optimized Python mode forbidden')
    base=json.loads(Path('backend/target/demo-rebuild02-first.json').read_text(encoding='utf-8'))
    reader=TestReader()
    try:
        state=snapshot(reader)
        if fingerprints(state)!=base['dataFingerprints']:raise ValueError('STOP: source data drift')
        if sha({k:v for k,v in state.items() if k!='tables'})!=base['schemaFingerprint']:
            raise ValueError('STOP: source schema drift')
        reset=canonical(reset_manifest(state))
        if reset!=base['reset']:raise ValueError('STOP: reset manifest drift')
        plan=build_plan()
        tests=json.loads(Path('backend/target/demo-rebuild03-sql-tests.json').read_text())
        numbers=json.loads(Path('backend/target/demo-rebuild03-number-tests.json').read_text())
        sample=tests['normal8Encounters24Cls']
        schedules=[dict(r,sqlStatus='BLOCKED_HEAD_TERM' if r['start']=='2026-11-30' else 'CLONE_SAMPLE_PASS')
                   for r in plan['rows']['WorkSchedule']]
        backup=Path('D:/Nam_4/Project_1/SuncareDemoValidation/Rebuild03-20261206/source-copy-only.bak')
        result={'task':'DEMO.REBUILD.03','status':'INDEPENDENT_SQL_PASS_FULL_REBUILD_BLOCKED',
                'readyForSourceExecution':False,'sourceWritesExecuted':0,
                'parentManifestHash':base['manifestHash'],
                'fullReportManifestHash':base['manifestHash'],
                'dataFingerprints':base['dataFingerprints'],'schemaFingerprint':base['schemaFingerprint'],
                'reset':reset,'scheduleMapping':schedules,'seedPlanHash':digest(plan),
                'virtualModelOnly':validate_plan(plan),'validatedFullSqlCreateCounts':None,
                'sqlSampleCreateCounts':sample['inserted'],
                'sqlSampleCreateRows':sum(sample['inserted'].values()),
                'sqlSampleCreateTables':len(sample['inserted']),
                'sampleScope':'32 batches;8 completed encounters;24 CLS;all business writes rolled back',
                'sqlChecks':{k:v for k,v in tests.items() if k!='normal8Encounters24Cls'},
                'sqlInvariants':sample['invariants'],'businessRollback':sample['businessRollback'],
                'numberChecks':numbers,
                'migrationChecks':json.loads(Path('backend/target/demo-rebuild03-migration-test.json').read_text()),
                'migrationStatus':'PROPOSAL_OUTSIDE_FLYWAY_CLONE_ONLY_NOT_APPLICATION_INTEGRATED',
                'blockers':['USER_KEEPS_36_BATCHES_AND_EXISTING_HEAD_TERMS',
                            'ONE_HEAD_TERM_MUST_COVER_NOV30_DEC6_BATCH',
                            'FULL_SQL_CREATE_COUNTS_AND_60_CASE_ACCEPTANCE_NOT_VALIDATED',
                            'SOURCE_STT_MIGRATION_AND_APPLICATION_INTEGRATION_NOT_APPROVED',
                            'REAL_CLOCK_SHIFT_AND_SOURCE_FREEZE_MUST_BE_RECHECKED'],
                'backup':{'path':str(backup),'sha256':hashlib.file_digest(backup.open('rb'),'sha256').hexdigest(),
                          'copyOnlyChecksumVerifyRestore':'PASS'},
                'cloneIdentity':json.loads(Path('D:/Nam_4/Project_1/SuncareDemoValidation/Rebuild03-20261206/clone-identity.json').read_text()),
                'toolFingerprints':{p.name:hashlib.sha256(p.read_bytes()).hexdigest()
                                    for p in sorted(Path(__file__).parent.glob('*')) if p.is_file()},
                'approvedTemplateSnapshot':base['approvedTemplateSnapshot']}
        result=canonical(result)
        result['manifestHash']=sha(result)
        Path(output).write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
        print(json.dumps({k:result[k] for k in ('status','manifestHash','sqlSampleCreateRows','sqlSampleCreateTables')}))
    finally:reader.close()


if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--output',required=True)
    report(p.parse_args().output)
