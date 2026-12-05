package com.example.mcp.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 服务端配置。前缀与 Spring AI 官方完全一致（spring.ai.mcp.server），
 * 属性名也一致，迁到 Java 21 项目时 yml 不用改。
 *
 * <pre>
 * spring:
 *   ai:
 *     mcp:
 *       server:
 *         enabled: true
 *         name: situation-awareness
 *         version: 1.0.0
 *         streamable-http:
 *           mcp-endpoint: /mcp
 * </pre>
 *
 * <p>本实现只覆盖官方属性中的三项（enabled / name / version）和端点路径
 * （streamable-http.mcp-endpoint）。官方另有 30 余项（protocol、type、
 * capabilities.*、*-change-notification、request-timeout 等），这里未实现，
 * 配置了也不会生效——迁移时按官方文档补齐即可。
 *
 * <p>自定义扩展（auth-token、max-result-chars）不在本类，见 {@link McpExtProperties}。
 */
@ConfigurationProperties(prefix = "spring.ai.mcp.server")
public class McpServerProperties {

    /** 总开关。false 时不注册 MCP 端点。默认 true，与官方一致。 */
    private boolean enabled = true;

    /** 服务名，出现在 initialize 响应的 serverInfo.name。官方默认 mcp-server。 */
    private String name = "mcp-server";

    /** 版本号。官方默认 1.0.0。 */
    private String version = "1.0.0";

    /** Streamable HTTP 传输配置。 */
    private StreamableHttp streamableHttp = new StreamableHttp();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public StreamableHttp getStreamableHttp() {
        return streamableHttp;
    }

    public void setStreamableHttp(StreamableHttp streamableHttp) {
        this.streamableHttp = streamableHttp;
    }

    /** 与官方 spring.ai.mcp.server.streamable-http.* 对齐。 */
    public static class StreamableHttp {

        /** 端点路径。官方默认 /mcp。 */
        private String mcpEndpoint = "/mcp";

        public String getMcpEndpoint() {
            return mcpEndpoint;
        }

        public void setMcpEndpoint(String mcpEndpoint) {
            this.mcpEndpoint = mcpEndpoint;
        }
    }
}
