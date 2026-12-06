"""Pure safety/model tests. No SQL connection, fixture import or application login."""
from copy import deepcopy
import unittest

from dry_run import TestReader, DATABASE, check_read_only, closure
from seed_plan import build_plan, validate_plan, digest, rehearse_seed, SimulatedRollback


class GuardTests(unittest.TestCase):
    def test_main_and_injected_database_rejected_before_connection(self):
        def must_not_connect(*args,**kwargs):
            self.fail('Connector must not be called for forbidden database')
        for name in ['SuncareClinic','master','SuncareClinicMigrationTest;Database=SuncareClinic','suncareclinicmigrationtest','']:
            with self.subTest(name=name), self.assertRaises(ValueError):
                TestReader(name,connector=must_not_connect)

    def test_dml_ddl_cross_database_and_sequence_reservation_are_rejected(self):
        for sql in ['DELETE FROM Encounter','INSERT INTO Encounter VALUES(1)',
                    'UPDATE Encounter SET status=1','TRUNCATE TABLE Encounter',
                    'DROP TABLE Encounter','EXEC some_proc','SELECT 1; DELETE FROM Encounter',
                    'SELECT * INTO copy FROM Encounter','SELECT NEXT VALUE FOR dbo.counter',
                    'SELECT * FROM [SuncareClinic].dbo.Encounter','SELECT 1 -- comment',
                    "SELECT * FROM OPENQUERY(other,'SELECT 1')"]:
            with self.subTest(sql=sql), self.assertRaises(ValueError):check_read_only(sql)

    def test_only_read_queries_are_allowed(self):
        check_read_only('SELECT DB_NAME() AS database_name')
        check_read_only('SELECT * FROM [dbo].[Encounter]')

    def test_fk_connected_component_keeps_all_evidence_dependencies(self):
        a=('PaymentEvent',1);b=('PaymentRequest',2);c=('Invoice',3)
        d=('Encounter',4);unrelated=('Encounter',99)
        kept=closure({a},[(a,b),(b,c),(c,d)])
        self.assertEqual({a,b,c,d},kept)
        self.assertNotIn(unrelated,kept)


class SeedModelTests(unittest.TestCase):
    def setUp(self):self.plan=build_plan()

    def test_deterministic_manifest_and_cohort_sizes(self):
        self.assertEqual(digest(self.plan),digest(build_plan()))
        summary=validate_plan(self.plan)
        self.assertEqual(60,summary['counts']['Encounter'])
        self.assertEqual(30,summary['counts']['ClinicalOrder'])
        self.assertEqual(12,len({r['encounter'] for r in self.plan['rows']['ClinicalOrder']}))
        self.assertEqual(36,summary['counts']['WorkSchedule'])
        self.assertEqual(460,summary['counts']['WorkAssignment'])
        self.assertFalse(self.plan['writerImplemented'])
        self.assertFalse(self.plan['databaseWritesAllowed'])

    def test_replay_does_not_duplicate_virtual_rows(self):
        first=rehearse_seed(self.plan)
        self.assertEqual(first,rehearse_seed(self.plan,first))

    def test_partial_failure_leaves_original_virtual_store_unchanged(self):
        store={'Existing':{'preserved':{'key':'preserved','value':'unchanged'}}}
        before=deepcopy(store)
        with self.assertRaises(SimulatedRollback):rehearse_seed(self.plan,store,fail_after=100)
        self.assertEqual(before,store)

    def test_replay_with_changed_payload_is_rejected(self):
        store=rehearse_seed(self.plan)
        store['Encounter']['encounter:00']['status']='WRONG'
        with self.assertRaises(ValueError):rehearse_seed(self.plan,store)

    def test_completed_result_without_review_fails(self):
        self.plan['rows']['ClinicalReview'].pop(0)
        with self.assertRaises(AssertionError):validate_plan(self.plan)

    def test_review_of_wrong_encounter_fails(self):
        self.plan['rows']['ClinicalReview'][0]['encounter']='encounter:59'
        with self.assertRaises(AssertionError):validate_plan(self.plan)

    def test_queue_for_unpaid_order_fails(self):
        self.plan['rows']['ClinicalOrder'][0]['fullyPaid']=False
        with self.assertRaises(AssertionError):validate_plan(self.plan)

    def test_missing_allocation_fails(self):
        self.plan['rows']['PaymentAllocation'].pop(0)
        with self.assertRaises(AssertionError):validate_plan(self.plan)

    def test_double_booked_room_or_staff_fails(self):
        row=deepcopy(self.plan['rows']['WorkAssignment'][0]);row['key']='duplicate-slot'
        self.plan['rows']['WorkAssignment'].append(row)
        with self.assertRaises(AssertionError):validate_plan(self.plan)


if __name__=='__main__':unittest.main()
