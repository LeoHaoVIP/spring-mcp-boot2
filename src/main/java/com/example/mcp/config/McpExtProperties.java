package com.example.mcp.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 本实现在官方配置之外增加的扩展项。
 *
 * <p><b>故意使用独立前缀 {@code mcp.ext}，不放进 {@code spring.ai.mcp.server}。</b>
 * 原因：官方没有这些属性。如果伪装成官方属性（例如
 * {@code spring.ai.mcp.server.auth-token}），将来迁到真正的 Spring AI 时，
 * Boot 会静默忽略未知 key——端点就变成无认证裸奔，而且不会有任何报错。
 *
 * <pre>
 * mcp:
 *   ext:
 *     auth-token: ${MCP_TOKEN:}
 *     max-result-bytes: 8388608
 *     tool-timeout: 30s
 *     tool-pool-size: 8
 *     tool-queue-capacity: 100
 * </pre>
 */
@ConfigurationProperties(prefix = "mcp.ext")
public class McpExtProperties {

    /**
     * 访问令牌。非空时要求请求头 Authorization: Bearer &lt;token&gt;。
     * 生产必须设置——不设等于把内部 Service 暴露给整个内网。
     */
    private String authToken = "";

    /**
     * 单次工具返回结果的字节上限（UTF-8 序列化后）。默认 8MB。
     * 序列化是流式的，峰值内存是这个值。
     */
    private int maxResultBytes = 8 * 1024 * 1024;

    /**
     * 单次工具调用的超时。默认 30s。
     *
     * <p>超时后请求方立即拿到 isError=true，Tomcat 线程被释放。
     * <b>但工具线程本身不会被强制杀死</b>——只发中断信号。
     * JDBC 通常不响应中断，所以超时的查询会在后台跑完（结果丢弃）。
     *
     * <p>设为 0 表示不限制（完全同步调用，占用 Tomcat 线程直到结束）。
     */
    private Duration toolTimeout = Duration.ofSeconds(30);

    /**
     * 工具执行的线程池大小。默认 8。
     *
     * <p>这是故障隔离的关键：工具线程池独立于 Tomcat 线程池。
     * 即使 8 个工具全部卡死，主业务接口照常响应。
     */
    private int toolPoolSize = 8;

    /**
     * 工具线程池的等待队列容量。默认 100。
     *
     * <p>池满且队列满时，新请求立即被拒绝（isError=true），不排队、不阻塞。
     */
    private int toolQueueCapacity = 100;

    public String getAuthToken() {
        return authToken;
    }

    public void setAuthToken(String authToken) {
        this.authToken = authToken;
    }

    public int getMaxResultBytes() {
        return maxResultBytes;
    }

    public void setMaxResultBytes(int maxResultBytes) {
        this.maxResultBytes = maxResultBytes;
    }

    public Duration getToolTimeout() {
        return toolTimeout;
    }

    public void setToolTimeout(Duration toolTimeout) {
        this.toolTimeout = toolTimeout;
    }

    public int getToolPoolSize() {
        return toolPoolSize;
    }

    public void setToolPoolSize(int toolPoolSize) {
        this.toolPoolSize = toolPoolSize;
    }

    public int getToolQueueCapacity() {
        return toolQueueCapacity;
    }

    public void setToolQueueCapacity(int toolQueueCapacity) {
        this.toolQueueCapacity = toolQueueCapacity;
    }
}
