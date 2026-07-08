# RAG-Bilibili 后端服务

基于 Spring Boot 的 B 站视频字幕 RAG 问答系统后端。

## 技术栈

| 组件 | 版本 | 用途 |
|------|------|------|
| Java | 17 | 运行环境 |
| Spring Boot | 3.2.0 | 应用框架 |
| Spring AI | 1.1.2 | AI 能力集成 |
| MyBatis | 3.0.3 | ORM |
| MySQL | 8.0+ | 业务数据存储 |
| DashVector | - | 向量数据库 |
| Sa-Token | 1.44.0 | 鉴权框架 |
| Redis | 6+ | 导入幂等、限流、B 站元数据缓存 |
| Bucket4j | 8.10.1 | 限流基础能力 |

## 环境要求

- JDK 17+
- Maven 3.6+
- MySQL 8.0+
- Redis 6+（推荐；连接失败时默认启用本地降级）
- 阿里云 DashVector 账号
- 阿里云百炼 API Key
- OpenAI 兼容聊天模型 API Key

## 快速启动

### 1. 准备本地配置

复制配置模板：

```bash
cp src/main/resources/application.yml.example src/main/resources/application.yml
```

`application.yml` 已被 Git 忽略，可写入本地数据库账号密码、模型和 Redis 配置。

### 2. 配置环境变量

`.env.example` 只作为变量清单参考；如果直接用 Maven 启动，请把这些值设置到当前 shell 或 IDE 运行配置中。

```bash
# OpenAI 兼容聊天模型
OPENAI_API_KEY=your_openai_api_key
OPENAI_BASE_URL=https://your-openai-compatible-endpoint

# 阿里云百炼 API
DASHSCOPE_API_KEY=your_dashscope_api_key

# 阿里云 DashVector 向量数据库
DASHVECTOR_API_KEY=your_dashvector_api_key
DASHVECTOR_ENDPOINT=your_dashvector_endpoint
```

Redis 默认连接 `127.0.0.1:6379`，也可以通过 `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`、`REDIS_DATABASE` 覆盖。

### 3. 启动服务

```bash
mvn spring-boot:run
```

或打包后运行：

```bash
mvn clean package -DskipTests
java -jar target/rag-bilibili-server-1.0.0.jar
```

**数据库会自动创建**：连接地址带 `createDatabaseIfNotExist=true`，Flyway 自动执行迁移建表。

## 核心流程

```
视频导入：提交 BV/URL → Redis 幂等锁与限流 → 创建 IMPORTING 任务 → 后台读取字幕 → [失败则探测重试] → 清洗 → 分片 → 向量化 → 入库 → 更新 SUCCESS/FAILED

RAG 对话：用户提问 → Redis 用户限流 → 向量检索 → 构建上下文 → 调用 LLM → SSE 流式返回
```

## 当前关键行为

- `POST /api/videos` 立即返回 `ImportVideoTaskResponse`，实际导入在线程池中异步执行。
- `GET /api/videos/import-tasks/{taskId}` 用于轮询导入状态，`taskId` 当前等同于视频记录 ID。
- Redis 用于同用户同 BV 导入锁、导入/聊天限流、B 站视频元数据缓存；`rag.redis.local-fallback-enabled=true` 时，连接失败会降级到进程内锁/限流或跳过缓存。
- 单视频会话检索按 `rag.chat-retrieval.similarity-threshold` 未命中时，会保留同用户同 BV 过滤条件并以 `0.0` 阈值重试一次。

## 测试

```bash
mvn test
```

## 相关文档

- [后端启动配置](./后端启动配置文档.md)
- [字幕导入事务边界重构设计](../docs/backend/字幕导入事务边界重构设计.md)
- [字幕清洗多行窗口设计与实现说明](../docs/backend/字幕清洗多行窗口设计与实现说明.md)
