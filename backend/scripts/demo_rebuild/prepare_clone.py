"""One-time backup/restore to the fixed alternate SQL2022 instance, never REPLACE."""
import json
from pathlib import Path
import pyodbc
from dry_run import TestReader, snapshot, fingerprints

SOURCE='127.0.0.1,1433'
CLONE=r'localhost\MSSQLSERVER01'
DATABASE='SuncareClinicMigrationTest'
ROOT=Path('D:/Nam_4/Project_1/SuncareDemoValidation/Rebuild03-20261206')


def connect(server, database, autocommit=True):
    if server not in (SOURCE,CLONE) or database not in (DATABASE,'master'):
        raise ValueError('Connection target forbidden')
    return pyodbc.connect('DRIVER={ODBC Driver 17 for SQL Server};SERVER='+server+';DATABASE='+database+
                          ';Trusted_Connection=yes;Encrypt=yes;TrustServerCertificate=yes',autocommit=autocommit)


def drain(cursor):
    while cursor.nextset():pass


def prepare():
    manifest=json.loads(Path('docs/implementation/DEMO_DATABASE_REBUILD_MANIFEST.json').read_text(encoding='utf-8'))
    r=TestReader()
    try:
        if fingerprints(snapshot(r))!=manifest['dataFingerprints']:raise ValueError('SOURCE MANIFEST DRIFT: STOP')
    finally:r.close()
    target=connect(CLONE,'master')
    try:
        if target.execute("SELECT DB_ID(?)",DATABASE).fetchone()[0] is not None:
            raise ValueError('Clone database already exists: refusing restore/overwrite')
        identity=target.execute("SELECT CONVERT(nvarchar(256),SERVERPROPERTY('ServerName'))").fetchone()[0]
        if not identity.upper().endswith('\\MSSQLSERVER01'):raise ValueError('Wrong clone instance')
        source=connect(SOURCE,DATABASE)
        try:
            if source.execute('SELECT DB_NAME()').fetchone()[0]!=DATABASE:raise ValueError('Wrong source database')
            backup=ROOT/'source-copy-only.bak'
            if not backup.exists():
                drain(source.execute('BACKUP DATABASE [SuncareClinicMigrationTest] TO DISK=? WITH COPY_ONLY,CHECKSUM',str(backup)))
            drain(source.execute('RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM',str(backup)))
        finally:source.close()
        cursor=target.execute('RESTORE FILELISTONLY FROM DISK=?',str(backup))
        files=cursor.fetchall()
        drain(cursor)
        data=next(r[0] for r in files if r[2]=='D');log=next(r[0] for r in files if r[2]=='L')
        mdf=ROOT/'clone.mdf';ldf=ROOT/'clone_log.ldf'
        if mdf.exists() or ldf.exists():raise ValueError('Clone file already exists')
        drain(target.execute('RESTORE DATABASE [SuncareClinicMigrationTest] FROM DISK=? WITH MOVE ? TO ?, MOVE ? TO ?,CHECKSUM,RECOVERY',
                             str(backup),data,str(mdf),log,str(ldf)))
    finally:target.close()
    clone=connect(CLONE,DATABASE)
    try:
        if clone.execute('SELECT DB_NAME()').fetchone()[0]!=DATABASE:raise ValueError('Wrong clone database')
        guid=str(clone.execute('SELECT database_guid FROM sys.database_recovery_status WHERE database_id=DB_ID()').fetchone()[0])
    finally:clone.close()
    result={'database':DATABASE,'cloneServer':CLONE,'cloneIdentity':identity,'cloneDatabaseGuid':guid,
            'sourceServer':SOURCE,'backup':str(backup),'verifyOnly':'PASS','restored':True,
            'sourceBaselineManifestHash':manifest['fullReportManifestHash']}
    (ROOT/'clone-identity.json').write_text(json.dumps(result,indent=2),encoding='utf-8')
    Path('backend/target/demo-rebuild03-clone.json').write_text(json.dumps(result,indent=2),encoding='utf-8')
    print(json.dumps(result))


if __name__=='__main__':prepare()
