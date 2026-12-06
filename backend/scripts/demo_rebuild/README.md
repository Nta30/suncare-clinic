# DEMO.REBUILD.03 without V31

Current approved policy: preserve schema and existing IDs; daily STT is computed
for display by reception time and ID, never stored or promised immutable.
The old proposed V31 SQL and number tests are historical artifacts, not part of
this run. Never apply them. No runtime application or migration changes are made.

Writer SQL is pinned to localhost\MSSQLSERVER01 / SuncareClinicMigrationTest and
the verified clone database GUID. Source on loopback1433 is read-only. Credentials
stay outside Git in LocalAppData/SuncareClinicDemo/rebuild03, never emitted.

Run from repository root:

```powershell
python -m unittest discover -s backend/scripts/demo_rebuild -p test_dry_run.py -v
python backend/scripts/demo_rebuild/full_without_v31.py
python backend/scripts/demo_rebuild/full_replay_concurrency.py
```

full_without_v31 verifies the clean backup baseline, writes36 schedules and60
encounters in one transaction, checks full cohort invariants/replay, then rolls
back. Failure probes cover reset and halfway through the60 cases.
full_replay_concurrency commits a single full cohort on the disposable clone with
two competing writers, checks durable replay/conflict, then restores source backup.
restore_clean_clone.py replaces ONLY the pinned disposable clone after GUID/server
checks and VERIFYONLY; do not run with independent work on that clone. Source is
never restored/reset. Clone schema must match the source baseline (no V31).

Eleven explicitly approved DEMO tenure rows extend backward to2026-10-06; IDs,
endpoints and later terms stay unchanged. Old AuditEvent and all other protected
rows must survive exactly. Historical import audit timestamps describe import time;
clinical timestamps follow the simulated timeline, not a public API clock bypass.
No provider events or SePay bank transactions are fabricated.

EMR/dashboard/STT checks are SQL read-model checks against full linked data. They
do not certify browser rendering or public API authorization. Display numbers may
change when the population changes and are never database IDs. Publication scope,
roles, templates, actual clock/shifts, source freeze and fresh backup must be checked
again for source execution. There is no source apply command in these clone tools.
