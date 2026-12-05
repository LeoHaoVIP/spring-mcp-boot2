import com.example.mcp.annotation.McpTool;
import com.example.mcp.annotation.McpToolParam;
import com.example.mcp.config.McpToolRegistrar;
import com.example.mcp.core.McpServer;
import com.example.mcp.core.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 临界值与并发：目标是不崩、不脏、不泄漏。
 */
public class StressTest {

    private static int failed = 0;

    public static class T {

        @McpTool(name = "echo_int", description = "回显整数")
        public String echoInt(@McpToolParam(description = "整数") Integer v) {
            return "v=" + v;
        }

        @McpTool(name = "echo_long", description = "回显长整数")
        public String echoLong(@McpToolParam(description = "长整数") Long v) {
            return "v=" + v;
        }

        @McpTool(name = "echo_str", description = "回显字符串")
        public String echoStr(@McpToolParam(description = "字符串") String v) {
            return "len=" + v.length() + ",cp=" + v.codePointCount(0, v.length());
        }

        @McpTool(name = "empty_list", description = "空列表")
        public List<Map<String, Object>> emptyList() {
            return new ArrayList<Map<String, Object>>();
        }

        @McpTool(name = "ret_null", description = "返回 null")
        public Object retNull() {
            return null;
        }

        @McpTool(name = "boom", description = "抛异常")
        public String boom() {
            throw new IllegalStateException("boom");
        }

        @McpTool(name = "big_str", description = "指定长度的字符串")
        public String bigStr(@McpToolParam(description = "长度") int n) {
            StringBuilder sb = new StringBuilder(n);
            for (int i = 0; i < n; i++) {
                sb.append('a');
            }
            return sb.toString();
        }

        @McpTool(name = "cn_str", description = "指定个数的中文字")
        public String cnStr(@McpToolParam(description = "个数") int n) {
            StringBuilder sb = new StringBuilder(n);
            for (int i = 0; i < n; i++) {
                sb.append('中');
            }
            return sb.toString();
        }
    }

    public static void main(String[] args) throws Exception {
        testNumericBoundaries();
        testStringBoundaries();
        testTruncationBoundary();
        testEmptyAndNull();
        testExceptionPaths();
        testMalformedRequests();
        testConcurrency();

        System.out.println();
        System.out.println(failed == 0 ? "=== 全部通过 ===" : "=== 有 " + failed + " 项失败 ===");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ---------------- 数值边界 ----------------
    private static void testNumericBoundaries() {
        ToolRegistry reg = newRegistry(100000);
        eq("int MAX", "v=2147483647", call(reg, "echo_int", "v", Integer.valueOf(Integer.MAX_VALUE)));
        eq("int MIN", "v=-2147483648", call(reg, "echo_int", "v", Integer.valueOf(Integer.MIN_VALUE)));
        eq("int 0", "v=0", call(reg, "echo_int", "v", Integer.valueOf(0)));
        eq("int 负数", "v=-1", call(reg, "echo_int", "v", Integer.valueOf(-1)));
        eq("int 字符串", "v=42", call(reg, "echo_int", "v", "42"));
        eq("int 小数截断", "v=42", call(reg, "echo_int", "v", Double.valueOf(42.9)));
        eq("long MAX", "v=9223372036854775807", call(reg, "echo_long", "v", Long.valueOf(Long.MAX_VALUE)));
        eq("long MIN", "v=-9223372036854775808", call(reg, "echo_long", "v", Long.valueOf(Long.MIN_VALUE)));
    }

    // ---------------- 字符串边界 ----------------
    private static void testStringBoundaries() {
        ToolRegistry reg = newRegistry(100000);
        eq("空串", "len=0,cp=0", call(reg, "echo_str", "v", ""));
        eq("单字符", "len=1,cp=1", call(reg, "echo_str", "v", "a"));
        eq("中文", "len=1,cp=1", call(reg, "echo_str", "v", "中"));
        eq("emoji(代理对)", "len=2,cp=1", call(reg, "echo_str", "v", "\uD83D\uDE00"));
        eq("控制字符", "len=1,cp=1", call(reg, "echo_str", "v", "\u0000"));
        eq("换行", "len=1,cp=1", call(reg, "echo_str", "v", "\n"));
    }

    // ---------------- 截断边界 ----------------
    private static void testTruncationBoundary() {
        // 100 字节上限
        int limit = 100;

        ToolRegistry r1 = newRegistry(limit);
        String exact = call(r1, "big_str", "n", Integer.valueOf(99));
        eq("99 字节 @ 100 上限：不截断", false, exact.contains("[MCP truncation]"));
        eq("99 字节长度", 99, exact.length());

        String over = call(r1, "big_str", "n", Integer.valueOf(101));
        eq("101 字节 @ 100 上限：截断", true, over.contains("[MCP truncation]"));
        eq("101 字节截断后主体长度", 100, over.indexOf("[MCP truncation]") - 2);

        // 中文：3 字节/字，上限 10 → 最多 3 个字
        ToolRegistry r2 = newRegistry(10);
        String cn3 = call(r2, "cn_str", "n", Integer.valueOf(3));   // 9 字节
        eq("3 个中文 @ 10 字节：不截断", false, cn3.contains("[MCP truncation]"));
        eq("3 个中文长度", 3, cn3.length());

        String cn4 = call(r2, "cn_str", "n", Integer.valueOf(4));   // 12 字节
        eq("4 个中文 @ 10 字节：截断", true, cn4.contains("[MCP truncation]"));
        String body = cn4.substring(0, cn4.indexOf("[MCP truncation]") - 2);
        eq("截断后仍是完整中文", true, body.equals("中中中"));
        eq("截断后无乱码", true, !body.contains("\uFFFD"));
    }

    // ---------------- 空与 null ----------------
    private static void testEmptyAndNull() {
        ToolRegistry reg = newRegistry(100000);
        eq("空列表", "[]", call(reg, "empty_list"));
        eq("返回 null", "ok", call(reg, "ret_null"));
        eq("无参工具", "[]", call(reg, "empty_list"));
    }

    // ---------------- 异常路径 ----------------
    private static void testExceptionPaths() {
        ToolRegistry reg = newRegistry(100000);
        String boom = call(reg, "boom");
        eq("业务异常转 isError", true, boom.startsWith("isError=true"));
        eq("异常信息保留", true, boom.contains("IllegalStateException") && boom.contains("boom"));

        Map<String, Object> missing = new LinkedHashMap<String, Object>();
        try {
            reg.call("echo_str", missing);
            eq("缺必填参数抛协议错误", "-32602", "no-exception");
        } catch (com.example.mcp.core.McpException e) {
            eq("缺必填参数抛协议错误", "-32602", String.valueOf(e.getCode()));
        }
    }

    // ---------------- 畸形请求 ----------------
    private static void testMalformedRequests() {
        ToolRegistry reg = newRegistry(100000);
        McpServer server = new McpServer(reg, "t", "1.0");

        eq("null 请求", true, String.valueOf(server.handle(null)).contains("-32600"));
        eq("缺 method", true, String.valueOf(server.handle(new LinkedHashMap<String, Object>()))
                .contains("-32600"));
        eq("未知方法", true, String.valueOf(server.handle(rpc("x/y/z")))
                .contains("-32601"));
        eq("params 为数组", true, String.valueOf(callRpc(server, "tools/call", "not-a-map"))
                .contains("-32602"));
        eq("tools/call 缺 name", true, String.valueOf(callRpc(server, "tools/call", null))
                .contains("-32602"));
        eq("id 为对象", true, String.valueOf(server.handle(rpcWithId("ping", new LinkedHashMap<String, Object>())))
                .contains("result"));
        Object notify = server.handle(rpc("notifications/initialized"));
        eq("notification 不回包", null, notify);
    }

    // ---------------- 并发 ----------------
    private static void testConcurrency() throws Exception {
        final ToolRegistry reg = newRegistry(100000);
        final int threads = 50;
        final int perThread = 200;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        final CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<Future<Integer>>();

        for (int t = 0; t < threads; t++) {
            futures.add(pool.submit(() -> {
                start.await();
                int ok = 0;
                for (int i = 0; i < perThread; i++) {
                    Map<String, Object> r = reg.call("echo_str", one("v", "x" + i));
                    if (Boolean.FALSE.equals(r.get("isError"))) {
                        ok++;
                    }
                }
                return Integer.valueOf(ok);
            }));
        }

        long t0 = System.currentTimeMillis();
        start.countDown();
        int total = 0;
        for (Future<Integer> f : futures) {
            total += f.get(120, TimeUnit.SECONDS).intValue();
        }
        pool.shutdownNow();
        long ms = System.currentTimeMillis() - t0;

        eq("并发 " + (threads * perThread) + " 次全部成功", threads * perThread, total);
        System.out.println("  并发耗时: " + ms + " ms  (" + (threads * perThread * 1000L / Math.max(ms, 1)) + " 次/秒)");
    }

    // ---------------- helpers ----------------
    private static ToolRegistry newRegistry(int limit) {
        ToolRegistry reg = new ToolRegistry(new ObjectMapper(), limit);
        new McpToolRegistrar(reg).postProcessAfterInitialization(new T(), "t");
        return reg;
    }

    private static String call(ToolRegistry reg, String tool, Object... kv) {
        Map<String, Object> r = reg.call(tool, one(kv));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> content = (List<Map<String, Object>>) r.get("content");
        String text = String.valueOf(content.get(0).get("text"));
        return Boolean.TRUE.equals(r.get("isError")) ? "isError=true " + text : text;
    }

    private static Map<String, Object> one(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static Map<String, Object> rpc(String method) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("jsonrpc", "2.0");
        m.put("id", Integer.valueOf(1));
        m.put("method", method);
        return m;
    }

    private static Map<String, Object> rpcWithId(String method, Object id) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("jsonrpc", "2.0");
        m.put("id", id);
        m.put("method", method);
        return m;
    }

    private static Object callRpc(McpServer s, String method, Object params) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("jsonrpc", "2.0");
        m.put("id", Integer.valueOf(2));
        m.put("method", method);
        m.put("params", params);
        return s.handle(m);
    }

    private static void eq(String label, Object expected, Object actual) {
        boolean ok;
        if (expected == null) {
            ok = actual == null;
        } else {
            ok = expected.equals(actual);
        }
        if (!ok) {
            failed++;
            System.out.println("[FAIL] " + label + "\n       期望: " + expected + "\n       实际: " + actual);
        } else {
            System.out.println("[ ok ] " + label);
        }
    }
}
