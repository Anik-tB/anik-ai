-- Additions for databases made by older versions. Has to run any number of times.
CREATE TABLE IF NOT EXISTS anik_ai_vector
(
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    index_name VARCHAR(64)  NOT NULL COMMENT 'For example rag_12',
    doc_id     VARCHAR(128) NOT NULL,
    content    MEDIUMTEXT,
    metadata   TEXT,
    dimension  INT          NOT NULL,
    embedding  MEDIUMBLOB   NOT NULL COMMENT 'Normalized float32 values, big endian',
    create_dt  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_vector_doc (index_name, doc_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT = 'Built-in vector store';
