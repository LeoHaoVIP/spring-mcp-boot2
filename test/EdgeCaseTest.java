import com.example.mcp.annotation.McpTool;
import com.example.mcp.annotation.McpToolParam;
import com.example.mcp.config.McpToolRegistrar;
import com.example.mcp.core.SchemaGenerator;
import com.example.mcp.core.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 边界用例：循环引用、BigDecimal、char、Optional、void、private 方法。
 * 修复前后各跑一次，对比结果。
 */
public class EdgeCaseTest {

    public static class Node {
        public String id;
        public Node parent;
    }

    public static class Toolbox {

        @McpTool(name = "big", description = "BigDecimal 参数")
        public String big(@McpToolParam(description = "金额") BigDecimal amount) {
            return "BigDecimal=" + amount.toPlainString();
        }

        @McpTool(name = "ch", description = "char 参数")
        public String ch(@McpToolParam(description = "字符") char c) {
            return "char=[" + c + "]";
        }

        @McpTool(name = "opt", description = "Optional 参数")
        public String opt(@McpToolParam(description = "可选值", required = false) Optional<String> v) {
            return "Optional=" + v.orElse("none");
        }

        @McpTool(name = "noret", description = "无返回值")
        public void noret() {
        }

        @McpTool(name = "priv", description = "私有方法")
        private String priv() {
            return "private-should-not-register";
        }
    }

    public static void main(String[] args) {
        int failed = 0;

        // 1. 循环引用（A -> B -> A）
        try {
            Map<String, Object> s = SchemaGenerator.forType(Node.class, Node.class);
            System.out.println("1. cyclic schema       : OK  " + s);
        } catch (StackOverflowError e) {
            System.out.println("1. cyclic schema       : FAIL StackOverflowError");
            failed++;
        }

        ToolRegistry reg = new ToolRegistry(new ObjectMapper(), 10000);
        new McpToolRegistrar(reg).postProcessAfterInitialization(new Toolbox(), "tb");
        boolean sizeOk = reg.size() == 4;
        System.out.println("2. registered tools    : " + reg.size() + "  (期望 4：big/ch/opt/noret)"
                + (sizeOk ? "" : "  ❌"));
        if (!sizeOk) {
            failed++;
        }

        String r3 = call(reg, "big", "amount", Double.valueOf(123.45));
        System.out.println("3. big(Double 123.45)  : " + r3);
        if (!r3.startsWith("ok ")) {
            failed++;
        }

        String r4 = call(reg, "ch", "c", "Z");
        System.out.println("4. ch(\"Z\")             : " + r4);
        if (!r4.startsWith("ok ")) {
            failed++;
        }

        String r5 = call(reg, "opt", "v", "hello");
        System.out.println("5. opt(\"hello\")        : " + r5);
        if (!r5.startsWith("ok ")) {
            failed++;
        }

        String r6 = call(reg, "opt");
        System.out.println("6. opt(缺省)           : " + r6);
        if (!r6.startsWith("ok ")) {
            failed++;
        }

        String r7 = call(reg, "noret");
        System.out.println("7. noret()             : " + r7);
        if (!r7.startsWith("ok ")) {
            failed++;
        }

        if (failed > 0) {
            System.out.println("=== " + failed + " 项失败 ===");
            System.exit(1);
        }
    }

    private static String call(ToolRegistry reg, String tool, Object... kv) {
        Map<String, Object> args = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            args.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        try {
            Map<String, Object> r = reg.call(tool, args);
            Object err = r.get("isError");
            @SuppressWarnings("unchecked")
            java.util.List<Map<String, Object>> content =
                    (java.util.List<Map<String, Object>>) r.get("content");
            String text = String.valueOf(content.get(0).get("text"));
            return (Boolean.TRUE.equals(err) ? "ERROR " : "ok ") + text;
        } catch (RuntimeException e) {
            return "EXCEPTION " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }
}
