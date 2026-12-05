package com.example.mcp.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * MCP 协议分发：JSON-RPC 2.0 方法路由。
 *
 * <p>实现了最小可用集：initialize / ping / tools/list / tools/call
 * + notifications/* 静默接收。
 *
 * <p>传输层用 Streamable HTTP（2025-03-26）的纯 JSON 模式：
 * 不返回 SSE，规范允许服务器自行在 json / text/event-stream 中选择。
 */
public class McpServer {

    private static final Logger log = Logger.getLogger(McpServer.class.getName());
    private static final String DEFAULT_PROTOCOL_VERSION = "2025-03-26";

    private final ToolRegistry registry;
    private final String serverName;
    private final String serverVersion;

    public McpServer(ToolRegistry registry, String serverName, String serverVersion) {
        this.registry = registry;
        this.serverName = serverName;
        this.serverVersion = serverVersion;
    }

    /**
     * 处理一条 JSON-RPC 消息。返回 null 表示这是通知，不需要响应体。
     */
    public Map<String, Object> handle(Map<String, Object> req) {
        if (req == null) {
            return error(null, -32600, "Invalid Request");
        }
        Object id = req.get("id");
        String method = str(req.get("method"));
        Map<String, Object> params = asMap(req.get("params"));

        if (method == null) {
            return error(id, -32600, "Invalid Request: missing method");
        }

        try {
            if ("initialize".equals(method)) {
                return ok(id, initialize(params));
            }
            if ("ping".equals(method)) {
                return ok(id, new LinkedHashMap<String, Object>());
            }
            if ("tools/list".equals(method)) {
                return ok(id, toolsList());
            }
            if ("tools/call".equals(method)) {
                return ok(id, toolsCall(params));
            }
            if (method.startsWith("notifications/")) {
                return null;   // 通知不回包
            }
            return error(id, -32601, "Method not found: " + method);
        } catch (McpException e) {
            return error(id, e.getCode(), e.getMessage());
        } catch (RuntimeException e) {
            log.severe("MCP dispatch failed: " + e);
            return error(id, -32603, "Internal error: " + e.getMessage());
        }
    }

    private Map<String, Object> initialize(Map<String, Object> params) {
        String clientVersion = str(params.get("protocolVersion"));

        Map<String, Object> toolsCap = new LinkedHashMap<String, Object>();
        toolsCap.put("listChanged", Boolean.FALSE);

        Map<String, Object> capabilities = new LinkedHashMap<String, Object>();
        capabilities.put("tools", toolsCap);

        Map<String, Object> serverInfo = new LinkedHashMap<String, Object>();
        serverInfo.put("name", serverName);
        serverInfo.put("version", serverVersion);

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("protocolVersion",
                clientVersion == null ? DEFAULT_PROTOCOL_VERSION : clientVersion);
        result.put("capabilities", capabilities);
        result.put("serverInfo", serverInfo);
        return result;
    }

    private Map<String, Object> toolsList() {
        List<Map<String, Object>> tools = registry.list();
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("tools", tools);
        return result;
    }

    private Map<String, Object> toolsCall(Map<String, Object> params) {
        String name = str(params.get("name"));
        if (name == null) {
            throw new McpException(-32602, "Invalid params: missing tool name");
        }
        Map<String, Object> args = asMap(params.get("arguments"));
        return registry.call(name, args);
    }

    private static Map<String, Object> ok(Object id, Object result) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("jsonrpc", "2.0");
        m.put("id", id);
        m.put("result", result);
        return m;
    }

    private static Map<String, Object> error(Object id, int code, String message) {
        Map<String, Object> err = new LinkedHashMap<String, Object>();
        err.put("code", Integer.valueOf(code));
        err.put("message", message);

        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("jsonrpc", "2.0");
        m.put("id", id);
        m.put("error", err);
        return m;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        if (o instanceof Map) {
            return (Map<String, Object>) o;
        }
        return new LinkedHashMap<String, Object>();
    }
}
