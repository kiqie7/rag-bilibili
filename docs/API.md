# API 接口文档

## 基础约定

- 后端地址：`http://localhost:8080`
- 前端 API 前缀：`/api`
- 认证方式：`Authorization: Bearer <token>`
- 响应格式：`{ "code": 200, "message": "success", "data": {} }`

## 错误码

| code | 含义 |
|------|------|
| 200 | 成功 |
| 400 | 参数错误 |
| 500 | 系统错误 |
| 1001 | 用户不存在 |
| 1002 | 用户已存在 |
| 1003 | 密码错误 |
| 1004 | 未登录 |
| 1005 | 注册已关闭 |
| 1006 | 操作过于频繁 |
| 2001 | 视频不存在 |
| 2002 | 视频已存在 |
| 2003 | 视频导入失败 |
| 2004 | 视频无字幕 |
| 2005 | BV 号解析失败 |
| 3001 | 会话不存在 |
| 3002 | 会话类型错误 |
| 4001 | 向量删除失败 |
| 4002 | 向量写入失败 |

---

## 认证接口

### 注册

```
POST /api/auth/register
```

请求体：
```json
{
  "username": "test_user",
  "password": "test123"
}
```

响应 data：`UserResponse`

### 登录

```
POST /api/auth/login
```

请求体：
```json
{
  "username": "test_user",
  "password": "test123"
}
```

响应 data：`UserResponse`（包含 `token`）

### 登出

```
POST /api/auth/logout
```

需要登录。响应 data：`null`

### 获取当前用户

```
GET /api/auth/current
```

需要登录。响应 data：`UserResponse`

---

## 视频接口

### 导入视频

```
POST /api/videos
```

需要登录。

请求体：
```json
{
  "bvidOrUrl": "BV1DCfsBKExV",
  "sessdata": "xxx",
  "biliJct": "xxx",
  "buvid3": "xxx"
}
```

提交导入任务后立即返回，响应 data：`ImportVideoTaskResponse`。

响应示例：
```json
{
  "taskId": 1,
  "videoId": 1,
  "bvid": "BV1DCfsBKExV",
  "status": "IMPORTING",
  "failReason": null,
  "createTime": "2026-05-12 10:00:00",
  "video": {
    "id": 1,
    "bvid": "BV1DCfsBKExV",
    "title": "导入任务 BV1DCfsBKExV",
    "description": null,
    "chunkCount": 0,
    "importTime": "2026-05-12 10:00:00",
    "status": "IMPORTING",
    "failReason": null
  }
}
```

后端会立即创建导入任务，并在线程池中异步执行字幕读取、清洗、向量写入和落库。`taskId` 当前等同于后台创建的视频记录 ID，可用于轮询导入状态。

同一登录用户对同一 BV 重复提交导入时，后端使用 Redis 导入锁做幂等控制：如果已有导入任务或视频记录，返回当前 `ImportVideoTaskResponse`，不会重复解析、向量化或入库。视频导入属于高成本接口，短时间频繁请求可能返回 `1006`。

如果 Redis 连接异常且 `rag.redis.local-fallback-enabled=true`，后端会退回进程内导入锁和限流；该降级只保证当前应用实例内有效，多实例部署时仍应保证 Redis 可用。

兼容性影响：旧调用方如果依赖 `POST /api/videos` 返回 `VideoResponse` 或返回时导入已经完成，需要改为读取 `taskId` 并轮询任务状态。

### 获取导入任务状态

```
GET /api/videos/import-tasks/{taskId}
```

需要登录。`taskId` 为导入请求返回的任务 ID。

响应 data：`ImportVideoTaskResponse`

状态流转：

- 成功后可通过 `GET /api/videos` 或 `GET /api/videos/{id}` 看到 `status = "SUCCESS"`、真实标题、简介和分片数。
- 失败后状态变为 `FAILED`，`failReason` 写入失败原因。

### 获取视频列表

```
GET /api/videos
```

需要登录。响应 data：`VideoResponse[]`

### 获取视频详情

```
GET /api/videos/{id}
```

需要登录。响应 data：`VideoResponse`

### 删除视频

```
DELETE /api/videos/{id}
```

需要登录。响应 data：`null`

---

## 会话接口

### 创建会话

```
POST /api/sessions
```

需要登录。

请求体：
```json
{
  "sessionType": "SINGLE_VIDEO",
  "videoId": 1
}
```

- `sessionType`：`SINGLE_VIDEO` 或 `ALL_VIDEOS`
- `SINGLE_VIDEO` 时 `videoId` 必填
- `ALL_VIDEOS` 时 `videoId` 可不传

响应 data：`SessionResponse`

### 获取会话列表

```
GET /api/sessions
```

需要登录。响应 data：`SessionResponse[]`

### 获取会话详情

```
GET /api/sessions/{id}
```

需要登录。响应 data：`SessionResponse`

### 删除会话

```
DELETE /api/sessions/{id}
```

需要登录。响应 data：`null`

---

## 消息接口

### 获取消息列表

```
GET /api/sessions/{sessionId}/messages
```

需要登录。响应 data：`MessageResponse[]`

### 发送消息（流式）

```
POST /api/sessions/{sessionId}/messages/stream
```

需要登录。

请求体：
```json
{
  "content": "这个视频讲了什么？"
}
```

响应类型：`text/event-stream`

AI 问答属于高成本接口，后端按登录用户维度做 Redis 限流，短时间频繁请求可能返回 `1006`。

单视频会话检索时，后端先按 `rag.chat-retrieval.similarity-threshold` 检索；如果结果为空且阈值大于 `0`，会保留当前用户和目标 BV 过滤条件，并以 `0.0` 阈值重试一次。

#### SSE 事件

**开始事件**
```
event: start
data: {"type":"start","userMessageId":1}
```

**内容增量**
```
event: content
data: {"type":"content","delta":"这个视频"}
```

**结束事件**
```
event: end
data: {"type":"end","assistantMessageId":2,"fullContent":"完整回答"}
```

**错误事件**
```
event: error
data: {"type":"error","message":"错误信息"}
```

---

## 数据结构

### UserResponse

```json
{
  "id": 1,
  "username": "test_user",
  "createTime": "2026-05-12 10:00:00",
  "token": "satoken-value"
}
```

`token` 只在登录响应中一定存在。

### VideoResponse

```json
{
  "id": 1,
  "bvid": "BV1DCfsBKExV",
  "title": "视频标题",
  "description": "视频简介",
  "chunkCount": 48,
  "importTime": "2026-05-12 10:00:00",
  "status": "SUCCESS",
  "failReason": null
}
```

`status`：`IMPORTING` / `SUCCESS` / `FAILED`

### ImportVideoTaskResponse

```json
{
  "taskId": 1,
  "videoId": 1,
  "bvid": "BV1DCfsBKExV",
  "status": "IMPORTING",
  "failReason": null,
  "createTime": "2026-05-12 10:00:00",
  "video": {
    "id": 1,
    "bvid": "BV1DCfsBKExV",
    "title": "视频标题",
    "description": "视频简介",
    "chunkCount": 48,
    "importTime": "2026-05-12 10:00:00",
    "status": "SUCCESS",
    "failReason": null
  }
}
```

`taskId` 当前等同于 `videoId`。前端轮询时以 `status` 判断任务是否结束：`IMPORTING` 继续轮询，`SUCCESS` 跳转视频列表，`FAILED` 展示 `failReason`。

### SessionResponse

```json
{
  "id": 1,
  "sessionType": "SINGLE_VIDEO",
  "videoId": 1,
  "videoTitle": "视频标题",
  "createTime": "2026-05-12 10:00:00"
}
```

`sessionType`：`SINGLE_VIDEO` / `ALL_VIDEOS`

### MessageResponse

```json
{
  "id": 1,
  "role": "USER",
  "content": "这个视频讲了什么？",
  "createTime": "2026-05-12 10:00:00"
}
```

`role`：`USER` / `ASSISTANT`
