CREATE TABLE ledger_rules (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BINARY(16) NOT NULL,
    title_keyword VARCHAR(100),
    type VARCHAR(32),
    category VARCHAR(64),
    min_amount BIGINT,
    max_amount BIGINT,
    action VARCHAR(32) NOT NULL,
    label VARCHAR(50),
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_ledger_rules_user (user_id, id),
    CONSTRAINT ck_ledger_rules_label CHECK ((action = 'LABEL') = (label IS NOT NULL))
);

CREATE TABLE ledger_settings (
    user_id BINARY(16) NOT NULL,
    month_start_day INT NOT NULL,
    PRIMARY KEY (user_id),
    CONSTRAINT ck_ledger_settings_start_day CHECK (month_start_day BETWEEN 1 AND 28)
);

-- Hibernate는 ENUM 칸에 이미 있는 표의 새 값을 더해 주지 않아, 새 권한(RULES_WRITE)을 넣다가 서버가 멈춘다. VARCHAR로 바꿔 두면 시작할 때 새 값까지 든 ENUM으로 다시 맞춘다.
SET @table_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'agent_connection_scopes');
SET @sql = IF(@table_exists = 1, 'ALTER TABLE agent_connection_scopes MODIFY COLUMN scope VARCHAR(32) NOT NULL', 'SELECT 1');
PREPARE statement FROM @sql;
EXECUTE statement;
DEALLOCATE PREPARE statement;
