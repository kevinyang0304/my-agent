CREATE TABLE IF NOT EXISTS user_account
(
    id                VARCHAR(32)  NOT NULL COMMENT '主键',
    username          VARCHAR(64)  NOT NULL COMMENT '登录名',
    password_hash     VARCHAR(100) NOT NULL COMMENT 'BCrypt 密码哈希',
    nickname          VARCHAR(64)           DEFAULT NULL COMMENT '昵称',
    status            VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT '状态',
    daily_token_quota INT          NOT NULL DEFAULT 200000 COMMENT '每日 token 配额',
    created_at        DATETIME(3)  NOT NULL,
    updated_at        DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_username (username)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '用户账户';

CREATE TABLE IF NOT EXISTS conversation
(
    id         VARCHAR(32)  NOT NULL COMMENT '主键',
    user_id    VARCHAR(32)  NOT NULL COMMENT '归属用户',
    title      VARCHAR(200) NOT NULL COMMENT '标题',
    model_name VARCHAR(64)  NOT NULL COMMENT '模型标识快照',
    status     VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT '状态',
    created_at DATETIME(3)  NOT NULL,
    updated_at DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_conv_user (user_id, updated_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '会话';

CREATE TABLE IF NOT EXISTS message
(
    id              VARCHAR(32) NOT NULL COMMENT '主键',
    conversation_id VARCHAR(32) NOT NULL COMMENT '归属会话',
    role            VARCHAR(16) NOT NULL COMMENT '角色',
    content         MEDIUMTEXT COMMENT '内容',
    token_count     INT         NOT NULL DEFAULT 0 COMMENT '估算 token 数',
    compressed      TINYINT     NOT NULL DEFAULT 0 COMMENT '是否已压缩',
    created_at      DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_msg_conv (conversation_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '会话消息';

CREATE TABLE IF NOT EXISTS tool_call_log
(
    id              VARCHAR(32)  NOT NULL COMMENT '主键',
    conversation_id VARCHAR(32)           DEFAULT NULL COMMENT '会话',
    message_id      VARCHAR(32)           DEFAULT NULL COMMENT '消息',
    tool_name       VARCHAR(64)  NOT NULL COMMENT '工具名',
    args_digest     VARCHAR(64)           DEFAULT NULL COMMENT '入参摘要',
    result_digest   VARCHAR(64)           DEFAULT NULL COMMENT '出参摘要',
    status          VARCHAR(16)  NOT NULL COMMENT '终态',
    error_code      VARCHAR(64)           DEFAULT NULL COMMENT '错误码',
    latency_ms      INT          NOT NULL DEFAULT 0 COMMENT '耗时毫秒',
    trace_id        VARCHAR(64)           DEFAULT NULL COMMENT '链路标识',
    created_at      DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_tcl_conv (conversation_id),
    KEY idx_tcl_created (created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '工具调用审计';

CREATE TABLE IF NOT EXISTS usage_daily
(
    id                VARCHAR(32) NOT NULL COMMENT '主键',
    user_id           VARCHAR(32) NOT NULL COMMENT '用户',
    stat_date         DATE        NOT NULL COMMENT '统计日期',
    call_count        INT         NOT NULL DEFAULT 0 COMMENT '调用次数',
    prompt_tokens     BIGINT      NOT NULL DEFAULT 0 COMMENT '输入 token',
    completion_tokens BIGINT      NOT NULL DEFAULT 0 COMMENT '输出 token',
    created_at        DATETIME(3) NOT NULL,
    updated_at        DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_usage_user_date (user_id, stat_date)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '按日用量';

CREATE TABLE IF NOT EXISTS prompt_template
(
    id         VARCHAR(32) NOT NULL COMMENT '主键',
    code       VARCHAR(64) NOT NULL COMMENT '模板编码',
    version    INT         NOT NULL COMMENT '版本号',
    content    TEXT        NOT NULL COMMENT '模板内容',
    enabled    TINYINT     NOT NULL DEFAULT 1 COMMENT '是否启用',
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_prompt_code_version (code, version)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '提示词模板';
