-- P27.a/P27.b approved catalog, 2026-11-28.
-- Conditional rows and BOTH protein-urine alternatives remain inactive by owner decision.
-- Reference intervals are unconfirmed: insert NULL, never infer normal/critical limits.
-- Run through Import-ServiceAnalytes.ps1 with an explicit database; V24 is required.
SET NOCOUNT ON;
SET XACT_ABORT ON;

IF @ExpectedDatabase IS NULL OR @ExpectedDatabase NOT IN (N'SuncareClinicMigrationTest', N'SuncareClinic')
    OR DB_NAME() <> @ExpectedDatabase
    THROW 52710, 'Unexpected database for the service analyte seed.', 1;

IF COL_LENGTH('dbo.ServiceAnalyte', 'value_type') IS NULL
    THROW 52711, 'Apply the V24 value_type migration before seeding analytes.', 1;

BEGIN TRY
    BEGIN TRANSACTION;
    DECLARE @LockResult INT;
    EXEC @LockResult = sys.sp_getapplock
        @Resource = N'Suncare.ServiceAnalyte.P27b', @LockMode = 'Exclusive',
        @LockOwner = 'Transaction', @LockTimeout = 30000;
    IF @LockResult < 0 THROW 52712, 'Cannot acquire the service analyte seed lock.', 1;

    DECLARE @Seed TABLE (
        service_code VARCHAR(40) NOT NULL,
        code VARCHAR(40) NOT NULL,
        name NVARCHAR(150) NOT NULL,
        default_unit NVARCHAR(50) NULL,
        value_type VARCHAR(16) NOT NULL,
        sort_order INT NOT NULL,
        is_active BIT NOT NULL,
        PRIMARY KEY (service_code, code)
    );

    INSERT @Seed (service_code, code, name, default_unit, value_type, sort_order, is_active) VALUES
    ('CLS-ACID-URIC', 'URATE', N'Acid uric máu', N'µmol/L', 'NUMERIC', 10, 1),
    ('CLS-ALT', 'ALT', N'Hoạt độ ALT/GPT', N'U/L', 'NUMERIC', 10, 1),
    ('CLS-AST', 'AST', N'Hoạt độ AST/GOT', N'U/L', 'NUMERIC', 10, 1),
    ('CLS-CHOLESTEROL', 'CHOL_TOTAL', N'Cholesterol toàn phần', N'mmol/L', 'NUMERIC', 10, 1),
    ('CLS-CREATININE', 'CREATININE', N'Creatinine máu', N'µmol/L', 'NUMERIC', 10, 1),
    ('CLS-CRP', 'CRP', N'Protein phản ứng C', N'mg/L', 'NUMERIC', 10, 1),
    ('CLS-FT4', 'FT4', N'Thyroxine tự do', N'pmol/L', 'NUMERIC', 10, 1),
    ('CLS-GGT', 'GGT', N'Hoạt độ GGT', N'U/L', 'NUMERIC', 10, 1),
    ('CLS-GLUCOSE', 'GLUCOSE', N'Glucose máu', N'mmol/L', 'NUMERIC', 10, 1),
    ('CLS-HBA1C', 'HBA1C', N'Hemoglobin A1c', N'%', 'NUMERIC', 10, 1),
    ('CLS-HDL-C', 'HDL_C', N'HDL cholesterol', N'mmol/L', 'NUMERIC', 10, 1),
    ('CLS-LDL-C', 'LDL_C', N'LDL cholesterol', N'mmol/L', 'NUMERIC', 10, 1),
    ('CLS-TRIGLYCERID', 'TRIGLYCERIDE', N'Triglycerid', N'mmol/L', 'NUMERIC', 10, 1),
    ('CLS-TSH', 'TSH', N'Hormone kích thích tuyến giáp', N'mIU/L', 'NUMERIC', 10, 1),
    ('CLS-URE', 'UREA', N'Ure máu', N'mmol/L', 'NUMERIC', 10, 1),
    ('CLS-CTM', 'WBC', N'Số lượng bạch cầu', N'×10⁹/L', 'NUMERIC', 10, 1),
    ('CLS-CTM', 'NEUT_PCT', N'Tỷ lệ bạch cầu trung tính', N'%', 'NUMERIC', 20, 1),
    ('CLS-CTM', 'LYMPH_PCT', N'Tỷ lệ lympho', N'%', 'NUMERIC', 30, 1),
    ('CLS-CTM', 'MONO_PCT', N'Tỷ lệ bạch cầu mono', N'%', 'NUMERIC', 40, 1),
    ('CLS-CTM', 'EOS_PCT', N'Tỷ lệ bạch cầu ái toan', N'%', 'NUMERIC', 50, 1),
    ('CLS-CTM', 'BASO_PCT', N'Tỷ lệ bạch cầu ái kiềm', N'%', 'NUMERIC', 60, 1),
    ('CLS-CTM', 'NEUT_ABS', N'Số lượng bạch cầu trung tính', N'×10⁹/L', 'NUMERIC', 70, 1),
    ('CLS-CTM', 'LYMPH_ABS', N'Số lượng lympho', N'×10⁹/L', 'NUMERIC', 80, 1),
    ('CLS-CTM', 'MONO_ABS', N'Số lượng bạch cầu mono', N'×10⁹/L', 'NUMERIC', 90, 1),
    ('CLS-CTM', 'EOS_ABS', N'Số lượng bạch cầu ái toan', N'×10⁹/L', 'NUMERIC', 100, 1),
    ('CLS-CTM', 'BASO_ABS', N'Số lượng bạch cầu ái kiềm', N'×10⁹/L', 'NUMERIC', 110, 1),
    ('CLS-CTM', 'RBC', N'Số lượng hồng cầu', N'×10¹²/L', 'NUMERIC', 120, 1),
    ('CLS-CTM', 'HGB', N'Hemoglobin', N'g/L', 'NUMERIC', 130, 1),
    ('CLS-CTM', 'HCT', N'Hematocrit', N'%', 'NUMERIC', 140, 1),
    ('CLS-CTM', 'MCV', N'Thể tích trung bình hồng cầu', N'fL', 'NUMERIC', 150, 1),
    ('CLS-CTM', 'MCH', N'Lượng hemoglobin trung bình hồng cầu', N'pg', 'NUMERIC', 160, 1),
    ('CLS-CTM', 'MCHC', N'Nồng độ hemoglobin trung bình hồng cầu', N'g/L', 'NUMERIC', 170, 1),
    ('CLS-CTM', 'RDW_CV', N'Độ phân bố kích thước hồng cầu, hệ số biến thiên', N'%', 'NUMERIC', 180, 1),
    ('CLS-CTM', 'RDW_SD', N'Độ phân bố kích thước hồng cầu, độ lệch chuẩn', N'fL', 'NUMERIC', 190, 0),
    ('CLS-CTM', 'PLT', N'Số lượng tiểu cầu', N'×10⁹/L', 'NUMERIC', 200, 1),
    ('CLS-CTM', 'MPV', N'Thể tích trung bình tiểu cầu', N'fL', 'NUMERIC', 210, 1),
    ('CLS-CTM', 'PDW', N'Độ phân bố kích thước tiểu cầu', N'fL', 'NUMERIC', 220, 0),
    ('CLS-CTM', 'PLT_PCT', N'Thể tích khối tiểu cầu — plateletcrit', N'%', 'NUMERIC', 230, 0),
    ('CLS-DIEN-GIAI', 'NA', N'Natri máu', N'mmol/L', 'NUMERIC', 10, 1),
    ('CLS-DIEN-GIAI', 'K', N'Kali máu', N'mmol/L', 'NUMERIC', 20, 1),
    ('CLS-DIEN-GIAI', 'CL', N'Clorid máu', N'mmol/L', 'NUMERIC', 30, 1),
    ('CLS-APTT', 'APTT_SEC', N'Thời gian APTT', N's', 'NUMERIC', 10, 1),
    ('CLS-APTT', 'APTT_RATIO', N'Tỷ số APTT', NULL, 'NUMERIC', 20, 0),
    ('CLS-PT', 'PT_SEC', N'Thời gian prothrombin', N's', 'NUMERIC', 10, 1),
    ('CLS-PT', 'INR', N'Chỉ số bình thường hóa quốc tế', NULL, 'NUMERIC', 20, 1),
    ('CLS-PT', 'PT_ACTIVITY', N'Hoạt tính prothrombin — Quick', N'%', 'NUMERIC', 30, 0),
    ('CLS-MAU-LANG', 'ESR_1H', N'Tốc độ máu lắng giờ thứ nhất', N'mm/h', 'NUMERIC', 10, 1),
    ('CLS-MAU-LANG', 'ESR_2H', N'Độ lắng sau hai giờ', N'mm', 'NUMERIC', 20, 0),
    ('CLS-HBSAG', 'HBSAG_RESULT', N'Kết quả xét nghiệm HBsAg', NULL, 'TEXT', 10, 1),
    ('CLS-PROTEIN-NIEU', 'U_PROTEIN_CONC', N'Nồng độ protein trong nước tiểu', N'g/L', 'NUMERIC', 10, 0),
    ('CLS-PROTEIN-NIEU', 'U_PROTEIN_24H', N'Lượng protein niệu trong 24 giờ', N'g/24h', 'NUMERIC', 10, 0),
    ('CLS-NUOC-TIEU', 'U_COLOR', N'Màu sắc nước tiểu', NULL, 'TEXT', 10, 1),
    ('CLS-NUOC-TIEU', 'U_CLARITY', N'Độ trong nước tiểu', NULL, 'TEXT', 20, 1),
    ('CLS-NUOC-TIEU', 'U_SG', N'Tỷ trọng nước tiểu', NULL, 'NUMERIC', 30, 1),
    ('CLS-NUOC-TIEU', 'U_PH', N'pH nước tiểu', NULL, 'NUMERIC', 40, 1),
    ('CLS-NUOC-TIEU', 'U_LEU', N'Leukocyte esterase', NULL, 'TEXT', 50, 1),
    ('CLS-NUOC-TIEU', 'U_NIT', N'Nitrit', NULL, 'TEXT', 60, 1),
    ('CLS-NUOC-TIEU', 'U_PRO', N'Protein trên que thử', NULL, 'TEXT', 70, 1),
    ('CLS-NUOC-TIEU', 'U_GLU', N'Glucose trên que thử', NULL, 'TEXT', 80, 1),
    ('CLS-NUOC-TIEU', 'U_KET', N'Thể ceton', NULL, 'TEXT', 90, 1),
    ('CLS-NUOC-TIEU', 'U_URO', N'Urobilinogen', NULL, 'TEXT', 100, 1),
    ('CLS-NUOC-TIEU', 'U_BIL', N'Bilirubin', NULL, 'TEXT', 110, 1),
    ('CLS-NUOC-TIEU', 'U_BLOOD', N'Phản ứng máu/hemoglobin trên que thử', NULL, 'TEXT', 120, 1),
    ('CLS-NUOC-TIEU', 'U_RBC_MICRO', N'Hồng cầu trong cặn lắng', N'/HPF', 'TEXT', 130, 0),
    ('CLS-NUOC-TIEU', 'U_WBC_MICRO', N'Bạch cầu trong cặn lắng', N'/HPF', 'TEXT', 140, 0),
    ('CLS-NUOC-TIEU', 'U_SQUAMOUS', N'Tế bào biểu mô lát', N'/HPF', 'TEXT', 150, 0),
    ('CLS-NUOC-TIEU', 'U_RENAL_TRANS', N'Tế bào biểu mô thận/chuyển tiếp', N'/HPF', 'TEXT', 160, 0),
    ('CLS-NUOC-TIEU', 'U_CASTS', N'Trụ niệu', N'/LPF', 'TEXT', 170, 0),
    ('CLS-NUOC-TIEU', 'U_CRYSTALS', N'Tinh thể', NULL, 'TEXT', 180, 0),
    ('CLS-NUOC-TIEU', 'U_BACTERIA', N'Vi khuẩn quan sát', NULL, 'TEXT', 190, 0),
    ('CLS-NUOC-TIEU', 'U_YEAST', N'Nấm men quan sát', NULL, 'TEXT', 200, 0),
    ('CLS-NUOC-TIEU', 'U_ASC', N'Acid ascorbic trên que thử', NULL, 'TEXT', 210, 0);

    IF (SELECT COUNT(*) FROM @Seed) <> 72
        OR (SELECT COUNT(DISTINCT service_code) FROM @Seed) <> 23
        OR (SELECT COUNT(*) FROM @Seed WHERE is_active=1) <> 55
        THROW 52713, 'The approved analyte seed manifest is incomplete.', 1;

    IF EXISTS (
        SELECT 1 FROM (SELECT DISTINCT service_code FROM @Seed) n
        LEFT JOIN dbo.Service s WITH (HOLDLOCK) ON s.code=n.service_code
        WHERE s.id IS NULL OR s.service_type<>'CLS' OR s.result_type IS NULL
            OR s.result_type<>'LAB' OR s.is_active<>1
    ) THROW 52714, 'A required active LAB service is missing or has a different type.', 1;

    -- Preserve existing clinical catalog decisions; mismatched definitions need review.
    -- Activity and reference text may subsequently be explicitly confirmed by the owner.
    IF EXISTS (
        SELECT 1 FROM @Seed n JOIN dbo.Service s ON s.code=n.service_code
        JOIN dbo.ServiceAnalyte a WITH (UPDLOCK,HOLDLOCK) ON a.service_id=s.id AND a.code=n.code
        WHERE EXISTS (
            SELECT a.code COLLATE Latin1_General_100_BIN2, a.name COLLATE Latin1_General_100_BIN2,
                a.default_unit COLLATE Latin1_General_100_BIN2, a.value_type COLLATE Latin1_General_100_BIN2, a.sort_order
            EXCEPT
            SELECT n.code COLLATE Latin1_General_100_BIN2, n.name COLLATE Latin1_General_100_BIN2,
                n.default_unit COLLATE Latin1_General_100_BIN2, n.value_type COLLATE Latin1_General_100_BIN2, n.sort_order
        )
    ) THROW 52715, 'An existing analyte code has a different definition. No catalog rows were overwritten.', 1;

    INSERT dbo.ServiceAnalyte (service_id,code,name,default_unit,value_type,reference_text,sort_order,is_active)
    SELECT s.id,n.code,n.name,n.default_unit,n.value_type,NULL,n.sort_order,n.is_active
    FROM @Seed n JOIN dbo.Service s ON s.code=n.service_code
    WHERE NOT EXISTS (
        SELECT 1 FROM dbo.ServiceAnalyte a WITH (UPDLOCK,HOLDLOCK)
        WHERE a.service_id=s.id AND a.code=n.code
    );
    DECLARE @Inserted INT=@@ROWCOUNT;
    COMMIT TRANSACTION;

    SELECT DB_NAME() AS database_name,@Inserted AS analytes_inserted,
        (SELECT COUNT(*) FROM @Seed) AS manifest_analytes,
        (SELECT COUNT(DISTINCT service_code) FROM @Seed) AS manifest_services;
END TRY
BEGIN CATCH
    IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
