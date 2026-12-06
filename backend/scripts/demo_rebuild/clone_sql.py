"""All SQL write connections are pinned to the restored clone's server AND database GUID."""
import hashlib
import json
from pathlib import Path
import pyodbc
from prepare_clone import CLONE,DATABASE,ROOT


def connection():
    identity=json.loads((ROOT/'clone-identity.json').read_text(encoding='utf-8'))
    if identity['cloneServer']!=CLONE or identity['database']!=DATABASE:
        raise ValueError('Clone identity marker mismatch')
    c=pyodbc.connect('DRIVER={ODBC Driver 17 for SQL Server};SERVER='+CLONE+';DATABASE='+DATABASE+
                     ';Trusted_Connection=yes;Encrypt=yes;TrustServerCertificate=yes',autocommit=False)
    try:verify_connection(c)
    except BaseException:c.rollback();c.close();raise
    c.execute('SET XACT_ABORT ON')
    c.commit()
    return c


def verify_connection(c):
    identity=json.loads((ROOT/'clone-identity.json').read_text(encoding='utf-8'))
    row=c.execute("SELECT DB_NAME(),CONVERT(nvarchar(256),SERVERPROPERTY('ServerName')),database_guid FROM sys.database_recovery_status WHERE database_id=DB_ID()").fetchone()
    if row[0]!=DATABASE or row[1]!=identity['cloneIdentity'] or str(row[2]).upper()!=identity['cloneDatabaseGuid'].upper():
        raise ValueError('Write guard failed: clone identity required; source/main forbidden')


def reserve(kind, day, scope, request_key, payload_hash):
    if kind not in ('ENCOUNTER','LAB') or scope<0:raise ValueError('Invalid numbering scope')
    c=connection()
    try:
        resource=f'DEMO.NUMBER:{kind}:{day}:{scope}'
        result=c.execute("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=30000; SELECT @r",resource).fetchone()[0]
        if result<0:raise ValueError('Number reservation lock failed')
        old=c.execute('SELECT id,daily_number,request_hash,status,entity_kind,business_day,scope_id FROM dbo.DemoNumberReservation WITH(UPDLOCK,HOLDLOCK) WHERE request_key=?',request_key).fetchone()
        if old:
            if old[2]!=payload_hash or old[3]=='VOID' or old[4]!=kind or str(old[5])!=str(day) or old[6]!=scope:raise ValueError('Number request conflict or void reservation')
            c.commit();return old[0],old[1],True
        row=c.execute('SELECT last_number FROM dbo.DemoDailyCounter WITH(UPDLOCK,HOLDLOCK) WHERE entity_kind=? AND business_day=? AND scope_id=?',kind,day,scope).fetchone()
        number=(row[0] if row else 0)+1
        if row:c.execute('UPDATE dbo.DemoDailyCounter SET last_number=? WHERE entity_kind=? AND business_day=? AND scope_id=?',number,kind,day,scope)
        else:c.execute('INSERT dbo.DemoDailyCounter(entity_kind,business_day,scope_id,last_number) VALUES(?,?,?,?)',kind,day,scope,number)
        rid=c.execute("INSERT dbo.DemoNumberReservation(entity_kind,business_day,scope_id,daily_number,request_key,request_hash,status) OUTPUT INSERTED.id VALUES(?,?,?,?,?,?,'RESERVED')",kind,day,scope,number,request_key,payload_hash).fetchone()[0]
        c.commit()  # irrevocable reservation; caller business rollback cannot reissue its number
        return rid,number,False
    except BaseException:c.rollback();raise
    finally:c.close()


def request_key(value):return hashlib.sha256(value.encode()).hexdigest()


def void_reservation(rid):
    c=connection()
    try:
        c.execute("UPDATE dbo.DemoNumberReservation SET status='VOID' WHERE id=? AND status='RESERVED'",rid)
        c.commit()
    finally:c.close()
