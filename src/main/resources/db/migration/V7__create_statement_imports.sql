-- 카드사·은행 파일 가져오기. 올린 파일은 저장하지 않고, 어느 파일에서 온 거래인지만 남겨 통째로 되돌릴 수 있게 한다.
CREATE TABLE statement_imports (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BINARY(16) NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    saved_count INT NOT NULL,
    deleted_count INT NOT NULL,
    first_date DATE,
    last_date DATE,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_statement_imports_user (user_id, id)
);

-- 사용자가 직접 고른 열. 제목 줄이 같은 파일이면 다음부터 그대로 쓴다.
CREATE TABLE statement_column_choices (
    header_signature VARCHAR(64) NOT NULL,
    columns_json VARCHAR(1000) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (header_signature)
);

ALTER TABLE transactions ADD COLUMN statement_import_id BIGINT NULL;
ALTER TABLE transactions ADD KEY idx_transaction_statement_import (statement_import_id);

-- Hibernate가 ENUM으로 바꿔 둔 칸에는 새 값(IMPORT)이 안 들어간다. V6의 권한 칸과 같은 이유로 VARCHAR로 되돌린다.
ALTER TABLE transactions MODIFY COLUMN source VARCHAR(255) NOT NULL;
ALTER TABLE transactions MODIFY COLUMN category_source VARCHAR(32) NOT NULL DEFAULT 'MANUAL';
