-- MySQL 8.x: 오래된 로컬 DB에 category/analysis_status가 없을 때 먼저 적용.
-- 백업 후 앱 쓰기를 중단한다. 이후 20261122/20261123 스크립트를 순서대로 적용.
-- 기존 요약이 있는 자료는 SUCCESS, 나머지는 PENDING으로 보존한다.
SET @baseline_sql = IF(
    (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookmarks' AND column_name='category')=0,
    'ALTER TABLE bookmarks ADD COLUMN category VARCHAR(255) NULL',
    'SELECT ''category already exists'' AS migration_info'
);
PREPARE baseline_migration FROM @baseline_sql;
EXECUTE baseline_migration;
DEALLOCATE PREPARE baseline_migration;

SET @baseline_sql = IF(
    (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookmarks' AND column_name='analysis_status')=0,
    'ALTER TABLE bookmarks ADD COLUMN analysis_status ENUM(''PENDING'',''SUCCESS'',''FAILED'',''NOT_SUPPORTED'') NULL',
    'SELECT ''analysis_status already exists'' AS migration_info'
);
PREPARE baseline_migration FROM @baseline_sql;
EXECUTE baseline_migration;
DEALLOCATE PREPARE baseline_migration;
UPDATE bookmarks SET analysis_status=CASE WHEN summary IS NOT NULL AND TRIM(summary)<>'' THEN 'SUCCESS' ELSE 'PENDING' END WHERE analysis_status IS NULL;
ALTER TABLE bookmarks MODIFY COLUMN summary VARCHAR(2000) NULL;
ALTER TABLE bookmarks MODIFY COLUMN analysis_status ENUM('PENDING','SUCCESS','FAILED','NOT_SUPPORTED') NOT NULL;
