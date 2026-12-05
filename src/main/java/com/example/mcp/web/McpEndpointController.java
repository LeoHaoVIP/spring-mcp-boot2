package com.example.mcp.web;

import com.example.mcp.config.McpExtProperties;
import com.example.mcp.core.McpServer;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MCP 端点。Streamable HTTP，纯 JSON 响应模式。
 *
 * <p>路径取自 spring.ai.mcp.server.streamable-http.mcp-endpoint（官方属性名），
 * 默认 /mcp。
 *
 * <p>客户端配置示例：
 * <pre>
 *   URL: http://host:8080/mcp
 *   Header: Authorization: Bearer &lt;token&gt;
 * </pre>
 */
@RestController
public class McpEndpointController {

    private final McpServer server;
    private final McpExtProperties ext;

    public McpEndpointController(McpServer server, McpExtProperties ext) {
        this.server = server;
        this.ext = ext;
    }

    @PostMapping("${spring.ai.mcp.server.streamable-http.mcp-endpoint:/mcp}")
    public ResponseEntity<Map<String, Object>> handle(
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = "Authorization", required = false) String authorization) {

        if (!authorized(authorization)) {
            return ResponseEntity.status(401).body(unauthorized(body));
        }

        Map<String, Object> response = server.handle(body);
        if (response == null) {
            // notifications/* 不回包
            return ResponseEntity.accepted().build();
        }
        return ResponseEntity.ok(response);
    }

    private boolean authorized(String authorization) {
        String token = ext.getAuthToken();
        if (token == null || token.trim().isEmpty()) {
            return true;   // 未配置令牌则不校验（仅限内网调试）
        }
        return constantTimeEquals("Bearer " + token, authorization);
    }

    /** 定长比较，避免通过响应时间推断令牌前缀。 */
    private static boolean constantTimeEquals(String expected, String actual) {
        if (actual == null) {
            return false;
        }
        if (expected.length() != actual.length()) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < expected.length(); i++) {
            diff |= expected.charAt(i) ^ actual.charAt(i);
        }
        return diff == 0;
    }

    private Map<String, Object> unauthorized(Map<String, Object> body) {
        Map<String, Object> err = new LinkedHashMap<String, Object>();
        err.put("code", Integer.valueOf(-32001));
        err.put("message", "Unauthorized: invalid or missing bearer token");

        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("jsonrpc", "2.0");
        m.put("id", body == null ? null : body.get("id"));
        m.put("error", err);
        return m;
    }
}
