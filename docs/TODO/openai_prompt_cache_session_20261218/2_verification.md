# 核对与验收说明

补充回归用例覆盖同一会话内容变化、不同会话隔离、无会话请求、显式缓存参数、显式会话请求头、工具顺序和非标准 OpenAI 协议边界。

已新增三个回归文件：

- `PromptCacheSessionTest`：会话隔离、历史压缩、元数据与工具续轮
- `OpenAiPromptCachePolicyTest`：标准与通用协议、显式配置、大小写不敏感请求头
- `OpenAiPromptCacheRequestTest`：捕获最终 HTTP 请求，核对键与请求头、Responses developer 消息、工具顺序及流式缓存用量

2026-12-18 静态走查确认主聊天入口传入 `chatId`；最终提示词 Hook 后附加元数据；工具续轮通过现有 `withContent` 与 `copy` 保留元数据；Provider 重试使用相同历史；最终请求体携带自己的缓存键，无共享可变会话字段。`git diff --check` 通过。

按项目执行准则，本次未执行编译、构建或测试命令，也未调用真实模型接口。新增用例尚未运行，真实缓存命中尚未验证。现有 CI 的 `Android JVM tests` lane 会收集 `app/src/test` 中的新用例，无需增加独立 workflow，参见 [CI 说明](../../../ci/README.md)。

接入配置与实际接口验收步骤见 [OpenAI 提示词缓存](../../doc-src/feature-protocol/openai_prompt_cache.md)。验收使用上游 usage 和路由一致性日志，不以本地 token 估算缓存作为服务端命中证据。

走查还确认 `MultiApiKeyProvider` 逐次轮询密钥；跨账号或鉴权范围使用密钥可能影响缓存复用。已在功能文档列出验收条件，保持现有密钥池策略。

本次复核的三个回归文件合计 22 个用例，已补充元数据清理、可选字段禁用、HTTP 头编码、最终思考配置、工具调用与结果配对、四种目标类型的流式事件和缺失缓存拆分。用例只补充到源码，尚未执行。方案判断、实际修正及影响边界见 [未提交改动复核与修正](3_review_and_fixes.md)。

[DONE]
