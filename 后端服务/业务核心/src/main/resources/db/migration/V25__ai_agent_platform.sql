-- Independent AI Agent Platform: model configs (DeepSeek / Qwen / OpenAI-compatible),
-- knowledge base & segments (with per-document enable toggle), skills, business-bound sessions, and monitoring logs.
CREATE TABLE IF NOT EXISTS ai_model_configs (
    id BINARY(16) NOT NULL,
    name VARCHAR(120) NOT NULL,
    provider VARCHAR(32) NOT NULL,
    model_type VARCHAR(32) NOT NULL,
    base_url VARCHAR(300) NOT NULL,
    model_name VARCHAR(120) NOT NULL,
    api_key VARCHAR(300) NULL,
    env_key_name VARCHAR(80) NULL,
    temperature DOUBLE NOT NULL DEFAULT 0.3,
    max_tokens INT NOT NULL DEFAULT 2048,
    is_default BIT(1) NOT NULL DEFAULT b'0',
    enabled BIT(1) NOT NULL DEFAULT b'1',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_ai_model_name UNIQUE (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS ai_knowledge_bases (
    id BINARY(16) NOT NULL,
    name VARCHAR(140) NOT NULL,
    description VARCHAR(500) NULL,
    chunk_size INT NOT NULL DEFAULT 360,
    chunk_overlap INT NOT NULL DEFAULT 40,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_ai_kb_name UNIQUE (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS ai_kb_documents (
    id BINARY(16) NOT NULL,
    kb_id BINARY(16) NOT NULL,
    title VARCHAR(200) NOT NULL,
    file_name VARCHAR(200) NOT NULL,
    source_type VARCHAR(32) NOT NULL,
    content LONGTEXT NOT NULL,
    segment_count INT NOT NULL DEFAULT 0,
    enabled BIT(1) NOT NULL DEFAULT b'1',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_ai_kb_doc_kb FOREIGN KEY (kb_id) REFERENCES ai_knowledge_bases(id),
    INDEX idx_ai_kb_doc_kb (kb_id, enabled)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS ai_kb_segments (
    id BINARY(16) NOT NULL,
    kb_id BINARY(16) NOT NULL,
    document_id BINARY(16) NOT NULL,
    segment_index INT NOT NULL,
    section_title VARCHAR(200) NULL,
    content TEXT NOT NULL,
    embedding_json LONGTEXT NULL,
    embedding_dim INT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_ai_kb_seg_doc FOREIGN KEY (document_id) REFERENCES ai_kb_documents(id),
    INDEX idx_ai_kb_seg_kb (kb_id, document_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS ai_skills (
    id BINARY(16) NOT NULL,
    skill_name VARCHAR(100) NOT NULL,
    display_title VARCHAR(160) NOT NULL,
    description VARCHAR(500) NOT NULL,
    content LONGTEXT NOT NULL,
    source VARCHAR(32) NOT NULL,
    enabled BIT(1) NOT NULL DEFAULT b'1',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_ai_skill_name UNIQUE (skill_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS ai_chat_sessions (
    id BINARY(16) NOT NULL,
    owner_account_id BINARY(16) NOT NULL,
    business_type VARCHAR(32) NOT NULL,
    business_id VARCHAR(64) NULL,
    business_label VARCHAR(200) NULL,
    title VARCHAR(200) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_ai_session_owner FOREIGN KEY (owner_account_id) REFERENCES accounts(id),
    INDEX idx_ai_session_owner_biz (owner_account_id, business_type, business_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS ai_chat_messages (
    id BINARY(16) NOT NULL,
    session_id BINARY(16) NOT NULL,
    role VARCHAR(24) NOT NULL,
    content LONGTEXT NOT NULL,
    retrieved_json LONGTEXT NULL,
    tool_calls_json LONGTEXT NULL,
    model_name VARCHAR(120) NULL,
    latency_ms BIGINT NOT NULL DEFAULT 0,
    prompt_tokens INT NOT NULL DEFAULT 0,
    completion_tokens INT NOT NULL DEFAULT 0,
    success BIT(1) NOT NULL DEFAULT b'1',
    error_message VARCHAR(500) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_ai_msg_session FOREIGN KEY (session_id) REFERENCES ai_chat_sessions(id),
    INDEX idx_ai_msg_session (session_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS ai_tool_invocations (
    id BINARY(16) NOT NULL,
    session_id BINARY(16) NULL,
    tool_name VARCHAR(100) NOT NULL,
    arguments_json TEXT NULL,
    result_summary TEXT NULL,
    success BIT(1) NOT NULL DEFAULT b'1',
    duration_ms BIGINT NOT NULL DEFAULT 0,
    operator_name VARCHAR(80) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_ai_tool_inv_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS ai_kb_invocations (
    id BINARY(16) NOT NULL,
    session_id BINARY(16) NULL,
    document_id BINARY(16) NOT NULL,
    document_title VARCHAR(200) NOT NULL,
    segment_index INT NOT NULL,
    score DOUBLE NOT NULL,
    snippet VARCHAR(500) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_ai_kb_inv_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
