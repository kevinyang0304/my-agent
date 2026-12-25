
# my-agent

面向单机部署的**对话式智能体服务**，支持大模型自主调用工具（Function Calling），提供 SSE 流式对话、多轮记忆、用量配额与工具治理能力。可在 2~4 核 8G 的普通云主机上通过 Docker Compose 一键运行，无需 GPU。

## 功能特性

- **工具调用闭环**：模型自主决定调用哪个工具，系统执行后将结果回填，模型再生成最终答案，最多 5 步

- **工具安全管道**：参数校验、风险分级确认、幂等键校验、超时控制、结果裁剪、异步审计，共 8 道关卡

- **流式输出**：基于 SSE，逐字推送，工具调用过程对前端可见

- **多轮对话**：Redis 记忆窗口（默认 20 条），Redis 不可用时自动从数据库回填

- **身份与配额**：HMAC-SHA256 令牌鉴权、每日 token 配额、固定窗口限流（默认 30 次/分钟）

- **工具治理**：管理员可实时启停任一工具，无需重启

- **用量统计**：按日聚合调用次数与 token 消耗，支持区间查询

- **可观测性**：Actuator + Prometheus 端点、结构化日志、traceId 链路追踪

- **架构约束**：ArchUnit 强制校验分层依赖，防止架构腐化

## 技术栈

| 类别 | 选型 |
| --- | --- |
| 语言 / 运行时 | Java 21（虚拟线程） |
| 框架 | Spring Boot 3.5.6（Spring MVC，非 WebFlux） |
| 持久化 | Spring JDBC + JdbcTemplate（手写 SQL，无 ORM） |
| 数据库 | MySQL 8 + HikariCP + Flyway |
| 缓存 | Redis（记忆窗口、限流计数） |
| 模型接入 | 自研 OpenAI 兼容网关（`/chat/completions` + SSE） |
| 鉴权 | 自研 HMAC-SHA256 令牌 + BCrypt 密码校验 |
| 监控 | Micrometer + Prometheus |
| 构建 | Maven 多模块（6 模块）+ Docker 多阶段构建 |
| 测试 | JUnit 5 + Mockito + ArchUnit |

> 未使用 Lombok，所有数据载体为 Java `record`。

> 模型层通过 `ModelGateway` 端口隔离，可替换为任意 OpenAI 兼容服务（通义千问、DeepSeek 等）。

## 系统架构

采用**模块化单体 + 六边形架构（端口-适配器）**，拒绝微服务化。

```
agent-common          通用能力：错误码、统一响应、JSON、脱敏、token 估算
      ↑
agent-domain          领域模型 + 仓储接口（零框架依赖）
      ↑
agent-core            用例、工具体系、Agent 循环、编排逻辑
      ↑                    ↑
agent-api          agent-infrastructure
HTTP/SSE 接口层     MySQL / Redis / 模型网关 / 加密 实现
      ↑                    ↑
      └──── agent-bootstrap ────┘
              启动装配 + 打包

```

依赖方向由 `ArchitectureTest` 强制校验：`domain` 不依赖 Spring，`core` 不依赖 `infrastructure`。

### 一次对话的调用链

```mermaid
sequenceDiagram
    participant C as 客户端
    participant F as AuthFilter
    participant CT as ChatController
    participant S as ChatApplicationService
    participant A as AgentLoop
    participant M as ModelGateway
    participant T as ToolExecutor

    C->>F: POST /api/chat/stream (Bearer Token)
    F->>CT: 注入 userId
    CT-->>C: 立即返回 SseEmitter
    CT->>S: 异步线程执行 stream()
    S->>S: 限流 → 配额 → 会话解析 → 落库 → 载入记忆
    S->>A: run(request)
    loop 最多 5 步，总超时 60s
        A->>M: chat/completions (stream)
        M-->>A: 文本增量 / tool_calls
        A-->>C: event: text
        alt 模型请求调用工具
            A-->>C: event: tool_start
            A->>T: execute(toolCall)
            T->>T: 8 步安全管道
            T-->>A: ToolResult
            A-->>C: event: tool_end
            A->>M: 回填工具结果，继续下一轮
        end
    end
    S->>S: 助手消息落库 + 用量结算
    S-->>C: event: done

```

## 快速开始

### 前置要求

- Docker 20.10+ 与 Docker Compose v2

- 一个 OpenAI 兼容的模型服务（API Key）

### 方式一：Docker Compose（推荐）

```bash

# 1. 准备配置
cp .env.example .env

# 2. 生成密钥（复制输出填入 .env）
openssl rand -hex 32     # TOKEN_SECRET
openssl rand -hex 16     # DB_PASSWORD / DB_ROOT_PASSWORD / REDIS_PASSWORD / ADMIN_PASSWORD

# 3. 编辑 .env，填写 6 项必填配置
vim .env

# 4. 启动
docker compose up -d --build

# 5. 等待就绪
docker compose ps
curl http://127.0.0.1/actuator/health

```

> 首次启动会预建 6 张表并创建管理员账号。管理员密码**仅在首次启动生效**，之后修改环境变量不会同步。

### 方式二：本地 JVM（便于断点调试）

```bash

# 依赖：本机已有 MySQL 8 与 Redis（可用容器映射 3306 / 6379）
mvn -B -DskipTests package

MODEL_API_KEY=your-key \
MODEL_NAME=your-model \
java -jar agent-bootstrap/target/agent-bootstrap-1.0.0-SNAPSHOT.jar

```

或用 IDE 直接运行 `com.myagent.bootstrap.AgentApplication`，在运行配置中添加环境变量。
默认连接 `localhost:3306/my_agent`（账号 `agent/agent_pass`）与 `localhost:6379`。

### 服务拓扑

| 容器 | 端口 | 说明 |
| --- | --- | --- |
| nginx | 80（对外） | 反向代理，含 SSE 专项配置 |
| app | 8080（仅内网） | Spring Boot 应用 |
| mysql | 3306（仅内网） | 数据存储，数据落在 `./data/mysql` |
| redis | 6379（仅内网） | 记忆与限流，数据落在 `./data/redis` |

## 配置说明

所有配置通过环境变量注入，模板见 [`.env.example`](.env.example)。

### 必填项

| 变量 | 说明 | 生成方式 |
| --- | --- | --- |
| `MODEL_BASE_URL` | OpenAI 兼容服务地址，需能从服务器直连 | — |
| `MODEL_API_KEY` | 模型服务密钥，**留空会导致启动失败**（刻意的启动自检） | — |
| `MODEL_NAME` | 模型名称，必须与服务商支持的名称完全一致 | — |
| `TOKEN_SECRET` | 令牌签名密钥，泄露等于鉴权失效 | `openssl rand -hex 32` |
| `ADMIN_PASSWORD` | 管理员初始密码，仅首次启动生效 | `openssl rand -hex 16` |
| `DB_PASSWORD` | 应用数据库密码 | `openssl rand -hex 16` |
| `DB_ROOT_PASSWORD` | MySQL root 密码 | `openssl rand -hex 16` |
| `REDIS_PASSWORD` | Redis 密码 | `openssl rand -hex 16` |

### 可选项

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `MODEL_TEMPERATURE` | `0.7` | 采样温度 |
| `MODEL_MAX_TOKENS` | `2048` | 单次回复最大 token 数 |
| `ADMIN_USERNAMES` | `admin` | 管理员账号列表，逗号分隔 |
| `ALLOWED_ORIGINS` | `*` | CORS 允许来源，生产环境应改为具体域名 |
| `DB_POOL_SIZE` | `10` | 数据库连接池大小 |
| `SERVER_PORT` | `8080` | 应用监听端口 |

### Agent 行为参数

配置在 `application.yml` 的 `app.agent` 段，修改后需重新构建镜像。

| 参数 | 默认值 | 含义 |
| --- | --- | --- |
| `max-steps` | 5 | 单次对话最大推理步数 |
| `max-parallel-tools` | 3 | 单轮最多执行的工具数 |
| `total-timeout-ms` | 60000 | 整轮对话总超时 |
| `tool-result-token-budget` | 1500 | 单个工具结果最大 token，超出截断 |
| `history-window` | 20 | 记忆中保留的历史消息条数 |
| `user-request-limit-per-minute` | 30 | 单用户每分钟请求上限 |
| `max-user-input-chars` | 4000 | 用户单条输入最大字符数 |

## API 接口

### 认证方式

除登录与健康检查外，所有接口需携带：

```
Authorization: Bearer <token>

```

令牌有效期默认 12 小时（`TOKEN_TTL_MINUTES`，默认 720）。

### 统一响应格式

```json
{
  "code": "OK",
  "message": "success",
  "data": { }
}

```

失败时 `code` 为错误码，HTTP 状态码同步映射：

| 错误码 | HTTP | 含义 |
| --- | --- | --- |
| `INVALID_PARAM` | 400 | 参数校验失败 |
| `UNAUTHORIZED` | 401 | 未登录或令牌无效 |
| `FORBIDDEN` | 403 | 无权限（如非管理员访问管理接口） |
| `NOT_FOUND` | 404 | 资源不存在 |
| `CONFLICT` | 409 | 资源冲突 |
| `RATE_LIMITED` | 429 | 请求过于频繁 |
| `QUOTA_EXCEEDED` | 429 | 今日 token 配额已用尽 |
| `MODEL_ERROR` | 502 | 模型服务异常 |
| `INTERNAL_ERROR` | 500 | 服务内部错误 |

> SSE 接口不使用上述包装，事件体单独定义。

### 接口清单

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/auth/login` | 公开 | 登录换取令牌 |
| POST | `/api/chat/stream` | 登录 | 流式对话（SSE） |
| GET | `/api/conversations` | 登录 | 会话列表（分页） |
| POST | `/api/conversations` | 登录 | 新建会话 |
| GET | `/api/conversations/{id}/messages` | 登录 | 会话消息（分页） |
| POST | `/api/conversations/{id}/archive` | 登录 | 归档会话 |
| GET | `/api/usage/summary` | 登录 | 用量统计 |
| GET | `/api/admin/tools` | 管理员 | 工具列表 |
| PUT | `/api/admin/tools/{toolName}` | 管理员 | 启停工具 |

分页参数：`page`（从 1 开始）、`size`（1~100）。

### 登录

```bash
curl -X POST http://127.0.0.1/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"你的ADMIN_PASSWORD"}'

```

### 流式对话

```bash
curl -N -X POST http://127.0.0.1/api/chat/stream \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"content":"现在几点了？"}'

```

请求体：

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `content` | 是 | 用户输入 |
| `conversationId` | 否 | 不传则自动新建会话 |

`-N` 参数必须加，否则 curl 会缓冲输出，看不到流式效果。

### SSE 事件协议

响应头 `Content-Type: text/event-stream`，共 5 种事件：

| 事件 | 载荷 | 时机 |
| --- | --- | --- |
| `text` | `{"delta":"增量文本"}` | 模型逐字输出 |
| `tool_start` | `{"callId","tool"}` | 开始执行工具 |
| `tool_end` | `{"callId","tool","success","errorCode","latencyMs"}` | 工具执行结束 |
| `done` | `{"conversationId","messageId","promptTokens","completionTokens"}` | 本轮结束 |
| `error` | `{"code","message"}` | 发生异常 |

正常对话的事件顺序：

```
event:text        {"delta":"现在"}
event:text        {"delta":"是"}
event:tool_start  {"callId":"call_1","tool":"get_current_time"}
event:tool_end    {"callId":"call_1","tool":"get_current_time","success":true,"latencyMs":11}
event:text        {"delta":"2026"}
...
event:done        {"conversationId":"...","messageId":"...","promptTokens":2257,"completionTokens":96}

```

前端读取示例：

```javascript
const resp = await fetch('/api/chat/stream', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json', 'Authorization': `Bearer ${token}` },
  body: JSON.stringify({ content: '现在几点' })
});
const reader = resp.body.getReader();
const decoder = new TextDecoder();
while (true) {
  const { done, value } = await reader.read();
  if (done) break;
  processChunk(decoder.decode(value));   // 按 "event:" / "data:" 行解析
}

```

## 内置工具

| 工具名 | 风险等级 | 说明 |
| --- | --- | --- |
| `get_current_time` | L0 只读 | 获取当前真实时间，支持指定时区 |
| `calculate_expression` | L0 只读 | 精确数学计算，支持 `+ - * / % ^` 与括号 |
| `get_current_user_profile` | L1 只读 | 查询当前用户昵称、状态、配额与今日用量 |
| `get_usage_summary` | L1 只读 | 查询用量统计，支持 today/week/month |
| `search_conversation_history` | L1 只读 | 按关键词检索本人历史消息，最多 20 条 |

风险等级定义（`ToolRiskLevel`）：

- **L0 / L1**：只读，可直接执行

- **L2 / L3**：写操作，调用时必须带 `confirmed=true`，且非天然幂等的工具还需提供幂等键

### 工具执行管道

所有工具调用都经过 `ToolExecutor` 的固定 8 步，顺序不可调换：

```

1. 查找工具       → TOOL_NOT_FOUND

2. 启用校验       → TOOL_DISABLED

3. 参数 Schema 校验 → INVALID_ARGUMENT

4. 风险确认       → CONFIRM_REQUIRED

5. 幂等键校验     → IDEMPOTENCY_KEY_REQUIRED

6. 超时执行       → TIMEOUT

7. 结果 token 裁剪

8. 异步审计落库

```

## 项目结构

```
my-agent/
├── agent-common/          通用能力：ErrorCode、ApiResponse、JsonUtils、TextUtils、TokenEstimator
├── agent-domain/          领域模型（record）、枚举、仓储接口
│   ├── model/             UserAccount、Conversation、Message、ToolCallLog、UsageDaily
│   └── repository/        5 个仓储接口
├── agent-core/            核心业务
│   ├── port/in|out/       用例接口与外部能力端口
│   ├── tool/spi/          工具 SPI：Tool、ToolDescriptor、ToolContext、ToolResult
│   ├── tool/registry/     工具注册表（支持运行时启停）
│   ├── tool/executor/     ToolExecutor、SchemaValidator
│   ├── tool/builtin/      5 个内置工具
│   ├── orchestration/     AgentLoop、MemoryManager、PromptAssembler、Guardrail
│   └── service/           4 个用例实现
├── agent-infrastructure/  适配器实现
│   ├── persistence/       6 个 JdbcTemplate 仓储
│   ├── cache/             Redis 记忆与限流
│   ├── model/             OpenAI 兼容网关
│   ├── security/          HMAC 令牌服务
│   └── observability/     异步审计
├── agent-api/             HTTP 层
│   ├── controller/        7 个 Controller
│   ├── filter/            TraceIdFilter、AuthFilter
│   ├── dto/               请求与响应对象
│   └── advice/            全局异常处理
├── agent-bootstrap/       可运行模块
│   └── src/main/resources/
│       ├── application.yml
│       └── db/migration/  V1 建表、V2 初始化提示词
├── frontend-test/         接口测试台（纯静态，零构建），由 nginx 同源托管
│   ├── index.html         页面骨架
│   ├── api.js             接口封装 + SSE 解析
│   ├── app.js             状态与渲染
│   └── style.css          样式
├── deploy/
│   ├── nginx/nginx.conf   反代配置（含 SSE 专项与静态托管）
│   └── maven/settings.xml 构建期阿里云 Maven 镜像
├── Dockerfile             两阶段构建，运行阶段非 root
├── docker-compose.yml     四容器编排
└── .env.example           环境变量模板

```

## 开发指南

### 新增一个工具

1. 在 `agent-core/.../tool/builtin/` 下实现 `Tool` 接口

2. 声明 `ToolDescriptor`：名称需匹配 `^[a-z][a-z0-9_]{2,31}$`，描述要写清"何时调用/何时不要调用"

3. 标注 `@AgentTool`（已含 `@Component`，会被自动注册）

4. 实现 `execute(ToolContext, Map<String,Object>)`，返回 `ToolResult`

参考 [CurrentTimeTool.java](agent-core/src/main/java/com/myagent/core/tool/builtin/CurrentTimeTool.java)。

注意 `SchemaValidator` 只支持 JSON Schema 子集：`required`、`properties`、`additionalProperties`、`type`、`enum`、`minimum`、`maximum`、`minLength`、`maxLength`、`minItems`、`maxItems`。不支持 `$ref`、`oneOf`、`anyOf`。

### 构建

```bash
mvn -B clean package                              # 全部模块
mvn -B -pl agent-core -am -DskipTests compile     # 只编译某个模块
docker compose build                              # 构建镜像

```

产物：`agent-bootstrap/target/agent-bootstrap-1.0.0-SNAPSHOT.jar`（可执行 fat jar）。

### 测试

```bash
mvn test                                          # 全部
mvn -pl agent-core test                           # 单模块
mvn -pl agent-core -Dtest=ToolExecutorTest test   # 单类

```

现有测试覆盖工具执行管道、Agent 循环、参数校验、表达式解析、架构约束、配置绑定与通用工具方法。

## 部署

### 本地

见上文「快速开始」。

### 云服务器

```bash
git clone <仓库地址> /opt/my-agent && cd /opt/my-agent
cp .env.example .env && vim .env

# 必做：预建数据目录并修正属主，否则 MySQL 容器会因权限不足反复重启
mkdir -p data/mysql data/redis
sudo chown -R 999:999 data/mysql data/redis

docker compose up -d --build
docker compose ps
curl http://127.0.0.1/actuator/health

```

安全组只需放行 `22`（限制来源 IP）与 `80`，**不要放行 3306 / 6379**。

### 更新

```bash
git pull && docker compose up -d --build app

```

仅重建应用容器，MySQL 与 Redis 不受影响。

### 回滚

```bash
git fetch --tags && git checkout v1.0.0 && docker compose up -d --build

```

## 接口测试台（frontend-test）

一个纯静态页面，用于人工验证后端全部接口与 SSE 流式行为。**零构建、零 npm、零 CDN 依赖**，定位是测试工具，不是生产前端。

### 面板与覆盖范围

| 面板 | 覆盖接口 | 用于验证 |
| --- | --- | --- |
| 登录 | `POST /api/auth/login` | 令牌获取、admin 标识、失败提示 |
| 对话 | `POST /api/chat/stream` | 流式增量、工具调用卡片、token 用量、单轮耗时 |
| 会话 | `GET/POST /api/conversations`、`GET .../messages`、`POST .../archive` | 多轮记忆、历史消息回读 |
| 用量 | `GET /api/usage/summary` | 按日聚合明细 |
| 工具治理 | `GET /api/admin/tools`、`PUT /api/admin/tools/{name}` | 运行时启停是否即时生效 |
| 原始事件 | — | 打印每个 SSE 事件的原始 JSON 与相对毫秒，用于区分"后端没发"与"前端没渲染" |

### 目录

```
frontend-test/
├── index.html   页面骨架：顶栏登录、左侧会话列表、四个功能面板
├── api.js       接口封装 + SSE 解析器（唯一访问后端的出口）
├── app.js       状态管理与 DOM 渲染
└── style.css    样式
```

### 访问

页面由 nginx 同源托管，与 `/api/` 同域，因此不触发跨域预检，无需配置 `ALLOWED_ORIGINS`。

```
http://<主机地址>/
```

用 `.env` 中的 `ADMIN_PASSWORD` 登录，按对话框里的提示测三类场景：

1. 「现在几点了」→ 触发 `get_current_time`，工具卡片应由「执行中…」变为「成功」
2. 「1234*5678 等于多少」→ 触发 `calculate_expression`
3. 「我今天用了多少 token」→ 触发 `get_usage_summary`

若对话框没有反应，先切到「原始事件」：有事件滚动说明是渲染问题，完全没有事件说明问题在 nginx 或后端。

### 部署

静态目录以只读 bind mount 挂进 nginx：

```yaml
# docker-compose.yml
  nginx:
    volumes:
      - ./frontend-test:/usr/share/nginx/html:ro
```

nginx 侧对应配置：

```nginx
location / {
    root /usr/share/nginx/html;
    index index.html;
    try_files $uri $uri/ /index.html;
}
```

首次部署因 volume 变化需重建容器：

```bash
docker compose up -d nginx
```

之后修改前端**只需 `git pull`**，bind mount 立即生效，不必重启容器，浏览器强刷即可。

### 为什么不用 EventSource

浏览器原生 `EventSource` 只支持 GET 且无法携带自定义请求头，而后端接口是 `POST /api/chat/stream` 且需要 `Authorization: Bearer`。因此 `api.js` 用 `fetch` + `ReadableStream` 手工解析 SSE，有三处易错点：

- `decoder.decode(value, { stream: true })`：不加 `stream: true` 会把多字节中文截断成乱码
- `buffer.split('\n\n')` 后必须 `pop()` 出残片，否则跨 chunk 的事件会丢失
- 收到 `done` 或 `error` 后主动 `reader.cancel()`，避免用户关闭页面时连接悬挂

### 安全提醒

「工具治理」面板可实时禁用任一工具，直接影响线上对话能力。测试台暴露公网时建议加来源限制：

```nginx
location / {
    allow 你的出口IP;
    deny all;
    # 其余配置保持不变
}
```

同时注意 nginx 已启用 `limit_req zone=api_limit rate=10r/s`，快速连点可能收到 503，属于预期的 IP 限流。

## 常见问题

**启动失败，日志提示 model api key 为空**

`MODEL_API_KEY` 未配置。这是刻意的启动自检，避免带着空 Key 上线后每次对话都失败。

**能登录但对话报 500 / 服务异常**

按此顺序排查：

1. `docker compose logs --tail=200 app | grep -iE "error|exception"`

2. 若日志出现 `NOAUTH` / `Unable to connect to Redis`：`REDIS_PASSWORD` 与容器实际密码不一致

3. 若出现 `模型服务返回状态 400`：`MODEL_NAME` 与服务商支持的名称不一致

4. 若日志突然中断且无异常栈：容器被 OOM Killer 杀，检查 `docker inspect <容器> --format '{{.State.OOMKilled}}'`

**修改 `.env` 后配置未生效**

`docker compose restart` 不会重新读取 `.env`，必须 `docker compose up -d`（配置变化会触发容器重建）。

**对话卡住不输出，或一次性吐出全部内容**

Nginx 的 SSE 配置被覆盖。需保证 `proxy_buffering off`、`proxy_read_timeout` 足够长、`X-Accel-Buffering no`，见 `deploy/nginx/nginx.conf`。

**MySQL 容器反复重启，日志报 `Permission denied`**

Linux 上空目录由 Docker 以 root 创建，而容器内 MySQL 以 uid 999 运行。执行