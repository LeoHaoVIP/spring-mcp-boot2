# spring-mcp-compat

> **让还在 Spring Boot 2.x / Java 8 上的项目也能接 MCP，不用升级到 Boot 3。**
>
> 在现有 Service 上打注解，服务直接变成标准 MCP Server。零新增依赖。

![架构](docs/architecture.png)

---

## 这个项目解决什么问题

Spring AI 从 1.0 起要求 **Java 17 + Spring Boot 3**。一个跑了三五年的 Boot 2.5 项目想接 Claude、Cursor、Dify，
面前通常只有两条路：

![三条路对比](docs/three-paths.png)

| 路 | 代价 |
|---|---|
| 升级 Boot 2 → 3 | `javax.*` → `jakarta.*` 全量改，Spring Security / Springfox / 第三方 SDK 逐个适配。几周起步，线上回归风险高 |
| 另写一个网关服务 | 新起一个 Boot 3 进程，通过 HTTP 反向调老接口。多一跳网络、多一套部署、粒度还被 Controller 卡死 |

**这个项目给第三条路：不迁移、不起新服务，只加注解。**

```java
@McpTool(name = "get_weather", description = "查询指定城市的当前天气。用于回答'今天天气怎么样'。")
public Map<String, Object> getWeather(
        @McpToolParam(description = "城市名，省略为上海", required = false) String city) {
    return weatherService.query(city == null ? "上海" : city);   // 原有代码，一行没改
}
```

重启之后 `POST /mcp` 就是一个标准 MCP 端点，Claude / Cursor / Dify / 任何 MCP 客户端连上就能看到这个工具。

---

## 为什么是"零新增依赖"

它只用到你项目里**本来就有**的东西：

```
spring-core  spring-beans  spring-context  spring-web  spring-aop
spring-boot  spring-boot-autoconfigure  jackson
```

全部是 `spring-boot-starter-web` 的传递依赖。对离线环境、老旧网络、依赖治理严格的项目，这是决定性的——

**不需要拉任何新 jar，把源码拷进工程就能编译。**

---

## 30 秒上手

### 1. 拷源码

把 `src/main/java/com/example/mcp/` 和 `src/main/resources/META-INF/spring.factories` 拷进你的工程。

### 2. 加配置

```yaml
spring:
  ai:
    mcp:
      server:
        name: your-service
        version: 1.0.0

mcp:
  ext:
    auth-token: ***
```

### 3. 加注解

```java
@McpTool(name = "get_latest_news", description = "获取最新新闻列表")
public Map<String, Object> latestNews(
        @McpToolParam(description = "tech / finance / sports，省略为 all", required = false) String category) {
    return newsService.latest(category);
}
```

启动，完成。

---

## 它做了什么

| 能力 | 实现 |
|---|---|
| MCP 协议 | Streamable HTTP + JSON-RPC 2.0，单端点 `POST /mcp` |
| 工具定义 | 反射生成 JSON Schema，含 required / default / enum |
| 参数绑定 | 标量、枚举、List、Map、POJO、Optional、BigDecimal 全覆盖 |
| 结果序列化 | **流式限长**，峰值内存 = 上限而非结果大小 |
| 超时 | 独立线程池 + `Future.get`，工具卡死不影响主业务 |
| AOP | 适配 JDK / CGLIB 代理，`@Transactional` 不会失效 |
| 认证 | Bearer token，常量时间比较 |

### 一次调用怎么走

```mermaid
sequenceDiagram
    autonumber
    participant C as AI 客户端
    participant E as McpEndpointController
    participant R as ToolRegistry
    participant S as 你的 Service

    C->>E: POST /mcp initialize
    E-->>C: protocolVersion + capabilities

    C->>E: POST /mcp tools/list
    E->>R: list()
    R-->>E: name / description / inputSchema
    E-->>C: tools[]

    C->>E: POST /mcp tools/call {name, arguments}
    E->>R: call(name, args)
    R->>R: 参数类型转换
    R->>S: 反射调用（走 AOP 代理）
    S-->>R: 返回值
    R->>R: 流式序列化（限长截断）
    R-->>E: {content, isError}
    E-->>C: JSON-RPC result
```

### 与 Spring AI 2.x 对齐

**注解签名逐属性一致**，将来迁到 Java 21 项目只改两行 import：

```java
- import com.example.mcp.annotation.McpTool;
- import com.example.mcp.annotation.McpToolParam;
+ import org.springframework.ai.mcp.annotation.McpTool;
+ import org.springframework.ai.mcp.annotation.McpToolParam;
```

配置前缀也对齐官方（`spring.ai.mcp.server.*`），yml 不用改。我们独有的扩展项单独放在 `mcp.ext.*`，
故意不混进官方命名空间——见 [为什么扩展项要独立](#为什么扩展项要独立)。

---

## 它不是什么

**不是 Spring AI 的替代品。** 它只实现了 MCP Server 的 `tools` 一部分：

| 没有 | 影响 |
|---|---|
| `resources` / `prompts` / `completions` | 不能暴露"可读的资源"，只能调工具 |
| SSE 流式响应 | 长任务看不到中间进度（纯 JSON 响应） |
| 会话管理 | 无状态，好处是多实例好扩 |
| 2026-07-28 modern 协议 | 只支持带 `initialize` 的版本（2024-11-05 / 2025-03-26） |
| OAuth 授权 | 只有 Bearer token，客户端若强制走 OAuth（如 QwenPaw）会握手失败 |

如果你能升到 Boot 3，**直接用官方 Spring AI**，别用这个。

---

## 一、与官方 Spring AI 2.x 的对照

| 项 | 官方 | 本实现 |
|---|---|---|
| 工具注解 | `@McpTool` | ✅ 同名同属性 |
| 参数注解 | `@McpToolParam` | ✅ 同名同属性 |
| 参数 `name` 属性 | **无**（靠 `-parameters`） | ✅ 同 |
| `defaultValue` 属性 | **无** | ✅ 同 |
| hint 注解 | `@McpTool.McpAnnotations` | ✅ 同名嵌套结构 |
| `readOnlyHint` 默认 | `false` | ✅ `false` |
| `destructiveHint` 默认 | `true` | ✅ `true` |
| `idempotentHint` 默认 | `false` | ✅ `false` |
| `openWorldHint` 默认 | `true` | ✅ `true` |
| `title` / `generateOutputSchema` | 有 | ✅ 有 |
| `metaProvider` / `icons` / `requiredCapabilities` | 有 | ❌ 未实现 |
| `@McpResource` / `@McpPrompt` / `@McpArg` / `@McpComplete` | 有 | ❌ 未实现 |

**迁移只需换两行 import：**

```java
- import com.example.mcp.annotation.McpTool;
- import com.example.mcp.annotation.McpToolParam;
+ import org.springframework.ai.mcp.annotation.McpTool;
+ import org.springframework.ai.mcp.annotation.McpToolParam;
```

---

## 二、集成三步

### 1. 拷源码

```
annotation/McpTool.java          @McpTool + @McpTool.McpAnnotations
annotation/McpToolParam.java     @McpToolParam
core/ToolMethod.java             方法元数据
core/SchemaGenerator.java        反射生成 JSON Schema
core/ToolDefinition.java         对外定义
core/ToolRegistry.java           注册与调用分发
core/McpServer.java              JSON-RPC 2.0 协议分发
core/McpException.java           协议错误
config/McpServerProperties.java  配置项
config/McpToolRegistrar.java     BeanPostProcessor 扫描
config/McpAutoConfiguration.java 自动配置
web/McpEndpointController.java   POST /mcp
example/DemoTools.java           示例，可删
```

`src/main/resources/META-INF/spring.factories` 一起拷。

> Spring Boot 2.7+ / 3.x 改用
> `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`，
> 内容只写类名一行。2.5 只认 `spring.factories`。

### 2. 配 application.yml

```yaml
# 官方前缀，属性名与 Spring AI 完全一致，迁移时原样保留
spring:
  ai:
    mcp:
      server:
        enabled: true
        name: weather-service
        version: 1.0.0
        streamable-http:
          mcp-endpoint: /mcp

# 本实现的扩展项，官方没有。故意用独立前缀
mcp:
  ext:
    auth-token: ${MCP_TOKEN:}     # 生产必须设置
    max-result-bytes: 8388608     # 单次返回上限，默认 8MB
    tool-timeout: 30s             # 单次调用超时
    tool-pool-size: 8             # 工具线程池大小
    tool-queue-capacity: 100      # 等待队列
```

### 配置项对照

| 本实现 | 官方 | 状态 |
|---|---|---|
| `spring.ai.mcp.server.enabled` | 同名 | ✅ 一致（默认 true） |
| `spring.ai.mcp.server.name` | 同名 | ✅ 一致（默认 `mcp-server`） |
| `spring.ai.mcp.server.version` | 同名 | ✅ 一致（默认 `1.0.0`） |
| `spring.ai.mcp.server.streamable-http.mcp-endpoint` | 同名 | ✅ 一致（默认 `/mcp`） |
| `mcp.ext.auth-token` | **无** | ⚠️ 扩展，官方靠 Spring Security |
| `mcp.ext.max-result-bytes` | **无** | ⚠️ 扩展（默认 8MB） |
| `mcp.ext.tool-timeout` | **无** | ⚠️ 扩展（默认 30s） |
| `mcp.ext.tool-pool-size` | **无** | ⚠️ 扩展（默认 8） |
| `mcp.ext.tool-queue-capacity` | **无** | ⚠️ 扩展（默认 100） |

**为什么扩展项不放进 `spring.ai.mcp.server`？**

因为把 `spring.ai.mcp.server.auth-token` 写进 yml，迁到真正的 Spring AI 时 Boot 会**静默忽略**这个未知 key——端点变成无认证裸奔，而且不会报错。独立前缀让"这不是官方的"一眼可见。

**官方还有 30+ 项本实现不支持**（`protocol`、`type`、`capabilities.*`、`*-change-notification`、`request-timeout`、`instructions`、`modern.*` 等），配了也不生效。完整清单可以从官方 jar 里读：

```bash
unzip -p <spring-ai-autoconfigure-mcp-server-common>.jar \
  META-INF/spring-configuration-metadata.json
```

### 3. 开编译选项 `-parameters`（必须）

参数名靠它。官方的 `@McpToolParam` 同样没有 `name` 属性，同样依赖它。

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-compiler-plugin</artifactId>
  <configuration>
    <parameters>true</parameters>
  </configuration>
</plugin>
```

没开的话，注册时会直接报错并指出是哪个方法第几个参数——不会静默失败。

---

## 三、写工具

```java
@McpTool(
        name = "search_news",
        description = "按关键词搜索新闻，支持分页。用于回答'帮我找关于 X 的新闻'这类问题。",
        title = "新闻搜索",
        generateOutputSchema = true,
        annotations = @McpTool.McpAnnotations(
                readOnlyHint = true,
                destructiveHint = false,
                idempotentHint = true,
                openWorldHint = false))
public Map<String, Object> searchNews(
        @McpToolParam(description = "搜索关键词") String keyword,
        @McpToolParam(description = "每页条数，最多 50，省略为 10", required = false)
                Integer limit,
        @McpToolParam(description = "偏移量，从 0 开始，省略为 0", required = false)
                Integer offset) {
    return newsService.search(keyword, limit, offset);   // 原代码
}
```

### 规则

| 规则 | 原因 |
|---|---|
| `description` 写「什么时候该用我」 | 模型靠它选工具 |
| 参数说明写清单位、取值范围 | `单位：公里` 比 `距离` 准确十倍 |
| 可选参数用**包装类型**（`Integer` 而非 `int`） | 官方无 `defaultValue`，null 即"未传" |
| 方法必须 `public` | 非 public 无法被 AOP 代理链调用，注册时会被拒绝并打日志 |
| 返回 Map / POJO，别返回 HTML | 结果是 JSON text |
| **不要返回 `ResponseEntity` / `InputStream` / `ModelAndView`** | 序列化会失败或产出垃圾 |
| 写操作显式声明 `readOnlyHint = false, destructiveHint = true` | 官方默认就是"可能有害"，客户端会确认 |
| 单个结果别超 200KB | 会截断，也会打爆上下文 |

### 参数类型支持

| 类型 | 支持 |
|---|---|
| 基本类型 / 包装类型 / String / char | ✅ |
| `BigDecimal` / `BigInteger` | ✅ |
| 枚举（大小写不敏感匹配） | ✅ |
| `List<T>` / `T[]` | ✅（T 会生成 items schema） |
| `Map<String, Object>` | ✅ |
| `Optional<T>` | ✅（schema 按 T 生成，缺省传 `Optional.empty()`） |
| 简单 POJO | ✅（展开一层字段） |
| 自引用 POJO（A 含 B，B 含 A） | ✅（路径栈防护，退化为 `{"type":"object"}`） |
| `java.time.*` / `Date` | ✅（`format: date` / `date-time`） |

---

## 四、已验证

![实测数据](docs/benchmarks.png)

Java 8 + Spring Boot 2.5.6 + Jackson 2.12.5，`--release 8 -parameters` 编译运行：

```
MAIN COMPILE OK（0 error）
TEST COMPILE OK

=== 2. tools/list ===
{
  "name" : "get_latest_news",
  "title" : "最新新闻",
  "description" : "获取最新新闻列表。用于回答'最近有什么新闻'这类问题。",
  "inputSchema" : {
    "type" : "object",
    "properties" : {
      "category" : { "type" : "string", "description" : "分类：tech / finance / sports，省略为 all" },
      "limit" : { "type" : "integer", "description" : "返回条数，省略为 5" }
    },
    "additionalProperties" : false
  },
  "outputSchema" : { "type" : "object", "additionalProperties" : true },
  "annotations" : {
    "readOnlyHint" : true, "destructiveHint" : false,
    "idempotentHint" : true, "openWorldHint" : false
  }
},
{
  "name" : "search_news",
  "title" : "新闻搜索",
  ...
  "inputSchema" : {
    "type" : "object",
    "properties" : {
      "keyword" : { "type" : "string", "description" : "搜索关键词" },
      "limit" : { "type" : "integer", "description" : "每页条数，最多 50，省略为 10" },
      "offset" : { "type" : "integer", "description" : "偏移量，从 0 开始，省略为 0" }
    },
    "required" : [ "keyword" ],
    "additionalProperties" : false
  },
  ...
}

=== 3. tools/call get_weather(city=上海) ===
{
  "jsonrpc" : "2.0",
  "id" : 3,
  "result" : {
    "content" : [ {
      "type" : "text",
      "text" : "{\"city\":\"上海\",\"temperature\":18,\"condition\":\"多云\",\"humidity\":62,\"updatedAt\":\"2026-12-06T08:00:00+08:00\"}"
    } ],
    "isError" : false
  }
}

=== 5. tools/call search_news(字符串数字需转 int) ===
{
  "jsonrpc" : "2.0",
  "id" : 5,
  "result" : {
    "content" : [ {
      "type" : "text",
      "text" : "{\"keyword\":\"AI\",\"offset\":0,\"limit\":3,\"matched\":128}"
    } ],
    "isError" : false
  }
}

=== 6. 缺必填参数 ===  -32602 Missing required argument 'keyword' for tool 'search_news'
=== 7. 未知工具 ===    -32602 Unknown tool: no_such_tool
=== 8. 未知方法 ===    -32601 Method not found: no/such/method
=== 9. notification === null（正确，不回包）

AUTO-CONFIG OK
  tools registered : 3
  tool names       : get_latest_news, get_weather, search_news
```

第二段说明：只注册 `@Configuration` + 业务 Bean，BeanPostProcessor 自动扫到 3 个工具。项目里不需要写注册代码。

---

## 五、大结果处理

结果序列化是**流式限长**的：Jackson 直接写进一个固定大小的 byte 缓冲，写满立即抛异常中断生成。

- 峰值内存 = `max-result-bytes`，**不是结果本身的大小**
- 返回 50MB 的结果也不会把堆打穿，只是会被截断到上限
- 截断后追加 `[MCP truncation]` 标记

实测（堆 256MB）：

```
case1 50000 行 @ 8MB 上限  → 输出 4965533 bytes  未截断   334 ms
case2 50000 行 @ 1MB 上限  → 输出 1048689 bytes  已截断   103 ms
case3 100000 行 @ 8MB 上限 → 输出 8388721 bytes  已截断   282 ms
case4 6MB 字符串 @ 1MB 上限 → 输出 1044970 bytes  已截断   206 ms
```

case2 的输出精确停在 1MB，case3 精确停在 8MB——上限是硬的。

### 但序列化之外的内存不受控

工具方法自己把 10 万行查进内存的那部分，这里管不了。case3 的堆增长 191MB 就是数据本身。

**真要压内存，得在工具侧做**：SQL 带 `LIMIT`、字段裁剪、按时间窗切片。

### 还有一个更重要的问题：5MB 给谁看

| 消费方 | 5MB 可以吗 |
|---|---|
| 程序 / 脚本直接调 `/mcp` | ✅ 可以 |
| LLM（Agent） | ❌ 不行 |

5MB JSON 大约 120 万 token，超出任何模型的上下文。塞进去只会被截断或直接报错。

如果这 5MB 是给 Agent 用的，正确做法是**工具分页**：

```java
@McpTool(name = "search_news", description = "按关键词搜索新闻，支持分页。单页最多 50 条。")
public Map<String, Object> searchNews(
        @McpToolParam(description = "搜索关键词") String keyword,
        @McpToolParam(description = "偏移量，从 0 开始") int offset,
        @McpToolParam(description = "每页条数，最大 50") int limit) { ... }
```

返回里带 `total` / `hasMore` / `nextOffset`，模型自己翻页。

`max-result-bytes` 是**防事故**的保险丝，不是让你安心返回 5MB 的设计。

---

## 六、超时与故障隔离

工具在**独立线程池**里执行，`Future.get(timeout)` 到期立即返回 isError。

| 保护 | 作用 |
|---|---|
| 独立线程池 | 工具卡死不影响 Tomcat 主线程池 |
| 超时 | 到点释放调用方线程，不等结果 |
| 有界队列 + 快速失败 | 池满直接拒绝，不排队、不阻塞 |

```yaml
mcp:
  ext:
    tool-timeout: 30s          # 0 = 不限制
    tool-pool-size: 8          # 并发上限
    tool-queue-capacity: 100   # 等待队列
```

实测：

```
超时 300ms / 工具跑 2000ms  → isError=true，耗时 304ms
未超时 2000ms / 工具 100ms  → isError=false，耗时 102ms
池 1 + 队列 1，第 3 个请求  → 立即拒绝 "pool saturated"
调用方不被阻塞               → 201ms 返回
```

### 重要：超时 ≠ 取消

`future.cancel(true)` 只发**中断信号**。JDBC 查询通常不响应中断，所以超时的查询会在后台线程跑完，结果丢弃。

后果：

- 超时的工具继续占着池线程，直到它自己结束
- 池大小就是这个风险的兜底：8 个全卡住 → 新请求被拒 → 但**主业务接口不受影响**

### 为什么必须独立线程池

如果直接用 Tomcat 线程跑工具：

- 200 个线程被几个慢查询慢慢吃掉
- 主业务接口开始排队
- 最终整个应用不可用

独立线程池把故障域锁死在 `/mcp` 端点内。

### 调参建议

| 场景 | 配置 |
|---|---|
| 快速查询（<1s） | `tool-timeout: 10s`, `pool-size: 4` |
| 有聚合查询（几秒） | `tool-timeout: 30s`, `pool-size: 8` |
| 有重计算（几十秒） | `tool-timeout: 120s`, `pool-size: 4` |

`pool-size` 不超过 CPU 核数 × 2，除非工具确实都是 IO 密集。

---

## 七、测试矩阵

`test/` 下有 7 个可独立运行的类，覆盖：

| 测试 | 覆盖 | 结果 |
|---|---|---|
| `TestRunner` | 协议主链路：initialize / tools/list / tools/call / 错误码 / notification | 3/3 |
| `SpringTest` | 自动配置 + 两个配置前缀绑定 | ✓ |
| `SpringAopTest` | **BPP 与 AOP 代理的执行顺序** | ✓ 代理被保留 |
| `ProxyToolTest` | JDK 动态代理 Bean 调用 | 1/1 |
| `EdgeCaseTest` | 循环引用 / BigDecimal / char / Optional / void / private | 7/7 |
| `StressTest` | 数值边界 / 字符串边界 / 截断边界 / 畸形请求 / 并发 | 37/37 |
| `CompatTest` | 桥接方法 / 重载 / Error / 无注解 Bean / 批量扫描 | 6/6 |
| `BigResultTest` | 大结果内存与截断 | — |

关键实测数据：

```
并发 10000 次调用          38 ms      （约 26 万次/秒）
扫描 2000 个无注解 Bean     4 ms
截断精确到字节              101 @ 100 → 100 字节正文
中文截断无乱码              4 个中文 @ 10 字节 → "中中中"
AOP 代理被保留              true（@Transactional 不会失效）
栈溢出                      isError=true，不逃逸
```

### 为什么 AOP 顺序那个测试最重要

`McpToolRegistrar` 不实现 `Ordered`，会落在 Spring 的 "nonOrdered" 批；
`AbstractAutoProxyCreator` 实现 `Ordered`（`LOWEST_PRECEDENCE`），落在 "ordered" 批。
ordered 批先执行 → 我们拿到的是**代理**而不是原始 Bean。

如果这个顺序反了，所有 `@Transactional` / `@Cacheable` / 自定义切面在 MCP 调用路径上会**静默失效**——不报错，事务就是没开。

`SpringAopTest` 用 `ProxyFactory` 模拟 AutoProxyCreator 把这个顺序钉死。

---

## 八、生产上线建议

### 灰度顺序

1. **先 `enabled: false` 上线**
   代码进包、自动配置不生效。观察一个发布周期，确认没有任何副作用。

2. **打开，但不配 token，只绑内网**
   ```yaml
   spring.ai.mcp.server.enabled: true
   server.address: 127.0.0.1        # 或内网网卡
   ```
   用 `curl` 验证 `tools/list` 返回正常。

3. **配 token，开给指定客户端**
   ```yaml
   mcp.ext.auth-token: ${MCP_TOKEN}
   ```

4. **观察这三个指标**
   - 工具调用耗时（`log.fine` 里的 ms）
   - `isError=true` 的比例
   - 单个请求的响应字节数（是否频繁触发 truncation 警告）

### 必须确认的三件事

| 检查 | 为什么 |
|---|---|
| `spring.factories` 是**追加**不是覆盖 | 覆盖会导致其他自动配置全失效 |
| Tomcat 线程池是否够 | MCP 请求和普通 HTTP 共享 `server.tomcat.threads.max`（默认 200），长查询会占线程 |
| 工具方法是否线程安全 | 单例 Bean 会被并发调用 |

### 回滚

删 `spring.factories` 里那一行，或 `spring.ai.mcp.server.enabled: false`。无需改代码、无需重启其他组件。

---

## 九、注意

1. **`auth-token` 必须设置。** 不设等于把内部 Service 暴露给整个内网。
2. **协议版本：只支持 `initialize` 流程。**
   兼容 MCP 2024-11-05 / 2025-03-26（有 initialize 握手）。
   **不支持 2026-07-28 的 "modern" 无状态协议**（该版本去掉了 initialize，改用 `server/discover`）。
   遇到 modern 客户端会返回 `-32601 Method not found`。目前的 Claude Desktop / Cursor / Dify 都还在用旧流程。
3. **AOP 代理已处理。** `ToolMethod` 内部用 `AopUtils.selectInvocableMethod` 把 Method
   换成代理类上可调用的版本。被 `@Transactional` / `@Cacheable` 代理的 Bean（含 JDK 动态代理）
   实测可正常调用，且代理链会生效（`SpringAopTest` 覆盖）。
4. **`-parameters` 必须覆盖到接口。** 如果 `@McpTool` 方法来自接口实现，
   接口和实现类都要用同一编译选项编译，否则反射可能拿到 `arg0`。
5. **`@PreAuthorize` 会失败关闭。** MCP 请求走的是自己的 token 校验，
   SecurityContext 通常为空，所以被 `@PreAuthorize` 保护的方法调不通（抛 AccessDenied）。
   要用 Spring Security，需要在 `McpEndpointController` 里把 token 映射成 Authentication。
6. **只实现了 Streamable HTTP 的纯 JSON 模式**，不返回 SSE。规范允许，主流客户端接受。
7. **hint 默认值是"安全默认"**：不声明 → `destructiveHint=true`。觉得每个工具都要写一行麻烦，可以改 `McpAnnotations.destructiveHint()` 的默认值，但那样就和官方不一致了。
8. **工具名全局唯一**，重名覆盖并打警告。
9. **没有工具级权限**。要按角色限制，在 `ToolRegistry.call()` 入口加拦截。
10. **同类多实例只注册第一个**。工具类保持单例（Spring 默认就是）。
11. 启动日志里出现
    `Bean 'mcpToolRegistry' ... is not eligible for getting processed by all BeanPostProcessors`
    是**正常现象**：`BeanPostProcessor` 用 `static @Bean` 注册，注册表本身在 BPP 就绪前创建，不需要被代理。不影响功能。

---

## 十、怎么测

三种方式，从轻到重：

### 1. curl（最快）

服务起来后：

```bash
# 列工具
curl -s -X POST http://127.0.0.1:8080/mcp \
  -H "Content-Type: application/json" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'

# 调工具
curl -s -X POST http://127.0.0.1:8080/mcp \
  -H "Content-Type: application/json" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/call",
       "params":{"name":"get_weather","arguments":{"city":"上海"}}}'
```

带认证加 `-H "Authorization: Bearer <token>"`。

### 2. 一键脚本

仓库里 `examples/test-mcp.sh`，跑 7 个用例（含错误路径）：

```bash
bash examples/test-mcp.sh http://127.0.0.1:8080/mcp <token>
```

### 3. MCP Inspector（可视化）

```bash
npx @modelcontextprotocol/inspector
```

打开 `http://localhost:6274`，Transport 选 **Streamable HTTP**，URL 填你的 `/mcp` 地址。

能列出全部工具、点按钮调用、看请求响应原文。调 schema 时最直观。

---

示例应用见 `examples/demo/`，跑起来就能按上面三种方式测。

---

## 十一、最小依赖

```xml
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-web</artifactId>
</dependency>
```

够了。`spring-core/beans/context/aop`、`spring-boot-autoconfigure`、Jackson 全是它的传递依赖。
---

## 环境要求

| 项 | 版本 |
|---|---|
| JDK | 8+（在 8 和 21 上验证过） |
| Spring Boot | 2.5.x（2.7.x 应该也行，未测） |
| 编译 | **必须开 `-parameters`**，`spring-boot-starter-parent` 默认已开 |

---

## 许可

MIT（待补 LICENSE 文件）
