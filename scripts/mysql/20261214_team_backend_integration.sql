-- MySQL 8.x. #19의 20261122/20261123 SQL 적용 후, 통합 앱 기동 전에 실행한다.
-- 앱 쓰기를 중단하고 DB/파일을 백업한다. DDL은 자동 커밋되며 자동 실행되지 않는다.
-- 구형 DB에는 #20의 legacy_bookmark_baseline SQL을 가장 먼저 적용한다.
-- 이미 있는 컬럼/테이블은 건너뛰지만 기존 FK 정책은 SHOW CREATE TABLE로 별도 확인한다.
SET @integration_sql = IF(
    (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookmarks' AND column_name='analysis_request_id')=0,
    'ALTER TABLE bookmarks ADD COLUMN analysis_request_id VARCHAR(36) NULL', 'SELECT 1');
PREPARE integration_migration FROM @integration_sql;
EXECUTE integration_migration;
DEALLOCATE PREPARE integration_migration;

SET @integration_sql = IF(
    (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookmarks' AND column_name='analysis_requested_at')=0,
    'ALTER TABLE bookmarks ADD COLUMN analysis_requested_at DATETIME(6) NULL', 'SELECT 1');
PREPARE integration_migration FROM @integration_sql;
EXECUTE integration_migration;
DEALLOCATE PREPARE integration_migration;

SET @integration_sql = IF(
    (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookmarks' AND column_name='analysis_space_id')=0,
    'ALTER TABLE bookmarks ADD COLUMN analysis_space_id BIGINT NULL', 'SELECT 1');
PREPARE integration_migration FROM @integration_sql;
EXECUTE integration_migration;
DEALLOCATE PREPARE integration_migration;

SET @integration_sql = IF(
    (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookmarks' AND column_name='saved_by_user_id')=0,
    'ALTER TABLE bookmarks ADD COLUMN saved_by_user_id BIGINT NULL', 'SELECT 1');
PREPARE integration_migration FROM @integration_sql;
EXECUTE integration_migration;
DEALLOCATE PREPARE integration_migration;

SET @integration_sql = IF(
    (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='bookmarks' AND column_name='saved_by_user_id' AND referenced_table_name='users')=0,
    'ALTER TABLE bookmarks ADD CONSTRAINT fk_bookmark_saved_by FOREIGN KEY(saved_by_user_id) REFERENCES users(id) ON DELETE SET NULL', 'SELECT 1');
PREPARE integration_migration FROM @integration_sql;
EXECUTE integration_migration;
DEALLOCATE PREPARE integration_migration;

CREATE TABLE IF NOT EXISTS comments (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    bookmark_id BIGINT NOT NULL,
    author_id BIGINT NULL,
    content VARCHAR(1000) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    edited_at DATETIME(6) NULL,
    INDEX idx_comment_bookmark(bookmark_id,id),
    CONSTRAINT fk_comment_bookmark FOREIGN KEY(bookmark_id) REFERENCES bookmarks(id) ON DELETE CASCADE,
    CONSTRAINT fk_comment_author FOREIGN KEY(author_id) REFERENCES users(id) ON DELETE SET NULL
);

CREATE TABLE IF NOT EXISTS conversations (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    title VARCHAR(51) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    last_message_at DATETIME(6) NOT NULL,
    INDEX idx_conversation_user_updated(user_id,last_message_at),
    CONSTRAINT fk_conversation_user FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS conversation_messages (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    role ENUM('USER','ASSISTANT') NOT NULL,
    content TEXT NOT NULL,
    clarification BIT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    INDEX idx_message_conversation(conversation_id,id),
    CONSTRAINT fk_message_conversation FOREIGN KEY(conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS conversation_message_bookmarks (
    message_id BIGINT NOT NULL,
    rank_order INT NOT NULL,
    bookmark_id BIGINT NOT NULL,
    PRIMARY KEY(message_id,rank_order),
    CONSTRAINT fk_message_bookmarks FOREIGN KEY(message_id) REFERENCES conversation_messages(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS vector_sync_tasks (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    bookmark_id BIGINT NOT NULL,
    operation ENUM('DELETE','UPDATE_SPACE') NOT NULL,
    attempts INT NOT NULL,
    next_attempt_at DATETIME(6) NOT NULL,
    last_error VARCHAR(500) NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_vector_sync_bookmark UNIQUE(bookmark_id),
    INDEX idx_vector_sync_next_attempt(next_attempt_at)
);

-- 요청 ID를 만들기 전 저장된 링크의 PENDING은 자동 재전송하지 않는다.
-- 기존 상태와 요약은 유지한다. 요청 ID 없는 PENDING은 필요 시 재분석 API로 재요청한다.
