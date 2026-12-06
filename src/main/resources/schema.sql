CREATE TABLE IF NOT EXISTS task (
    task_id VARCHAR(36) PRIMARY KEY,
    idempotency_key VARCHAR(128) NOT NULL,
    request_fingerprint VARCHAR(64),
    user_id VARCHAR(64) NOT NULL,
    caller_role VARCHAR(32) NOT NULL,
    dept_id VARCHAR(32) NOT NULL,
    scene VARCHAR(32) NOT NULL,
    raw_intent VARCHAR(2000) NOT NULL,
    fault_profile VARCHAR(32) NOT NULL,
    structured_intent CLOB,
    task_state VARCHAR(32) NOT NULL,
    failure_category VARCHAR(48),
    failure_detail VARCHAR(1000),
    risk_level VARCHAR(16),
    result_json CLOB,
    redaction_applied BOOLEAN NOT NULL DEFAULT FALSE,
    estimated_credits BIGINT NOT NULL DEFAULT 0,
    actual_credits BIGINT NOT NULL DEFAULT 0,
    confirmation_ticket VARCHAR(36),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    version INT NOT NULL DEFAULT 0,
    CONSTRAINT uk_task_idempotency UNIQUE (idempotency_key)
);

ALTER TABLE task ADD COLUMN IF NOT EXISTS request_fingerprint VARCHAR(64);

CREATE INDEX IF NOT EXISTS idx_task_state ON task (task_state);
CREATE INDEX IF NOT EXISTS idx_task_created ON task (created_at);

CREATE TABLE IF NOT EXISTS confirmation_ticket (
    ticket VARCHAR(36) PRIMARY KEY,
    task_id VARCHAR(36) NOT NULL,
    ticket_state VARCHAR(16) NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    approver_id VARCHAR(64),
    decision_at TIMESTAMP,
    callback_key VARCHAR(128),
    created_at TIMESTAMP NOT NULL,
    version INT NOT NULL DEFAULT 0,
    CONSTRAINT uk_ticket_callback UNIQUE (callback_key)
);

CREATE INDEX IF NOT EXISTS idx_ticket_task ON confirmation_ticket (task_id);

CREATE TABLE IF NOT EXISTS audit_event (
    event_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id VARCHAR(36) NOT NULL,
    seq INT NOT NULL,
    event_type VARCHAR(48) NOT NULL,
    payload CLOB,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_audit_task_seq UNIQUE (task_id, seq)
);

CREATE TABLE IF NOT EXISTS budget_account (
    account_key VARCHAR(96) PRIMARY KEY,
    balance BIGINT NOT NULL,
    reserved BIGINT NOT NULL,
    version INT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS budget_entry (
    entry_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id VARCHAR(36),
    account_key VARCHAR(96) NOT NULL,
    entry_type VARCHAR(16) NOT NULL,
    amount BIGINT NOT NULL,
    balance_after BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS metric_definition (
    metric_code VARCHAR(48) PRIMARY KEY,
    display_name VARCHAR(96) NOT NULL,
    domain_name VARCHAR(32) NOT NULL,
    default_period VARCHAR(16) NOT NULL,
    allowed_periods VARCHAR(128) NOT NULL,
    allowed_dimensions VARCHAR(256) NOT NULL,
    dimension_columns VARCHAR(512) NOT NULL,
    unit_name VARCHAR(16) NOT NULL,
    currency VARCHAR(8) NOT NULL,
    allowed_roles VARCHAR(128) NOT NULL,
    sql_template CLOB NOT NULL,
    max_rows INT NOT NULL DEFAULT 1000,
    sensitive BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS entity_directory (
    entity_name VARCHAR(64) NOT NULL,
    entity_code VARCHAR(32) NOT NULL,
    dept_id VARCHAR(32) NOT NULL,
    PRIMARY KEY (entity_name, entity_code)
);

CREATE TABLE IF NOT EXISTS redaction_policy (
    field_name VARCHAR(64) PRIMARY KEY,
    mask_type VARCHAR(16) NOT NULL,
    visible_roles VARCHAR(128) NOT NULL
);

CREATE TABLE IF NOT EXISTS fact_order (
    order_id VARCHAR(32) PRIMARY KEY,
    dept_id VARCHAR(32) NOT NULL,
    region VARCHAR(32) NOT NULL,
    biz_date DATE NOT NULL,
    amount DECIMAL(18,2) NOT NULL,
    order_status VARCHAR(16) NOT NULL,
    customer_phone VARCHAR(32),
    customer_id_no VARCHAR(32),
    customer_address VARCHAR(256)
);

CREATE INDEX IF NOT EXISTS idx_order_dept_date ON fact_order (dept_id, biz_date);

CREATE TABLE IF NOT EXISTS ops_action_log (
    log_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id VARCHAR(36) NOT NULL,
    action_code VARCHAR(64) NOT NULL,
    target_id VARCHAR(64),
    note VARCHAR(512),
    created_at TIMESTAMP NOT NULL
);
