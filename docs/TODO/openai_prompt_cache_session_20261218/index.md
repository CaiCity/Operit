---
fork_repository: https://github.com/AAswordman/Operit.git
---

# OpenAI 会话缓存接入

## 原状与目标

聊天请求在 `EnhancedAIService` 中持有 `chatId`，但 Provider 收不到该会话标识。Chat Completions 没有自动缓存键，Responses 的键取决于完整 system、tools 和首条 user 内容，提示词重建或历史压缩会改变键；两条路径都没有自动设置网关使用的 `X-Session-Id`。

沿用现有聊天接口，将稳定的会话缓存标识放入请求内的 `PromptTurn.metadata`，供 OpenAI Chat Completions 和 Responses 的标准、通用类型使用。同一聊天的多轮请求、工具续轮和重试沿用标识，用户显式配置的缓存键和会话请求头保持有效。持久化缓存统计继续只采用上游 usage。

## 作用域

- `EnhancedAIService` 最终提示词生成之后附加会话元数据，避免 Hook 重建提示词丢失标识
- OpenAI 标准和通用 Provider 使用稳定缓存键，并将最终请求体的缓存键用于默认会话请求头
- 删除 Responses 的内容摘要缓存键算法，统一两条标准 OpenAI 路径
- 工具定义按名称稳定排序，避免同一组工具因枚举顺序不同改变前缀
- OpenAI 通用 Chat Completions 在流式请求中声明需要 usage，补充路由一致性与上游实际用量日志
- 补充针对会话隔离、请求参数、请求头和协议边界的回归用例，以及接入和人工验收文档

## 步骤

1. [DONE] [稳定会话标识与请求链路](1_session_and_requests.md)
2. [DONE] [核对与验收说明](2_verification.md)
3. [DONE] [未提交改动复核与修正](3_review_and_fixes.md)

当前没有创建 PR。
