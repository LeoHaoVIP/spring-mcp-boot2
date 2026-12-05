# 运维手册

大结果、超时、灰度上线、回滚。

---

## 大结果处理

结果序列化是**流式限长**的：Jackson 直接写进固定大小的 byte 缓冲，写满立即抛异常中断生成。

- 峰值内存 = `max-result-bytes`，**不是结果本身的大小**
- 返回 50MB 结果也不会打穿堆，只是被截断到上限
- 截断后正文追加 `[MCP truncation]` 标记

实测（堆 256MB）：

```
case1  50000 行 @ 8MB 上限  → 4965533 bytes  未截断   334 ms
case2  50000 行 @ 1MB 上限  → 1048689 bytes  已截断   103 ms
case3 100000 行 @ 8MB 上限  → 8388721 bytes  已截断   282 ms
case4   6MB 字符串 @ 1MB    → 1044970 bytes  已截断   206 ms
```

case2 精确停在 1MB，case3 精确停在 8MB——上限是硬的。

### 序列化之外的内存不受控

工具方法自己把 10 万行查进内存的那部分，这里管不了。case3 的堆增长 191MB 就是数据本身。

**真要压内存，得在工具侧做**：SQL 带 `LIMIT`、字段裁剪、按时间窗切片。

### 5MB 给谁看

| 消费方 | 5MB 可以吗 |
|---|---|
| 程序 / 脚本直接调 `/mcp` | 可以 |
| LLM（Agent） | 不行 |

5MB JSON 约 120 万 token，超出任何模型上下文。塞进去只会被截断或直接报错。

给 Agent 用的结果，正确做法是**工具分页**：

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

## 超时与故障隔离

工具在**独立线程池**里执行，`Future.get(timeout)` 到期立即返回 `isError`。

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

### 超时 ≠ 取消

`future.cancel(true)` 只发**中断信号**。JDBC 查询通常不响应中断，超时的查询会在后台线程跑完，结果丢弃。

后果：

- 超时的工具继续占着池线程，直到自己结束
- 池大小就是这个风险的兜底：8 个全卡住 → 新请求被拒 → 但**主业务接口不受影响**

### 为什么必须独立线程池

直接用 Tomcat 线程跑工具：200 个线程被几个慢查询慢慢吃掉 → 主业务接口开始排队 → 整个应用不可用。

独立线程池把故障域锁死在 `/mcp` 端点内。

### 调参

| 场景 | 配置 |
|---|---|
| 快速查询（<1s） | `tool-timeout: 10s`, `pool-size: 4` |
| 有聚合查询（几秒） | `tool-timeout: 30s`, `pool-size: 8` |
| 有重计算（几十秒） | `tool-timeout: 120s`, `pool-size: 4` |

`pool-size` 不超过 CPU 核数 × 2，除非工具确实全是 IO 密集。

---

## 灰度上线

**1. 先 `enabled: false` 上线**

代码进包、自动配置不生效。观察一个发布周期，确认无副作用。

**2. 打开，不配 token，只绑内网**

```yaml
spring:
  ai:
    mcp:
      server:
        enabled: true
server:
  address: 127.0.0.1        # 或内网网卡
```

用 `curl` 验证 `tools/list` 返回正常。

**3. 配 token，开给指定客户端**

```yaml
mcp:
  ext:
    auth-token: ${MCP_TOKEN}
```

**4. 观察三个指标**

- 工具调用耗时（`log.fine` 里的 ms）
- `isError=true` 的比例
- 单个请求的响应字节数（是否频繁触发 truncation 警告）

---

## 上线前必查

| 检查 | 为什么 |
|---|---|
| `spring.factories` 是**追加**不是覆盖 | 覆盖会导致其他自动配置全失效 |
| Tomcat 线程池是否够 | MCP 请求与普通 HTTP 共享 `server.tomcat.threads.max`（默认 200），长查询会占线程 |
| 工具方法是否线程安全 | 单例 Bean 会被并发调用 |

---

## 回滚

删 `spring.factories` 里那一行，或设 `spring.ai.mcp.server.enabled: false`。

无需改代码、无需重启其他组件。
