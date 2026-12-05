import com.example.mcp.config.McpToolRegistrar;
import com.example.mcp.core.McpServer;
import com.example.mcp.core.ToolRegistry;
import com.example.mcp.example.DemoTools;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 不依赖 Spring 容器的端到端验证：
 * 注册 -> tools/list -> tools/call -> 参数类型转换 -> 错误处理
 */
public class TestRunner {

    private static final ObjectMapper OM = new ObjectMapper();

    public static void main(String[] args) throws Exception {
        ToolRegistry registry = new ToolRegistry(OM, 100000);
        new McpToolRegistrar(registry).postProcessAfterInitialization(new DemoTools(), "demoTools");
        McpServer server = new McpServer(registry, "situation-awareness", "1.0.0");

        System.out.println("### 已注册工具数: " + registry.size());

        print("1. initialize", server.handle(rpc(1, "initialize", params("protocolVersion", "2025-03-26"))));
        print("2. tools/list", server.handle(rpc(2, "tools/list", null)));

        print("3. tools/call count_targets(type=ship)", server.handle(rpc(3, "tools/call",
                params("name", "count_targets",
                       "arguments", params("type", "ship")))));

        print("4. tools/call nearest_to_coast(默认参数)", server.handle(rpc(4, "tools/call",
                params("name", "nearest_to_coast",
                       "arguments", params()))));

        print("5. tools/call get_track(字符串数字需转 int)", server.handle(rpc(5, "tools/call",
                params("name", "get_track",
                       "arguments", params("targetId", "413123456", "hours", "2",
                                           "maxPoints", 300)))));

        print("6. 缺必填参数", server.handle(rpc(6, "tools/call",
                params("name", "get_track", "arguments", params("hours", 1)))));

        print("7. 未知工具", server.handle(rpc(7, "tools/call",
                params("name", "no_such_tool", "arguments", params()))));

        print("8. 未知方法", server.handle(rpc(8, "no/such/method", null)));

        Object notify = server.handle(rpc(null, "notifications/initialized", params()));
        System.out.println("\n### 9. notification 返回: " + (notify == null ? "null（正确，不回包）" : notify));
    }

    private static Map<String, Object> rpc(Object id, String method, Map<String, Object> p) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("jsonrpc", "2.0");
        m.put("id", id);
        m.put("method", method);
        if (p != null) {
            m.put("params", p);
        }
        return m;
    }

    private static Map<String, Object> params(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static void print(String label, Object obj) throws Exception {
        System.out.println("\n=== " + label + " ===");
        System.out.println(OM.writerWithDefaultPrettyPrinter().writeValueAsString(obj));
    }
}
