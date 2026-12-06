"""Read-only deterministic report for the no-schema tenure decision."""
import argparse
import json
import hashlib
from pathlib import Path
from dry_run import TestReader, snapshot, fingerprints, sha, canonical


def run(output):
    base=json.loads(Path('docs/implementation/DEMO_DATABASE_REBUILD_MANIFEST.json').read_text(encoding='utf-8'))
    evidence=json.loads(Path('backend/target/demo-simplified-tenure.json').read_text(encoding='utf-8'))
    reader=TestReader()
    try:
        state=snapshot(reader)
        if fingerprints(state)!=base['dataFingerprints']:raise ValueError('STOP: source data drift')
        if sha({k:v for k,v in state.items() if k!='tables'})!=base['schemaFingerprint']:raise ValueError('STOP: source schema drift')
        result=dict(base)
        parent=result.pop('manifestHash')
        if 'simplifiedTenure' in base:
            parent=base['simplifiedTenure']['parentManifestHash']
        result['status']='SIMPLIFIED_TENURE_PASS_FULL_WRITER_BLOCKED_NO_SCHEMA_STT'
        result['readyForSourceExecution']=False
        result['simplifiedTenure']={
            'parentManifestHash':parent,'decision03A':'CANCELLED_NOT_IMPLEMENTED',
            'contractBackendSchemaChanges':0,'newV31CreatedOrApplied':False,
            'evidence':evidence,'sourceDataSchemaUnchanged':'PASS',
            'plannedUpdateRows':11,'plannedUpdateTables':2,
            'plannedDeleteRows':284,'plannedDeleteTables':25,
            'validatedFullCreateCounts':None,
            'headMapping':[{'login':a['login_name'],'accountId':a['id'],'staffId':a['staff_id']}
                           for a in state['tables']['Account'] if a['id'] in (8201,8202,11668,11670)],
            'fullWriter':'BLOCKED_OLD_WRITER_REQUIRES_V31_SCHEMA_NOT_ALLOWED',
            'dailyNumberRequirement':'NOT_IMPLEMENTED_IN_SOURCE_API_REQUIRES_SCOPE_DECISION',
            'previousNumberEvidence':'HISTORICAL_CLONE_V31_NOT_SOURCE_COMPATIBILITY_PROOF',
            'backupStatus':'PREVIOUS_VERIFIED_BACKUP_UNCHANGED_NOT_RESTORED_THIS_TURN',
            'execution04Proposed':False,
            'tools':{p.name:hashlib.sha256(p.read_bytes()).hexdigest() for p in
                     (Path(__file__),Path(__file__).with_name('test_simplified_tenure.py'))}}
        result=canonical(result);result['manifestHash']=sha(result)
        Path(output).write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
        print(result['manifestHash'])
    finally:reader.close()


if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--output',required=True)
    run(p.parse_args().output)
