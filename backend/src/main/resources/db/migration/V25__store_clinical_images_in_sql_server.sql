-- CLS images use SQL binary storage. Legacy Cloudinary metadata remains valid.
ALTER TABLE dbo.FileObject ADD binary_data VARBINARY(MAX) NULL;
GO
ALTER TABLE dbo.FileObject DROP CONSTRAINT UQ_FileObject_cloudinary_public_id;
ALTER TABLE dbo.FileObject ALTER COLUMN cloudinary_public_id NVARCHAR(255) NULL;
ALTER TABLE dbo.FileObject ALTER COLUMN url NVARCHAR(2048) NULL;
CREATE UNIQUE INDEX UX_FileObject_cloudinary_public_id
    ON dbo.FileObject(cloudinary_public_id) WHERE cloudinary_public_id IS NOT NULL;
ALTER TABLE dbo.FileObject ADD CONSTRAINT CK_FileObject_storage CHECK (
    (binary_data IS NULL AND cloudinary_public_id IS NOT NULL AND url IS NOT NULL)
    OR
    (binary_data IS NOT NULL AND cloudinary_public_id IS NULL AND url IS NULL
        AND resource_type='IMAGE' AND delivery_type='database' AND access_class='MEDICAL'
        AND media_type IN ('image/jpeg','image/png') AND byte_size>0 AND byte_size<=5242880
        AND DATALENGTH(binary_data)=byte_size)
);
