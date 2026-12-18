# OpenAI 提示词缓存与会话路由

## 请求流程

`EnhancedAIService` 完成历史拼装、提示词 Hook 和当前消息合并后，使用聊天已有的 `chatId` 生成 SHA-256 摘要，将 `operit_chat_` 加摘要前 48 位放入首条 `PromptTurn.metadata`。该标识只用于本次请求，不插入模型可见的提示词。

OpenAI Chat Completions 与 Responses 的标准类型和通用类型自动将标识写入请求体的 `prompt_cache_key`，再以最终请求体中的键设置 `X-Session-Id`。这为支持该请求头的网关提供稳定的会话路由标识，my-api 部署是否采用此标识由服务端路由策略决定。`X-Session-Id` 是网关会话标识，OpenAI 提示词缓存本身不要求这个请求头。自动会话头采用 UTF-8 表单 URL 编码，避免自定义键中的中文、换行或首尾空格被 HTTP 头拒绝或裁剪；自动生成的 `operit_chat_` 摘要键编码后保持原值，JSON 中的自定义键也保持原值。

同一聊天追加问题、进行工具调用、重建历史、压缩历史或重试时，标识保持一致。不同聊天使用不同标识。标识随当前请求体传递，不放入 Provider 的共享可变字段。附加标识时会清理历史中继承的会话路由元数据，使其只存在于当前首条消息；无聊天 ID 时清理旧标识。翻译、标题生成和连接检查等独立调用不自动生成会话键。

Responses 继续把 system 消息转换为 `input` 开头的 developer 消息，固定规则属于可缓存的请求前缀。工具定义按名称排序，避免同一组工具因枚举顺序变化影响前缀。

## 配置与适用范围

支持以下模型提供商类型，无需另开缓存开关：

- `OPENAI` 和 `OPENAI_GENERIC`，请求 Chat Completions
- `OPENAI_RESPONSES` 和 `OPENAI_RESPONSES_GENERIC`，请求 Responses

接入 my-api 时，选择与其入口协议一致的类型，填写 API 地址、模型名称和 API Key。Chat Completions 的标准类型和通用类型会请求 `stream_options.include_usage = true`，以便接收流式响应末尾的用量。服务端需要支持上述 OpenAI 请求字段；声明为通用类型本身不代表目标服务具备缓存能力。

项目的多 API Key 模式会逐次轮询可用密钥。同一聊天即使使用稳定缓存键，跨账号、组织或网关鉴权范围切换密钥仍可能影响缓存复用。验收 my-api 时，使用同一个网关 Key，并核对网关的上游账号路由；本次保持现有密钥池策略。

自定义参数里已经启用的 `prompt_cache_key` 保持原值。自定义请求头里的 `X-Session-Id` 也保持原值，按大小写不敏感识别。若此前按示例写入了固定的 `conv_123`，移除该手动值即可使用每个聊天自动生成的标识。显式保留固定值会让这些请求继续共用相同的路由标识。

目标服务不支持这些可选字段时，可添加同名自定义参数 `prompt_cache_key` 或 `stream_options` 并将其设为禁用，对应字段便不会自动添加。禁用自动缓存键不会删除手动配置的会话请求头。思考配置的 JSON 动作仍按现有顺序执行，最终会话头取实际发送的缓存键。

Codex OAuth、各厂商独立协议和本地模型类型不属于本次自动注入范围。本次没有更换 `AIService.sendMessage` 接口，也没有增加缓存时长配置。

## 缓存命中的条件

缓存由上游模型服务保存和复用。稳定键用于会话分组和路由，不替代内容前缀匹配，也不保证命中。

OpenAI 当前文档说明，GPT-5.6 及以后由服务端自动处理缓存路由，不需要设置 `prompt_cache_key`。本项目仍为网关会话关联提供稳定标识，不能将它解释为这些模型额外的缓存收益开关。

- 固定规则、工具描述、资料放在前面，持续追加的对话内容放在后面
- 相同模型的可缓存前缀必须保持一致，包含文本、工具定义及其顺序、相关请求设置和多模态输入
- 前缀需要达到模型要求的最小长度，GPT-5.6 及以后当前为 1,024 个可见输入 tokens，更早模型按模型与请求配置判断
- 请求间隔、缓存有效期及网关是否继续路由到拥有该缓存的上游账号也会影响命中

历史压缩或系统规则、工具集合变化后，路由键仍保持稳定，但变化处之后的内容需要重新建立缓存。缓存复用降低可缓存输入的处理开销和对应费用；请求仍携带所需上下文，输入 token 总数不必减少。

GPT-6.2 及以后，Responses 顶层 `instructions` 属于每次请求的指导内容，不在可缓存断点之前；希望复用的规则应保留在 `input` 开头的 developer 消息中。本项目沿用这种形式。

本次没有自动添加 `prompt_cache_retention` 或 `prompt_cache_options`。my-api 是否转发这些字段取决于其当前服务端策略；仅设置客户端字段不能替代上游支持。官方细节见 [OpenAI Prompt caching](https://developers.openai.com/api/docs/guides/prompt-caching)。

## 真实接口验收

1. 在同一聊天中使用满足模型长度要求的固定规则或资料发送首轮请求，再追加一个简短问题；保持模型和工具设置一致
2. 从请求体日志确认两次请求的 `prompt_cache_key` 一致；请求头值在导出日志中会隐藏，使用 `OpenAI缓存路由: sessionMatchesCacheKey=true` 确认 `X-Session-Id` 与键的编码值一致。手动配置了不同的会话头时此值为 false，新建聊天后应使用不同的自动缓存键
3. 检查响应中的 `usage.prompt_tokens_details.cached_tokens`，Responses 对应 `usage.input_tokens_details.cached_tokens`；大于零才是服务端报告的缓存读取
4. 导出日志检索 `OpenAI上游实际用量`，核对 `input`、`cached`、`uncached` 和 `output`；统计页数据应与服务端 usage 对应。`null` 表示上游没有提供对应数据，只有明确上报的 0 才表示该分量为零

`TokenCacheManager` 的公共前缀缓存用于减少本地 token 估算的重复计算，不会替服务端创建提示词缓存。请求发送前的估算和本地“使用token缓存”日志不能作为上游命中证据。持久化统计继续使用 Provider 实际上报的 usage。

缓存读取量仍为零时，按请求内容是否保持前缀一致、模型最小长度、缓存有效期和 my-api 上游账号路由逐项检查。客户端不修改 usage 来模拟命中。

## 回归覆盖

新增 `PromptCacheSessionTest`、`OpenAiPromptCachePolicyTest` 与 `OpenAiPromptCacheRequestTest`，覆盖会话稳定与隔离、遗留元数据清理、显式配置及禁用状态、会话头编码、最终思考配置改写缓存键、四种目标类型的流式与非流式 usage、缺失缓存拆分、工具续轮配对和定义排序，以及其他 Provider 的注入边界。HTTP 用例使用 OkHttp 拦截器返回对应协议的固定数据，不访问模型服务；这些用例尚未在本轮执行。
