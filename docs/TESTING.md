# 测试

`test/` 下 9 个类，均可独立运行（`javac` + `java`，不需要 JUnit）。全部通过。

---

## 覆盖矩阵

| 测试 | 覆盖 | 结果 |
|---|---|---|
| `TestRunner` | 协议主链路：initialize / tools/list / tools/call / 错误码 / notification | 3/3 |
| `SpringTest` | 自动配置 + 两个配置前缀绑定 | 通过 |
| `SpringAopTest` | **BPP 与 AOP 代理的执行顺序** | 代理被保留 |
| `ProxyToolTest` | JDK 动态代理 Bean 调用 | 1/1 |
| `EdgeCaseTest` | 循环引用 / BigDecimal / char / Optional / void / private | 7/7 |
| `StressTest` | 数值边界 / 字符串边界 / 截断边界 / 畸形请求 / 并发 | 37/37 |
| `CompatTest` | 桥接方法 / 重载 / Error / 无注解 Bean / 批量扫描 | 6/6 |
| `TimeoutTest` | 超时 / 池饱和 / 不阻塞调用方 / 线程池复用 | 5/5 |
| `BigResultTest` | 大结果内存与截断精度 | 通过 |

关键实测数据：

```
并发 10000 次调用          38 ms      （约 26 万次/秒）
扫描 2000 个无注解 Bean     4 ms
截断精确到字节              101 @ 100 → 100 字节正文
中文截断无乱码              4 个中文 @ 10 字节 → "中中中"
AOP 代理被保留              true（@Transactional 不会失效）
栈溢出                      isError=true，不逃逸
```

---

## 为什么 AOP 顺序测试最重要

`McpToolRegistrar` 不实现 `Ordered`，落在 Spring 的 `nonOrdered` 批；
`AbstractAutoProxyCreator` 实现 `Ordered`（`LOWEST_PRECEDENCE`），落在 `ordered` 批。

`ordered` 批先执行 → 我们拿到的是**代理**而不是原始 Bean。

如果顺序反了，所有 `@Transactional` / `@Cacheable` / 自定义切面在 MCP 调用路径上会**静默失效**——不报错，事务就是没开。

`SpringAopTest` 用 `ProxyFactory` 模拟 AutoProxyCreator，把这个顺序钉死。

---

## 编译并运行

需要 Jackson 2.12.5 + Spring 5.3.12 的 jar：

```bash
CP="jackson-annotations;jackson-core;jackson-databind;spring-core;spring-beans;\
spring-context;spring-aop;spring-web;spring-boot;spring-boot-autoconfigure;\
commons-logging;spring-expression"

javac --release 8 -parameters -encoding UTF-8 -cp "$CP" -d build \
  $(find src -name "*.java") test/*.java

java -cp "build;$CP" TestRunner
```

`--release 8` 是为了确保不误用 Java 9+ API。

---

## 三种测法

### 1. curl

```bash
curl -s -X POST http://127.0.0.1:8080/mcp \
  -H "Content-Type: application/json" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'

curl -s -X POST http://127.0.0.1:8080/mcp \
  -H "Content-Type: application/json" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/call",
       "params":{"name":"get_weather","arguments":{"city":"上海"}}}'
```

带认证加 `-H "Authorization: Bearer <token>"`。

### 2. 一键脚本

```bash
bash examples/test-mcp.sh http://127.0.0.1:8080/mcp <token>
```

跑 8 个用例，含错误路径（未知工具、缺必填参数、未知方法、notification 无响应体）。

### 3. MCP Inspector

```bash
npx @modelcontextprotocol/inspector
```

打开 `http://localhost:6274`，Transport 选 **Streamable HTTP**，URL 填 `/mcp` 地址。

能列出全部工具、点按钮调用、看请求响应原文。调 schema 时最直观。

---

## 示例应用

`examples/demo/` 是一个能跑的最小 Spring Boot 应用，启动后三种方式都能直接测。

详见 [examples/README.md](../examples/README.md)。
