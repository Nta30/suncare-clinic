"""Restore the explicitly pinned disposable clone, never the source instance."""
import json
from pathlib import Path
from prepare_clone import CLONE,DATABASE,ROOT,connect,drain
from clone_sql import connection


def restore():
    c=connection()  # Validate existing clone GUID before permitting replacement.
    c.close()
    identity=json.loads((ROOT/'clone-identity.json').read_text())
    master=connect(CLONE,'master')
    try:
        actual=master.execute("SELECT CONVERT(nvarchar(256),SERVERPROPERTY('ServerName'))").fetchone()[0]
        if actual!=identity['cloneIdentity'] or not actual.upper().endswith('\\MSSQLSERVER01'):
            raise ValueError('Clone server guard failed')
        backup=str(ROOT/'source-copy-only.bak')
        drain(master.execute('RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM',backup))
        cursor=master.execute('RESTORE FILELISTONLY FROM DISK=?',backup)
        files=cursor.fetchall();drain(cursor)
        data=next(r[0] for r in files if r[2]=='D');log=next(r[0] for r in files if r[2]=='L')
        master.execute('ALTER DATABASE [SuncareClinicMigrationTest] SET SINGLE_USER WITH ROLLBACK IMMEDIATE')
        try:
            drain(master.execute('RESTORE DATABASE [SuncareClinicMigrationTest] FROM DISK=? WITH REPLACE,MOVE ? TO ?,MOVE ? TO ?,CHECKSUM,RECOVERY',backup,data,str(ROOT/'clone.mdf'),log,str(ROOT/'clone_log.ldf')))
        finally:master.execute('ALTER DATABASE [SuncareClinicMigrationTest] SET MULTI_USER')
    finally:master.close()
    c=connect(CLONE,DATABASE)
    try:identity['cloneDatabaseGuid']=str(c.execute('SELECT database_guid FROM sys.database_recovery_status WHERE database_id=DB_ID()').fetchone()[0])
    finally:c.close()
    identity['cleanRestoreWithoutV31']=True
    (ROOT/'clone-identity.json').write_text(json.dumps(identity,indent=2),encoding='utf-8')
    print('PASS: clean clone restored from verified source backup; no source writes')


if __name__=='__main__':restore()
