"""Read-only SQL Server Test inventory and in-memory reset/rebuild rehearsal.

There is intentionally no apply/execute switch, DML generator or production DSN.
pyodbc is needed only for the inventory command, not for unit tests.
"""
import argparse
from collections import defaultdict, deque
from datetime import date, datetime, time
from decimal import Decimal
import hashlib
import json
from pathlib import Path
import re

from seed_plan import build_plan, validate_plan, digest, rehearse_seed, SimulatedRollback

DATABASE = 'SuncareClinicMigrationTest'
SERVER = '127.0.0.1,1433'
OPERATIONS = {'Appointment','AppointmentEvent','ClinicalOrder','ClinicalOrderEvent',
              'ClinicalQueueEntry','ClinicalReview','CommandReceipt','Diagnosis','Encounter',
              'EncounterEvent','EncounterHistorySnapshot','EncounterSymptom','FileObject',
              'Invoice','InvoiceLine','Payment','PaymentAllocation','PaymentEvent','PaymentRequest',
              'Prescription','PrescriptionItem','PrevisitResponse','ResultAttachment','ResultValue',
              'ResultVersion','VitalSign','WorkAssignment','WorkSchedule'}
DEMO_SCHEDULES = {2516,2517,2518,2519,2520,2521,3202,3203,3204,3205,3206,3207,3208,3209,3210,3211,3578,3579}
P16_SCHEDULES = {3569,3570}


def canonical(value):
    if isinstance(value, dict):return {k:canonical(v) for k,v in sorted(value.items())}
    if isinstance(value, (list,tuple)):return [canonical(v) for v in value]
    if isinstance(value, bytes):return {'bytes':len(value),'sha256':hashlib.sha256(value).hexdigest()}
    if isinstance(value, (date,datetime,time)):return value.isoformat()
    if isinstance(value, Decimal):return str(value)
    return value


def sha(value):
    return hashlib.sha256(json.dumps(canonical(value),sort_keys=True,separators=(',',':')).encode()).hexdigest()


def check_read_only(sql):
    if not re.match(r'^SELECT\s',sql,re.I) or ';' in sql or '--' in sql or '/*' in sql:
        raise ValueError('Only one SELECT statement is permitted')
    if re.search(r'\b(INSERT|UPDATE|DELETE|TRUNCATE|DROP|ALTER|CREATE|MERGE|EXEC|EXECUTE|INTO|NEXT|OPENROWSET|OPENQUERY|OPENDATASOURCE|USE|SuncareClinic|msdb|master|tempdb)\b',sql,re.I):
        raise ValueError('Non-read-only or cross-database SQL rejected')


class TestReader:
    def __init__(self, database=DATABASE, connector=None):
        # Validate BEFORE importing driver/connecting. No environment or connection-string overrides.
        if database != DATABASE:raise ValueError('Production/unknown database is forbidden')
        if connector is None:
            import pyodbc
            connector=pyodbc.connect
        self.connection=connector('DRIVER={ODBC Driver 17 for SQL Server};SERVER='+SERVER+
                                  ';DATABASE='+DATABASE+';Trusted_Connection=yes;Encrypt=yes;TrustServerCertificate=yes;ApplicationIntent=ReadOnly',
                                  autocommit=False, attrs_before={101:1})
        self.statement_count=0
        try:
            if self.select('SELECT DB_NAME() AS database_name')[0]['database_name']!=DATABASE:
                raise ValueError('DB_NAME guard failed')
        except BaseException:
            self.connection.rollback()
            self.connection.close()
            raise

    def select(self, sql):
        check_read_only(sql)
        cur=self.connection.cursor().execute(sql)
        self.statement_count+=1
        return [dict(zip([c[0] for c in cur.description],row)) for row in cur.fetchall()]

    def close(self):
        self.connection.rollback()  # no commit path, even for the read transaction
        self.connection.close()


def snapshot(reader):
    names=reader.select("SELECT s.name schema_name,t.name table_name FROM sys.tables t JOIN sys.schemas s ON s.schema_id=t.schema_id WHERE t.is_ms_shipped=0 ORDER BY s.name,t.name")
    tables={}
    for item in names:
        schema,name=item['schema_name'],item['table_name']
        if schema!='dbo' or not re.fullmatch(r'[A-Za-z_][A-Za-z_0-9]*',name):
            raise ValueError('Unexpected schema/table; inventory must be reviewed')
        tables[name]=reader.select('SELECT * FROM [dbo].['+name+']')
    fks=reader.select("SELECT fk.name,OBJECT_NAME(fk.parent_object_id) child_table,pc.name child_column,OBJECT_NAME(fk.referenced_object_id) parent_table,rc.name parent_column,fc.constraint_column_id,fk.delete_referential_action_desc delete_action,fk.is_disabled,fk.is_not_trusted FROM sys.foreign_keys fk JOIN sys.foreign_key_columns fc ON fc.constraint_object_id=fk.object_id JOIN sys.columns pc ON pc.object_id=fc.parent_object_id AND pc.column_id=fc.parent_column_id JOIN sys.columns rc ON rc.object_id=fc.referenced_object_id AND rc.column_id=fc.referenced_column_id ORDER BY fk.name,fc.constraint_column_id")
    columns=reader.select("SELECT t.name table_name,c.name column_name,ty.name data_type,c.max_length,c.is_nullable,c.is_identity FROM sys.tables t JOIN sys.columns c ON c.object_id=t.object_id JOIN sys.types ty ON ty.user_type_id=c.user_type_id ORDER BY t.name,c.column_id")
    checks=reader.select('SELECT OBJECT_NAME(parent_object_id) table_name,name,definition,is_disabled,is_not_trusted FROM sys.check_constraints ORDER BY name')
    indexes=reader.select('SELECT OBJECT_NAME(object_id) table_name,name,is_unique,filter_definition FROM sys.indexes WHERE is_unique=1 ORDER BY object_id,index_id')
    return {'tables':tables,'foreignKeys':fks,'columns':columns,'checks':checks,'indexes':indexes}


def fingerprints(state):
    return {t:{'count':len(rows),'sha256':sha(sorted(sha(r) for r in rows))} for t,rows in state['tables'].items()}


def row_key(table, row):
    if table=='ResultAttachment':return (row['result_version_id'],row['file_id'])
    return row.get('id')


def foreign_key_edges(state):
    tables=state['tables'];groups=defaultdict(list);edges=[];orphans=[]
    for fk in state['foreignKeys']:groups[fk['name']].append(fk)
    for name,parts in groups.items():
        first=parts[0];parent=first['parent_table'];child=first['child_table']
        parents={tuple(r[f['parent_column']] for f in parts):r for r in tables[parent]}
        for row in tables[child]:
            value=tuple(row[f['child_column']] for f in parts)
            if any(v is None for v in value):continue
            if value not in parents:
                orphans.append({'fk':name,'childId':row.get('id'),'valuesHash':sha(value)})
            elif parent in OPERATIONS and child in OPERATIONS:
                edges.append(((child,row_key(child,row)),(parent,row_key(parent,parents[value]))))
    # CommandReceipt has polymorphic resource references, not SQL FK.
    missing_receipts=[]
    for receipt in tables['CommandReceipt']:
        kind=receipt['resource_type'];rid=receipt['resource_id']
        if kind in OPERATIONS:
            if any(r['id']==rid for r in tables[kind]):
                edges.append((('CommandReceipt',receipt['id']),(kind,rid)))
            else:missing_receipts.append(receipt['id'])
    return edges,orphans,missing_receipts


def closure(roots, edges):
    adjacency=defaultdict(set)
    for a,b in edges:
        adjacency[a].add(b);adjacency[b].add(a)
    visited=set(roots);pending=deque(roots)
    while pending:
        for target in adjacency[pending.popleft()]:
            if target not in visited:visited.add(target);pending.append(target)
    return visited


def reset_manifest(state):
    tables=state['tables'];edges,orphans,missing=foreign_key_edges(state)
    schedules={r['id'] for r in tables['WorkSchedule']}
    if not DEMO_SCHEDULES|P16_SCHEDULES <= schedules:
        raise ValueError('Baseline schedule roots missing; scope must be reviewed')
    protected_roots={('WorkSchedule',i) for i in P16_SCHEDULES}
    protected_roots|={('PaymentEvent',r['id']) for r in tables['PaymentEvent']}
    protected=closure(protected_roots,edges)
    candidates=closure({('WorkSchedule',i) for i in DEMO_SCHEDULES},edges)
    overlap=candidates&protected
    if overlap:raise ValueError('DEMO/P16-provider closures overlap; reset refused')
    # Unknown rows default to KEEP. Never infer deletion authority from a naming prefix.
    delete=candidates-protected
    entries=[]
    for table,rows in sorted(tables.items()):
        selected=[r for r in rows if (table,row_key(table,r)) in delete]
        ids=sorted(row_key(table,r) for r in selected)
        entries.append({'table':table,'currentRows':len(rows),'deleteRows':len(ids),
                        'deleteIds':ids,'deleteRowHashes':{str(row_key(table,r)):sha(r) for r in selected},
                        'keepRows':len(rows)-len(ids),
                        'protectedOperationalIds':sorted(row_key(table,r) for r in rows if (table,row_key(table,r)) in protected)})
    for child,parent in edges:
        if parent in delete and child not in delete:
            raise AssertionError('Kept row would reference deleted parent')
    # Simulate reset in memory; SQL FK + polymorphic receipt closure must still hold.
    simulated={**state,'tables':{t:[r for r in rs if (t,row_key(t,r)) not in delete] for t,rs in tables.items()}}
    _,after_orphans,after_missing=foreign_key_edges(simulated)
    if orphans or missing or after_orphans or after_missing:
        raise AssertionError('FK/receipt invariants failed')
    return {'tables':entries,'totalDeleteRows':len(delete),
            'tablesWithDeletes':sum(bool(t['deleteRows']) for t in entries),
            'protectedRoots':sorted(protected_roots),'unknownScheduleIds':sorted(schedules-DEMO_SCHEDULES-P16_SCHEDULES),
            'fkBeforeAfter':'PASS','receiptBeforeAfter':'PASS','simulationOnly':True,
            'selfReferencePolicy':'successors first, never disable FK or null references'}


def blockers(state, plan):
    tables=state['tables'];issues=[]
    for code,reason in [
        ('HISTORICAL_PRICE_COVERAGE','Existing prices do not cover October or new doctors; immutable catalog policy forbids silently inventing/backdating prices.'),
        ('HISTORICAL_MEMBERSHIP','Existing department/head terms do not cover the target period; additions need approval and exact windows.'),
        ('STT_MIGRATION_NOT_AUTHORIZED','No persistent daily encounter/LAB numbering exists; no-reuse requires a separately committed reservation, not rollback-reusable counter.'),
        ('WEEKLY_BATCH_INTERPRETATION','9 weekly groups require 36 WorkSchedule rows for 4 departments; literal 9 total cannot serve all departments with existing schema.'),
        ('HISTORICAL_EXECUTION_ADAPTER','In-memory scenarios are prepared; an invariant-preserving historical Test writer is not implemented or verified.'),
        ('OPEN_CASE_CLOCK','Open cases pinned to 2026-12-06; must revalidate actual shift before execution; cannot move system clock.'),
        ('CAPACITY_24_REQUIRES_APPROVAL','24 visits fit the busiest proposed assignment; this is a proposed capacity, not an existing approved configuration.'),
        ('RX_TEMPLATE_REUSE_APPROVAL','Reuse only approved Prescription309/Drug85 literal values; approve applying this DEMO template to the cohort.'),
        ('PATIENT_PUBLISHED_CLS_COVERAGE','30 patients + 30 orders including 2 waiting: 28 have completed published CLS EMR, 2 have current CLS outside completed EMR. Full published CLS EMR for all requires at least32 orders or a changed target.'),
        ('LIVE_RESET_FREEZE','Test writers/webhook must be stopped before final backup and destructive transaction; not stopped in dry-run.'),
    ]:issues.append({'code':code,'reason':reason})
    if not any(r['id']==309 and r['status']=='ISSUED' for r in tables['Prescription']):
        issues.append({'code':'RX309_MISSING','reason':'Approved literal template is unavailable; do not infer doses.'})
    return issues


def approved_templates(state):
    """De-identified literal TASK01 values, captured before proposed deletion of their source."""
    tables=state['tables']
    prescription=next((r for r in tables['Prescription'] if r['id']==309),None)
    items=[r for r in tables['PrescriptionItem'] if r['prescription_id']==309]
    fields=['drug_id','dose','route','frequency','duration_days','quantity','instruction','dose_unit','dispensing_unit']
    cbc_fields=['analyte_id','numeric_value','text_value','unit','reference_text','abnormal_flag']
    rx={'sourcePrescriptionId':309,'status':prescription['status'] if prescription else None,
        'items':[{k:r[k] for k in fields if k in r} for r in items]}
    cbc=[{k:r[k] for k in cbc_fields if k in r} for r in tables['ResultValue'] if r['result_version_id']==595]
    return {'rx':rx,'cbc':cbc,'sha256':sha({'rx':rx,'cbc':cbc}),
            'reuse':'NEEDS_COHORT_REUSE_APPROVAL','notMedicalAdvice':True}


def run(database, output):
    if not __debug__:
        raise ValueError('Optimized Python mode is forbidden: model assertions must remain enabled')
    reader=TestReader(database)
    try:
        before=snapshot(reader)
        flyway=before['tables']['flyway_schema_history']
        v30=[r for r in flyway if r['version']=='30' and r['success']]
        if len(v30)!=1 or v30[0]['checksum']!=-993207388:
            raise ValueError('V30 guard failed; no manifest produced')
        if any(f['is_disabled'] or f['is_not_trusted'] for f in before['foreignKeys']):
            raise ValueError('Disabled/untrusted FK; stop')
        original_hash=sha(fingerprints(before))
        reset=reset_manifest(before)
        plan=build_plan();summary=validate_plan(plan)
        virtual=rehearse_seed(plan)
        if rehearse_seed(plan,virtual)!=virtual:raise AssertionError('Replay duplicates virtual rows')
        virtual_hash=sha(virtual)
        try:
            rehearse_seed(plan,virtual,fail_after=100)
            raise AssertionError('Failure injection did not run')
        except SimulatedRollback:
            if sha(virtual)!=virtual_hash:raise AssertionError('Virtual rollback changed committed state')
        second=build_plan()
        if digest(plan)!=digest(second):raise AssertionError('Nondeterministic seed plan')
        if reset!=reset_manifest(before):raise AssertionError('Nondeterministic reset plan')
        after=snapshot(reader)
        if fingerprints(before)!=fingerprints(after):raise ValueError('Concurrent database drift; no approval report')
        report={'task':'DEMO.REBUILD.02','database':DATABASE,'server':SERVER,
                'status':'DRY_RUN_PASS_EXECUTION_BLOCKED','writesExecuted':0,
                'toolFingerprints':{p.name:hashlib.sha256(p.read_bytes()).hexdigest()
                                    for p in [Path(__file__),Path(__file__).with_name('seed_plan.py')]},
                'databaseFingerprint':original_hash,
                'schemaFingerprint':sha({k:v for k,v in before.items() if k!='tables'}),
                'flywayFingerprint':sha(flyway),'reset':reset,'create':summary,
                'seedPlanHash':digest(plan),'seedPlan':plan,
                'approvedTemplateSnapshot':approved_templates(before),
                'blockers':blockers(before,plan),
                'checks':{'dbGuard':'PASS','fkClosure':'PASS','idempotentPlan':'PASS',
                          'noDatabaseDrift':'PASS','modelStructuralInvariants':'PASS',
                          'moneyValidation':'BLOCKED_MISSING_EFFECTIVE_PRICES',
                          'virtualReplayRollback':'PASS',
                          'sqlStatements':'SELECT_ONLY','readTransaction':'ROLLBACK_ON_CLOSE',
                          'writeTransactionRollback':'NOT_EXECUTED_FORBIDDEN_IN_THIS_TASK',
                          'sqlConcurrency':'NOT_EXECUTED_NO_SCHEMA_OR_WRITES',
                          'allergy':'EXISTING_OTHER_NOTE_BRANCH_NO_CATALOG_CREATES'},
                'dataFingerprints':fingerprints(before)}
        report['manifestHash']=sha({k:v for k,v in report.items() if k!='manifestHash'})
        output=Path(output)
        if output.resolve().suffix!='.json':raise ValueError('JSON report path required')
        output.write_text(json.dumps(canonical(report),ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
        print(json.dumps({'status':report['status'],'deleteRows':reset['totalDeleteRows'],
                          'deleteTables':reset['tablesWithDeletes'],'plannedCreateRows':summary['totalRows'],
                          'plannedCreateTables':summary['tablesWithCreates'],
                          'manifestHash':report['manifestHash'],'writesExecuted':0}))
    finally:
        reader.close()


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--database',choices=[DATABASE],default=DATABASE)
    p.add_argument('--output',required=True)
    a=p.parse_args()
    run(a.database,a.output)
