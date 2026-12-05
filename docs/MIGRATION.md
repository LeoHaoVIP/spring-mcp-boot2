# 与 Spring AI 2.x 的对照

这个项目是 Spring AI MCP Server 注解体系的一个**减配实现**，目标只有一个：让 Spring Boot 2.x / Java 8 项目用上同一套写法。

---

## 注解对照

| 项 | 官方 | 本实现 |
|---|---|---|
| 工具注解 | `@McpTool` | 同名同属性 |
| 参数注解 | `@McpToolParam` | 同名同属性 |
| 参数 `name` 属性 | 无（靠 `-parameters`） | 同 |
| `defaultValue` 属性 | 无 | 同 |
| hint 注解 | `@McpTool.McpAnnotations` | 同名嵌套结构 |
| `readOnlyHint` 默认 | `false` | 同 |
| `destructiveHint` 默认 | `true` | 同 |
| `idempotentHint` 默认 | `false` | 同 |
| `openWorldHint` 默认 | `true` | 同 |
| `title` / `generateOutputSchema` | 有 | 有 |
| `metaProvider` / `icons` / `requiredCapabilities` | 有 | 未实现 |
| `@McpResource` / `@McpPrompt` / `@McpArg` / `@McpComplete` | 有 | 未实现 |

迁移只改两行：

```java
- import com.example.mcp.annotation.McpTool;
- import com.example.mcp.annotation.McpToolParam;
+ import org.springframework.ai.mcp.annotation.McpTool;
+ import org.springframework.ai.mcp.annotation.McpToolParam;
```

---

## 配置项对照

| 本实现 | 官方 | 状态 |
|---|---|---|
| `spring.ai.mcp.server.enabled` | 同名 | 一致（默认 true） |
| `spring.ai.mcp.server.name` | 同名 | 一致（默认 `mcp-server`） |
| `spring.ai.mcp.server.version` | 同名 | 一致（默认 `1.0.0`） |
| `spring.ai.mcp.server.streamable-http.mcp-endpoint` | 同名 | 一致（默认 `/mcp`） |
| `mcp.ext.auth-token` | 无 | 扩展，官方靠 Spring Security |
| `mcp.ext.max-result-bytes` | 无 | 扩展（默认 8MB） |
| `mcp.ext.tool-timeout` | 无 | 扩展（默认 30s） |
| `mcp.ext.tool-pool-size` | 无 | 扩展（默认 8） |
| `mcp.ext.tool-queue-capacity` | 无 | 扩展（默认 100） |

### 为什么扩展项要独立前缀

把 `spring.ai.mcp.server.auth-token` 写进 yml，迁到真正的 Spring AI 时，Boot 会**静默忽略**这个未知 key——端点变成无认证裸奔，而且不报错。

独立前缀让"这不是官方的"一眼可见。

---

## 未实现的官方配置

官方 `spring.ai.mcp.server.*` 有 41 项，本实现只支持上表 4 项。其余配了不生效，包括：

```
protocol  type  capabilities.*  *-change-notification
request-timeout  instructions  keep-alive-interval  modern.*
```

完整清单从官方 jar 里读：

```bash
unzip -p <spring-ai-autoconfigure-mcp-server-common>.jar \
  META-INF/spring-configuration-metadata.json
```

---

## 未实现的协议能力

| 能力 | 说明 |
|---|---|
| `resources` | 不能暴露"可读的资源"（文件、数据字典、报表） |
| `prompts` | 不能预置提示词模板 |
| `completions` | 不支持参数补全建议 |
| SSE | 不返回流式响应，纯 JSON |
| 会话管理 | 无状态，没有 `Mcp-Session-Id` 续接 |
| 2026-07-28 modern 协议 | 只支持带 `initialize` 握手的 2024-11-05 / 2025-03-26 |

modern 协议去掉了 `initialize`，改用 `server/discover`。遇到这类客户端会返回 `-32601 Method not found`。

目前的 Claude Desktop / Cursor / Dify 都还在用带 `initialize` 的旧流程。

---

## 什么时候该用官方

**能升级到 Spring Boot 3 就用官方。** 这个项目存在的唯一理由是"升不上去"。

具体判断：

- 如果 `javax.*` 只用了 servlet / annotation / validation / websocket，迁移量可控 → 建议迁移到 Spring Boot 3，换来完整的 Spring AI 生态
- 如果有闭源 SDK、Springfox、自定义 Security 配置，或者有不能动的生产回归窗口 → 用这个
