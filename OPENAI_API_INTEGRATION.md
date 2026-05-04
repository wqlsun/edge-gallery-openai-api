# OpenAI 兼容 HTTP API 集成

这个功能为 Edge Gallery Android 应用添加了内嵌 HTTP 服务器，将 LiteRT 推理 API 转换为 OpenAI 兼容的 REST 接口。

## 功能特性

- ✅ **POST /v1/chat/completions** - 聊天补全接口（支持流式响应）
- ✅ **GET /v1/models** - 获取可用模型列表
- ✅ **局域网访问** - 绑定 0.0.0.0:8080，局域网设备可直接调用
- ✅ **流式响应** - 支持 `stream: true` 的 SSE 流式输出
- ✅ **CORS 支持** - 允许 Web 客户端跨域访问

## 使用方法

### 1. 启动应用

应用启动时会自动在后台启动 HTTP 服务器（端口 8080）。

### 2. 查看 API 地址

在 logcat 中查看服务器地址：
```
HTTP Server started successfully
Local API URL: http://192.168.1.xxx:8080
```

### 3. 调用 API

#### 获取模型列表
```bash
curl http://<手机IP>:8080/v1/models
```

#### 非流式聊天补全
```bash
curl -X POST http://<手机IP>:8080/v1/chat/completions \
  -H "Content-Type: application/json" \
  -d '{
    "model": "gemma-2b",
    "messages": [
      {"role": "system", "content": "You are a helpful assistant."},
      {"role": "user", "content": "Hello!"}
    ],
    "stream": false
  }'
```

#### 流式聊天补全
```bash
curl -X POST http://<手机IP>:8080/v1/chat/completions \
  -H "Content-Type: application/json" \
  -d '{
    "model": "gemma-2b",
    "messages": [
      {"role": "user", "content": "Tell me a story"}
    ],
    "stream": true
  }'
```

### 4. Python 客户端示例

```python
from openai import OpenAI

client = OpenAI(
    base_url="http://<手机IP>:8080/v1",
    api_key="dummy"  # API key 不验证，但需要有
)

# 非流式调用
response = client.chat.completions.create(
    model="gemma-2b",
    messages=[
        {"role": "user", "content": "Hello!"}
    ]
)
print(response.choices[0].message.content)

# 流式调用
for chunk in client.chat.completions.create(
    model="gemma-2b",
    messages=[{"role": "user", "content": "Hello!"}],
    stream=True
):
    if chunk.choices[0].delta.content:
        print(chunk.choices[0].delta.content, end="")
```

## 技术实现

### 依赖项
- **Ktor** - 轻量级 Kotlin HTTP 服务器框架
  - ktor-server-netty: HTTP 服务器引擎
  - ktor-server-content-negotiation: JSON 序列化
  - ktor-serialization-kotlinx-json: Kotlinx JSON 支持
  - ktor-server-cors: 跨域支持

### 架构
```
Android App
  └── GalleryApplication
        └── HttpServerManager (端口 8080)
              ├── /v1/models → LlmInferenceService.getAvailableModels()
              └── /v1/chat/completions → LlmInferenceService.streamInference()
                    └── LiteRT LM Runtime
```

### 核心文件

| 文件 | 说明 |
|------|------|
| `api/HttpServerManager.kt` | Ktor HTTP 服务器管理 |
| `api/routes/OpenAiRoutes.kt` | OpenAI 兼容路由实现 |
| `api/models/OpenAiModels.kt` | 请求/响应数据类 |
| `api/service/LlmInferenceService.kt` | LLM 推理服务封装 |
| `api/ApiModule.kt` | Dagger Hilt 依赖注入模块 |

## 注意事项

1. **网络权限**: AndroidManifest.xml 已包含必要的权限:
   - `android.permission.INTERNET`
   - `android.permission.ACCESS_NETWORK_STATE`

2. **模型加载**: 首次调用 API 时会自动初始化模型，可能需要几秒钟时间

3. **局域网访问**: 确保手机和调用方在同一 WiFi 网络下

4. **端口占用**: 如果 8080 端口被占用，服务器启动会失败

5. **性能**: 推理完全在设备上进行，速度取决于设备性能和模型大小

## 故障排除

### 服务器无法启动
- 检查端口 8080 是否被其他应用占用
- 查看 logcat 中的错误日志

### 模型找不到
- 确保已在 Gallery 应用中下载模型
- 检查模型名称是否正确（使用 `/v1/models` 查看可用模型）

### 局域网无法访问
- 确保手机和调用设备在同一 WiFi 网络
- 检查防火墙设置
- 尝试使用手机热点

## 安全提示

⚠️ **注意**: 此 HTTP 服务器不提供任何身份验证，仅在受信任的局域网环境中使用。
