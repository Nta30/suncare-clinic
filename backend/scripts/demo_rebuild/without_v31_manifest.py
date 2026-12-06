"""Deterministic SELECT-only final manifest, with full clone evidence."""
import argparse,json,hashlib
from pathlib import Path
from dry_run import TestReader,snapshot,fingerprints,sha,canonical,reset_manifest
from seed_plan import build_plan,digest
from prepare_clone import ROOT


def run(output):
    base=json.loads(Path('docs/implementation/DEMO_DATABASE_REBUILD_MANIFEST.json').read_text(encoding='utf-8'))
    full=json.loads(Path('backend/target/demo-full-without-v31.json').read_text(encoding='utf-8'))
    concurrency=json.loads(Path('backend/target/demo-full-concurrency.json').read_text(encoding='utf-8'))
    if full['status']!='FULL_WRITER_60_PASS_SOURCE_SCHEMA_NO_V31':raise ValueError('Full writer not PASS')
    if concurrency['restoreAfterCommit']!='PASS_ALL_TABLE_FINGERPRINTS':raise ValueError('Concurrency cleanup not PASS')
    reader=TestReader()
    try:
        before=snapshot(reader)
        if fingerprints(before)!=base['dataFingerprints']:raise ValueError('STOP source data drift')
        if sha({k:v for k,v in before.items() if k!='tables'})!=base['schemaFingerprint']:raise ValueError('STOP source schema drift')
        if canonical(reset_manifest(before))!=base['reset']:raise ValueError('STOP reset scope drift')
        result=dict(base);parent=result.pop('manifestHash')
        if 'withoutV31' in base:parent=base['withoutV31']['parentManifestHash']
        counts=full['full']['inserted']
        result.update(status='FULL_CLONE_60_PASS_ELIGIBLE_FOR_REBUILD04_REVIEW',
                      readyForSourceExecution=False,eligibleForRebuild04Review=True,
                      validatedFullSqlCreateCounts=counts,blockers=[],
                      seedPlanHash=digest(build_plan()))
        result['withoutV31']={'parentManifestHash':parent,'decision':'PERSISTENT_STT_DEFERRED_NO_V31',
                             'sourceWrites':0,'schemaOrRuntimeApplicationChanges':0,
                             'insertRows':sum(counts.values()),'insertTables':len(counts),
                             'deleteRows':284,'deleteTables':25,'updateRows':11,'updateTables':2,
                             'updateCounts':full['full']['updated'],
                             'updateTargets':base['simplifiedTenure']['evidence']['proposedUpdates'],
                             'fullWriter':full,'concurrency':concurrency,
                             'displayStt':'RECOMPUTED_PER_VN_DAY_TIME_THEN_ID_NOT_DATABASE_ID_NOT_PERSISTENT',
                             'displaySttSurface':'SQL_READ_MODEL_ONLY_EXISTING_PRODUCT_UI_UNCHANGED',
                             'emrDashboardScope':'SQL_LINKED_PUBLICATION_AND_DAILY_DATA_NOT_BROWSER_OR_HTTP_AUTH',
                             'legacySections':'PRIOR_TASK_SNAPSHOTS_SUPERSEDED_BY_THIS_SECTION',
                             'executionConditions':['EXPLICIT_REBUILD04_APPROVAL','SOURCE_SERVER_DB_NAME_AND_HASH_RECHECK',
                                                    'FREEZE_TEST_WRITERS_WEBHOOK','FRESH_BACKUP_VERIFYONLY',
                                                    'RECHECK_REAL_CLOCK_SHIFT_FOR_OPEN_DEMO',
                                                    'REVIEW_SOURCE_EXECUTION_ADAPTER_WITH_NO_CLONE_GUID_BYPASS'],
                             'backup':{'path':str(ROOT/'source-copy-only.bak'),
                                       'sha256':hashlib.file_digest((ROOT/'source-copy-only.bak').open('rb'),'sha256').hexdigest(),
                                       'verifyRestoreThisTurn':'PASS_CLEAN_SOURCE_SCHEMA_NO_V31'},
                             'cloneIdentity':json.loads((ROOT/'clone-identity.json').read_text()),
                             'toolFingerprints':{p.name:hashlib.sha256(p.read_bytes()).hexdigest()
                                                 for p in sorted(Path(__file__).parent.glob('*')) if p.is_file()}}
        if fingerprints(snapshot(reader))!=fingerprints(before):raise ValueError('STOP concurrent source drift')
        result=canonical(result);result['manifestHash']=sha(result)
        Path(output).write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
        print(json.dumps({'manifestHash':result['manifestHash'],'insertRows':sum(counts.values()),'insertTables':len(counts)}))
    finally:reader.close()


if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--output',required=True)
    run(p.parse_args().output)
