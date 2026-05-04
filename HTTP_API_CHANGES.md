# Edge Gallery HTTP API 功能修改汇总

## 概述

为 Edge Gallery Android 应用添加了 OpenAI 兼容的 HTTP REST API，允许通过局域网访问设备上的 LLM 推理能力。

## 修改文件列表

### 1. 依赖配置

#### `Android/src/gradle/libs.versions.toml`
- 添加 Ktor 版本: `ktor = "2.3.12"`
- 添加 Ktor 库依赖:
  - `ktor-server-core`
  - `ktor-server-netty`
  - `ktor-server-content-negotiation`
  - `ktor-serialization-kotlinx-json`
  - `ktor-server-cors`

#### `Android/src/app/build.gradle.kts`
- 添加 Ktor 实现依赖

### 2. 核心实现文件

#### 新建: `api/ApiModule.kt`
Dagger Hilt 依赖注入模块，提供 `LlmInferenceService` 和 `HttpServerManager` 的单例实例。

#### 新建: `api/HttpServerManager.kt`
Ktor HTTP 服务器管理类：
- 使用 Netty 引擎
- 绑定到 `0.0.0.0:8080`
- 支持 CORS 跨域
- JSON 序列化

#### 新建: `api/models/OpenAiModels.kt`
OpenAI 兼容的请求/响应数据类：
- `ChatCompletionRequest` - 聊天请求
- `ChatCompletionResponse` - 聊天响应
- `ChatCompletionChunk` - 流式响应块
- `ModelsResponse` - 模型列表响应
- `ErrorResponse` - 错误响应

#### 新建: `api/routes/OpenAiRoutes.kt`
API 路由实现：
- `GET /v1/models` - 获取模型列表
- `POST /v1/chat/completions` - 聊天补全（支持流式）

#### 新建: `api/service/LlmInferenceService.kt`
LLM 推理服务封装：
- 模型初始化
- 流式推理
- 非流式推理
- 模型查找

### 3. 集成修改

#### `GalleryApplication.kt`
- 注入 `HttpServerManager`
- 应用启动时自动启动 HTTP 服务器
- 添加 `getLocalIpAddress()` 方法显示本地 IP

#### `ModelManagerViewModel.kt`
- 注入 `LlmInferenceService`
- 在任务加载完成后同步任务数据到推理服务
- 修改点:
  - 构造函数添加 `llmInferenceService` 参数
  - `loadModelAllowlist()` 中同步任务
  - `clearLoadModelAllowlistError()` 中同步任务

### 4. AndroidManifest.xml
- 已有必要权限（无需修改）:
  - `android.permission.INTERNET`
  - `android.permission.ACCESS_NETWORK_STATE`

## API 端点

### GET /v1/models
获取可用模型列表。

**响应示例:**
```json
{
  "object": "list",
  "data": [
    {
      "id": "gemma-2b",
      "object": "model",
      "created": 1715000000,
      "owned_by": "gallery"
    }
  ]
}
```

### POST /v1/chat/completions
聊天补全接口。

**请求体:**
```json
{
  "model": "gemma-2b",
  "messages": [
    {"role": "system", "content": "You are helpful."},
    {"role": "user", "content": "Hello!"}
  ],
  "stream": false
}
```

**响应示例（非流式）:**
```json
{
  "id": "chatcmpl-abc123",
  "object": "chat.completion",
  "created": 1715000000,
  "model": "gemma-2b",
  "choices": [
    {
      "index": 0,
      "message": {
        "role": "assistant",
        "content": "Hello! How can I help you today?"
      },
      "finish_reason": "stop"
    }
  ],
  "usage": {
    "prompt_tokens": 10,
    "completion_tokens": 15,
    "total_tokens": 25
  }
}
```

**流式响应（SSE）:**
```
data: {"id":"chatcmpl-abc123","object":"chat.completion.chunk","created":1715000000,"model":"gemma-2b","choices":[{"index":0,"delta":{"role":"assistant"}}]}

data: {"id":"chatcmpl-abc123","object":"chat.completion.chunk","created":1715000000,"model":"gemma-2b","choices":[{"index":0,"delta":{"content":"Hello"}}]}

data: {"id":"chatcmpl-abc123","object":"chat.completion.chunk","created":1715000000,"model":"gemma-2b","choices":[{"index":0,"delta":{"content":"!"}}]}

data: {"id":"chatcmpl-abc123","object":"chat.completion.chunk","created":1715000000,"model":"gemma-2b","choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}

data: [DONE]
```

## 使用示例

### cURL

```bash
# 获取模型列表
curl http://192.168.1.xxx:8080/v1/models

# 聊天补全
curl -X POST http://192.168.1.xxx:8080/v1/chat/completions \
  -H "Content-Type: application/json" \
  -d '{
    "model": "gemma-2b",
    "messages": [{"role": "user", "content": "Hello!"}]
  }'
```

### Python

```python
from openai import OpenAI

client = OpenAI(
    base_url="http://192.168.1.xxx:8080/v1",
    api_key="dummy"
)

response = client.chat.completions.create(
    model="gemma-2b",
    messages=[{"role": "user", "content": "Hello!"}]
)
print(response.choices[0].message.content)
```

## 测试脚本

提供了 `test_api.py` 测试脚本：

```bash
python test_api.py 192.168.1.xxx gemma-2b
```

## 注意事项

1. **安全性**: HTTP 服务器无身份验证，仅在受信任网络使用
2. **性能**: 推理在设备上进行，速度取决于设备性能
3. **模型**: 需要先在 Gallery 应用中下载模型
4. **网络**: 确保手机和调用方在同一 WiFi 网络
