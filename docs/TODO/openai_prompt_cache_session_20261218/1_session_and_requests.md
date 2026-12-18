# 稳定会话标识与请求链路

旧实现缺少从聊天到 Provider 的会话传递，Responses 的缓存键还依赖易变的提示词内容。

实现以下最小功能单元：

1. 在所有最终提示词 Hook 完成后，用 `chatId` 的 SHA-256 摘要附加会话元数据；不向模型内容插入标识，不改变 `AIService.sendMessage` 的接口
2. OpenAI Chat Completions 与 Responses 的标准、通用类型自动填写 `prompt_cache_key`；显式请求参数保持原值，无会话标识的请求不生成内容摘要键
3. 使用实际发送的缓存键的 UTF-8 表单 URL 编码值设置默认 `X-Session-Id`，自定义同名请求头按大小写不敏感识别并保持原值
4. 工具续轮保留会话元数据，重试复用当前请求的历史；缓存键保存在当前请求体中，不引入 Provider 共享的可变会话状态
5. 工具定义按名称排序，保持重复请求的前缀顺序
6. OpenAI 通用 Chat Completions 请求流式 usage；日志明确记录请求头与缓存键是否一致及服务端实际缓存用量

[DONE]
