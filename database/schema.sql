-- ============================================================
-- DataFlow Ingestion Engine — MySQL Database Setup Script
-- ============================================================
-- 100% free, local, self-hosted setup. No cloud provider or
-- paid database service (e.g. Aiven) is required.
--
-- HOW TO USE THIS FILE IN MYSQL WORKBENCH:
--   1. Install MySQL Server (Community Edition — free) and
--      MySQL Workbench (free): https://dev.mysql.com/downloads/
--   2. Open MySQL Workbench and connect to your local server
--      (Host: 127.0.0.1, Port: 3306 by default).
--   3. Go to File > Open SQL Script... and select this file
--      (database/schema.sql).
--   4. Click the lightning bolt "Execute" icon (or press Ctrl+Shift+Enter)
--      to run the entire script.
--   5. Refresh the SCHEMAS panel on the left — you should now see
--      a 'dataflow_db' schema containing 'ingestion_jobs' and
--      'job_logs' tables.
--
-- Alternatively, from the command line:
--   mysql -u root -p < database/schema.sql
--
-- This script matches the JPA entity mappings in:
--   com.dataflow.engine.model.IngestionJob
--   com.dataflow.engine.model.JobLog
-- so it is safe to use even with spring.jpa.hibernate.ddl-auto=validate.
-- (The application defaults to ddl-auto=update, so Hibernate can also
-- create/adjust this schema automatically on first run — this script
-- is provided so you can inspect, version-control, and import the
-- schema directly in MySQL Workbench without starting the app first.)
-- ============================================================

-- ------------------------------------------------------------
-- 1. Create the database (schema)
-- ------------------------------------------------------------
CREATE DATABASE IF NOT EXISTS dataflow_db
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE dataflow_db;

-- ------------------------------------------------------------
-- 2. Drop existing tables (safe re-run of this script)
--    job_logs is dropped first because it has a FK to ingestion_jobs.
-- ------------------------------------------------------------
DROP TABLE IF EXISTS job_logs;
DROP TABLE IF EXISTS ingestion_jobs;

-- ------------------------------------------------------------
-- 3. TABLE: ingestion_jobs — main job tracking table
-- ------------------------------------------------------------
CREATE TABLE ingestion_jobs (
    id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
    job_name           VARCHAR(255)  NOT NULL,
    data_type          VARCHAR(20)   NOT NULL,   -- CSV | JSON
    status             VARCHAR(20)   NOT NULL,   -- PENDING | RUNNING | COMPLETED | FAILED | CANCELLED
    client_id          VARCHAR(100),
    total_records      INT,
    processed_records  INT           DEFAULT 0,
    failed_records     INT           DEFAULT 0,
    error_message      TEXT,
    priority           INT           DEFAULT 1,
    submitted_at       DATETIME      NOT NULL,
    started_at         DATETIME,
    completed_at       DATETIME,
    last_updated_at    DATETIME,

    CONSTRAINT chk_data_type CHECK (data_type IN ('CSV', 'JSON')),
    CONSTRAINT chk_status    CHECK (status IN ('PENDING','RUNNING','COMPLETED','FAILED','CANCELLED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE INDEX idx_status       ON ingestion_jobs (status);
CREATE INDEX idx_submitted_at ON ingestion_jobs (submitted_at);
CREATE INDEX idx_client_id    ON ingestion_jobs (client_id);

-- ------------------------------------------------------------
-- 4. TABLE: job_logs — data lineage / audit trail
-- ------------------------------------------------------------
CREATE TABLE job_logs (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    job_id        BIGINT       NOT NULL,
    log_level     VARCHAR(10)  NOT NULL,  -- INFO | WARN | ERROR | DEBUG
    message       TEXT         NOT NULL,
    stage         VARCHAR(50),
    record_count  INT,
    created_at    DATETIME     NOT NULL,

    CONSTRAINT fk_job_logs_job FOREIGN KEY (job_id)
        REFERENCES ingestion_jobs (id)
        ON DELETE CASCADE,
    CONSTRAINT chk_log_level CHECK (log_level IN ('INFO','WARN','ERROR','DEBUG'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE INDEX idx_job_id_created ON job_logs (job_id, created_at);

-- ------------------------------------------------------------
-- 5. (Optional) Sample data — uncomment to seed test rows
-- ------------------------------------------------------------
-- INSERT INTO ingestion_jobs
--   (job_name, data_type, status, client_id, total_records, processed_records,
--    failed_records, priority, submitted_at, started_at, completed_at, last_updated_at)
-- VALUES
--   ('Q4-Sales-CSV-Test', 'CSV', 'COMPLETED', '127.0.0.1', 4, 3, 1, 1,
--    NOW(), NOW(), NOW(), NOW());
--
-- INSERT INTO job_logs (job_id, log_level, message, stage, record_count, created_at)
-- VALUES
--   (1, 'INFO', 'Job submitted and queued', 'LIFECYCLE', NULL, NOW()),
--   (1, 'INFO', 'Parsing complete: 4 records detected in CSV payload', 'PARSING', 4, NOW()),
--   (1, 'WARN', 'Record 4 validation failed: Price is not a valid number: bad_price', 'VALIDATION', NULL, NOW()),
--   (1, 'INFO', 'Job completed: 3/4 records processed (75.0% success)', 'LIFECYCLE', NULL, NOW());

-- ------------------------------------------------------------
-- 6. Verify
-- ------------------------------------------------------------
SHOW TABLES;
