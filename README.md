# spring-mcp-compat

[![Maven Central](https://img.shields.io/maven-central/v/io.github.leohaovip/spring-mcp-compat.svg)](https://central.sonatype.com/artifact/io.github.leohaovip/spring-mcp-compat)

> **给不能加依赖的 Spring Boot 2.x / Java 8 项目加 MCP 能力。**
>
> 一个注解把现有方法变成 MCP 工具。零新增依赖、不引入第二个容器、注解对齐 Spring AI 2.x。

![架构](docs/architecture.png)

---

## 为什么需要它

Spring AI 从 1.0 起要求 **Java 17 + Spring Boot 3**。一个跑了三五年的 Boot 2.5 项目想接 Claude / Cursor / Dify，通常只有两条路：

![三条路对比](docs/three-paths.png)

**这个项目给第三条路：不迁移、不起新服务，只加注解。**

```java
@McpTool(name = "get_weather", description = "查询指定城市的当前天气")
public Map<String, Object> getWeather(
        @McpToolParam(description = "城市名，省略为上海", required = false) String city) {
    return weatherService.query(city == null ? "上海" : city);   // 原有代码，一行没改
}
```

重启后 `POST /mcp` 就是标准 MCP 端点。

---

## 适用场景

四个条件同时成立，这个项目才是正确选择：

| 条件 | 为什么 |
|---|---|
| **加一个 jar 要走审批** | 依赖治理严、要过安全审计，或者纯内网拉不到中央仓库 |
| **不想引入第二个容器** | 老项目排障已经够难，再加一套生命周期和配置文件，出问题先要判断是谁的 |
| **只需要 tools** | 把现有方法暴露给模型调用，不需要 resources / prompts / stdio |
| **可能一两年内升 Spring Boot 3** | 注解对齐 Spring AI，到时候换两行 import，业务代码不动 |

反过来，以下情况**请直接用别的方案**：

- 要 `resources` / `prompts` / `stdio` → [SolonMCP](https://solon.noear.org/article/learn-solon-ai-mcp)
- 项目本身就在用 Solon → SolonMCP
- 能直接升 Spring Boot 3 → 官方 Spring AI
- 要内置 MCP 客户端或 Agent 编排 → Solon AI 全家桶

---

## 和 SolonMCP 的关系

[SolonMCP](https://solon.noear.org/article/learn-solon-ai-mcp)（`org.noear:solon-ai-mcp`）解决的是同一个问题，功能比这个项目完整得多：tools + resources + prompts、四种传输、内置客户端、Agent 编排、Apache-2.0、商业公司维护。

**先说明白：如果你能接受它的接入方式，就用它。**

差别在接入形态。它嵌进 Spring Boot 时，是在你的进程里**再起一个 Solon 容器**：

```java
@PostConstruct
public void start() {
    Solon.start(McpServerConfig.class, new String[]{"--cfg=mcpserver.yml"});
}

@Bean
public FilterRegistrationBean mcpServerFilter() {
    filter.addUrlPatterns("/mcp/*");
    filter.setFilter(new SolonServletFilter());
}
```

于是同一个进程里跑着 Spring 和 Solon：两套生命周期、两份配置文件、两套日志体系。

这个项目走另一条路——一个 jar，Spring 自动配置扫到 `@McpTool` 就注册，没有第二个容器、没有第二份配置。

| | 这个项目 | SolonMCP |
|---|---|---|
| 新增依赖 | **0** | Solon 全家桶 |
| 运行时容器 | 只有 Spring | Spring + Solon |
| 配置文件 | `application.yml` | `mcpserver.yml` + `application.yml` |
| 接入代码 | 一个注解 | 注解 + 配置类 + Servlet Filter |
| tools | 有 | 有 |
| resources / prompts | 无 | 有 |
| stdio / SSE | 无 | 有 |
| MCP 客户端 | 无 | 有 |
| Agent 编排 | 无 | 有 |
| 注解风格 | 对齐 Spring AI | Solon 风格 |
| 维护者 | 个人项目 | 公司，Gitee GVP |

它的功能覆盖面远超这个项目。这个项目只在一个很窄的缝里活着：**不能加依赖、不想加容器、只要 tools、想留升级后路**。

缝窄，但这几条在真实的老系统里经常同时成立。

---

## 快速开始

**1. 加依赖**

```xml
<dependency>
    <groupId>io.github.leohaovip</groupId>
    <artifactId>spring-mcp-compat</artifactId>
    <version>1.0.0</version>
</dependency>
```

内网或离线环境，从 [Releases](https://github.com/LeoHaoVIP/spring-mcp-compat/releases) 下载 jar 装进本地仓库：

```bash
mvn install:install-file -Dfile=spring-mcp-compat-1.0.0.jar \
  -DgroupId=io.github.leohaovip -DartifactId=spring-mcp-compat \
  -Dversion=1.0.0 -Dpackaging=jar
```

它只依赖 `spring-boot-starter-web`（标了 `optional`），不会往你工程里拖新 jar。

**已发布到 Maven Central**，上面那条 `<dependency>` 不需要任何额外配置。

> 国内镜像（阿里云、腾讯云）同步有延迟，刚发布时可能拉不到。急着用可以临时声明一个直连仓库——`mirrorOf=central` 不会拦截别的 id：
>
> ```xml
> <repositories>
>     <repository>
>         <id>central-direct</id>
>         <url>https://repo1.maven.org/maven2</url>
>     </repository>
> </repositories>
> ```

发版流程见 [docs/PUBLISHING.md](docs/PUBLISHING.md)。

**2. 加配置**

```yaml
spring:
  ai:
    mcp:
      server:
        name: weather-service     # 官方前缀，属性名与 Spring AI 一致
        version: 1.0.0

mcp:
  ext:
    auth-token: ${MCP_TOKEN:}     # 生产必须设置
```

**3. 加注解**

```java
@McpTool(name = "get_latest_news", description = "获取最新新闻列表")
public Map<String, Object> latestNews(
        @McpToolParam(description = "tech / finance / sports，省略为 all", required = false) String category) {
    return newsService.latest(category);
}
```

**必须开 `-parameters`**，参数名靠它（官方注解同样没有 `name` 属性）。`spring-boot-starter-parent` 默认已开；只用 BOM 的话自己加：

```xml
<configuration><parameters>true</parameters></configuration>
```

没开时注册会直接报错并指出是哪个方法的第几个参数，不会静默失败。

---

## 它做了什么

| 能力 | 实现 |
|---|---|
| 协议 | Streamable HTTP + JSON-RPC 2.0，单端点 `POST /mcp` |
| 工具定义 | 反射生成 JSON Schema，含 required / default / enum |
| 参数绑定 | 标量、包装类、BigDecimal、枚举、List、Map、Optional、POJO、`java.time` 全覆盖；自引用 POJO 有路径栈防护 |
| 结果序列化 | **流式限长**，峰值内存 = 上限而非结果大小 |
| 超时隔离 | 独立线程池 + `Future.get`，工具卡死不影响主业务 |
| AOP | 适配 JDK / CGLIB 代理，`@Transactional` 不会失效 |
| 认证 | Bearer token，常量时间比较 |

```mermaid
sequenceDiagram
    autonumber
    participant C as AI 客户端
    participant E as McpEndpointController
    participant R as ToolRegistry
    participant S as 你的 Service

    C->>E: initialize
    E-->>C: protocolVersion + capabilities
    C->>E: tools/list
    R-->>E: name / description / inputSchema
    E-->>C: tools[]
    C->>E: tools/call {name, arguments}
    R->>R: 参数类型转换
    R->>S: 反射调用（走 AOP 代理）
    S-->>R: 返回值
    R->>R: 流式序列化（限长）
    E-->>C: {content, isError}
```

---

## 写工具

```java
@McpTool(
        name = "search_news",
        description = "按关键词搜索新闻，支持分页。用于回答'帮我找关于 X 的新闻'。",
        title = "新闻搜索",
        generateOutputSchema = true,
        annotations = @McpTool.McpAnnotations(
                readOnlyHint = true, destructiveHint = false,
                idempotentHint = true, openWorldHint = false))
public Map<String, Object> searchNews(
        @McpToolParam(description = "搜索关键词") String keyword,
        @McpToolParam(description = "每页条数，最多 50，省略为 10", required = false) Integer limit) {
    return newsService.search(keyword, limit);   // 原代码
}
```

| 规则 | 原因 |
|---|---|
| `description` 写「什么时候该用我」 | 模型靠它选工具 |
| 参数说明写清单位、取值范围 | `单位：公里` 比 `距离` 准确十倍 |
| 可选参数用**包装类型**（`Integer` 而非 `int`） | 官方无 `defaultValue`，null 即"未传" |
| 方法必须 `public` | 非 public 走不了 AOP 代理链，注册时拒绝并打日志 |
| 返回 Map / POJO，别返回 HTML / `ResponseEntity` / `InputStream` | 结果是 JSON text |
| 写操作显式声明 `destructiveHint = true` | 官方默认就是"可能有害"，客户端会弹确认 |
| 单个结果别超 200KB | 会截断，也会打爆模型上下文 |

工具方法必须是单例 Bean、且线程安全——并发调用是真实的。

---

## 性能

![实测数据](docs/benchmarks.png)

JDK 8 + Spring Boot 2.5.6，`--release 8 -parameters` 编译，全部为实跑数据：

- **26 万次/秒**工具调用吞吐（50 线程 × 200 次，38 ms）
- **3 ms** 扫描 2000 个无注解 Bean
- **3.4 s** 应用启动（含 3 个工具注册）
- 大结果截断精确到字节：101 字节 @ 100 上限 → 输出 100 字节

长结果的内存行为、超时实测和调参建议见 **[docs/OPERATIONS.md](docs/OPERATIONS.md)**。

---

## 安全

**`auth-token` 必须设置。** 不设等于把内部 Service 暴露给整个内网。

- 只有 **Bearer token**，没有 OAuth。客户端若强制走 OAuth 授权服务器（如 QwenPaw）会在握手阶段失败。
- **没有工具级权限**。要按角色限制，在 `ToolRegistry.call()` 入口加拦截。
- `@PreAuthorize` 会**失败关闭**——MCP 请求走自己的 token 校验，SecurityContext 通常为空，被保护的方法调不通。要用 Spring Security，在 `McpEndpointController` 里把 token 映射成 `Authentication`。

灰度上线顺序、回滚方式、上线前必查项：**[docs/OPERATIONS.md](docs/OPERATIONS.md)**

---

## 已知限制

| 没有 | 影响 |
|---|---|
| `resources` / `prompts` / `completions` | 只能调工具，不能暴露"可读的资源" |
| SSE 流式响应 | 长任务看不到中间进度（纯 JSON 响应） |
| 会话管理 | 无状态，多实例好扩，但没有续接上下文 |
| 2026-07-28 modern 协议 | 只支持带 `initialize` 握手的版本（2024-11-05 / 2025-03-26） |
| OAuth 授权 | 见上一节 |

前两项（`resources` / `prompts`）和 SSE，[SolonMCP](#和-solonmcp-的关系) 都有。这些不是没能力做，是这个项目的取舍——只做最小的 tools。

工具名全局唯一，重名覆盖并打警告。同类多实例只注册第一个。

启动时会有若干条 `Bean 'mcpToolRegistry' ... is not eligible for getting processed by all BeanPostProcessors` 的 INFO 日志，**属正常现象**——BPP 用 `static @Bean` 注册，注册表本身不需要被代理，不影响功能。嫌吵可以单独关掉：

```yaml
logging:
  level:
    org.springframework.context.support.PostProcessorRegistrationDelegate: WARN
```

**如果你能升级到 Spring Boot 3，直接用官方 Spring AI，别用这个。**

---

## 与 Spring AI 的关系

注解签名逐属性一致（`@McpTool` / `@McpToolParam` / `@McpTool.McpAnnotations`），配置前缀也对齐官方。将来迁到 Java 21 项目，只改两行 import：

```java
- import com.example.mcp.annotation.McpTool;
- import com.example.mcp.annotation.McpToolParam;
+ import org.springframework.ai.mcp.annotation.McpTool;
+ import org.springframework.ai.mcp.annotation.McpToolParam;
```

扩展项（`auth-token` / `max-result-bytes` / `tool-timeout` / 线程池）故意放在 `mcp.ext.*`，不混进官方命名空间——写进 `spring.ai.mcp.server.*` 的话，迁到真官方时 Boot 会**静默忽略**这个未知 key，端点变成无认证裸奔且不报错。

逐项对照表、配置项映射、未实现清单：**[docs/MIGRATION.md](docs/MIGRATION.md)**

---

## 测试

`test/` 下 9 个可独立运行的类，覆盖协议主链路、AOP 代理顺序、JDK 动态代理、循环引用、畸形请求、并发、超时、大结果。

```
mvn test     # 9 个类全部跑一遍，任一失败构建就红
```

三种测法（curl / 一键脚本 / MCP Inspector）、测试覆盖矩阵、以及为什么 AOP 顺序测试最重要：**[docs/TESTING.md](docs/TESTING.md)**

---

## 环境要求

| 项 | 版本 |
|---|---|
| JDK | 8+（JDK 8 上完整验证；更高版本以 `source/target 1.8` 编译） |
| Spring Boot | 2.5.x（2.7.x 应该也行，未测） |
| 编译 | **必须开 `-parameters`** |
| 依赖 | 仅 `spring-boot-starter-web`，其余全是传递依赖 |

## 许可

MIT，见 [LICENSE](LICENSE)。
