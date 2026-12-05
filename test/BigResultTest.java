import com.example.mcp.annotation.McpTool;
import com.example.mcp.annotation.McpToolParam;
import com.example.mcp.config.McpToolRegistrar;
import com.example.mcp.core.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 大结果验证：流式限长序列化的行为与开销。
 */
public class BigResultTest {

    public static class BigTool {

        @McpTool(name = "big_rows", description = "返回大量行，用于压测结果序列化")
        public List<Map<String, Object>> bigRows(
                @McpToolParam(description = "行数") int n) {
            List<Map<String, Object>> list = new ArrayList<Map<String, Object>>(n);
            for (int i = 0; i < n; i++) {
                Map<String, Object> r = new LinkedHashMap<String, Object>();
                r.put("id", i);
                r.put("title", "示例新闻标题 " + i + "-ABCDEFGHIJ");
                r.put("source", "示例来源");
                r.put("publishedAt", "2026-12-06T07:00:00+08:00");
                r.put("category", "tech");
                list.add(r);
            }
            return list;
        }

        @McpTool(name = "big_string", description = "返回一个超长字符串")
        public String bigString(@McpToolParam(description = "字符数") int n) {
            StringBuilder sb = new StringBuilder(n);
            for (int i = 0; i < n; i++) {
                sb.append((char) ('a' + (i % 26)));
            }
            return sb.toString();
        }
    }

    public static void main(String[] args) {
        System.out.println("堆上限: " + (Runtime.getRuntime().maxMemory() / 1024 / 1024) + " MB");

        // 1) 5 万行（约 4.5MB），上限 8MB → 应完整通过
        run("case1 50000 行 @ 8MB 上限", 8 * 1024 * 1024, "big_rows", 50000);

        // 2) 5 万行（约 4.5MB），上限 1MB → 应截断到 1MB
        run("case2 50000 行 @ 1MB 上限", 1024 * 1024, "big_rows", 50000);

        // 3) 10 万行（约 9MB），上限 8MB → 应截断，证明超大数据不爆堆
        run("case3 100000 行 @ 8MB 上限", 8 * 1024 * 1024, "big_rows", 100000);

        // 4) 字符串返回值 6MB，上限 1MB → 应截断
        run("case4 6MB 字符串 @ 1MB 上限", 1024 * 1024, "big_string", 6 * 1024 * 1024);
    }

    private static void run(String label, int limit, String tool, int arg) {
        ToolRegistry reg = new ToolRegistry(new ObjectMapper(), limit);
        new McpToolRegistrar(reg).postProcessAfterInitialization(new BigTool(), "big");

        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put(tool.equals("big_rows") ? "n" : "n", Integer.valueOf(arg));

        Runtime rt = Runtime.getRuntime();
        System.gc();
        long before = rt.totalMemory() - rt.freeMemory();

        long t0 = System.currentTimeMillis();
        Map<String, Object> r = reg.call(tool, a);
        long ms = System.currentTimeMillis() - t0;

        long after = rt.totalMemory() - rt.freeMemory();
        String text = extract(r);

        System.out.println();
        System.out.println("--- " + label + " ---");
        System.out.println("  输出字节数        : " + text.getBytes(StandardCharsets.UTF_8).length);
        System.out.println("  输出字符数        : " + text.length());
        System.out.println("  是否截断          : " + text.contains("[MCP truncation]"));
        System.out.println("  耗时              : " + ms + " ms");
        System.out.println("  堆增长(粗略,含Result) : " + ((after - before) / 1024) + " KB");
    }

    @SuppressWarnings("unchecked")
    private static String extract(Map<String, Object> r) {
        List<Map<String, Object>> content = (List<Map<String, Object>>) r.get("content");
        return String.valueOf(content.get(0).get("text"));
    }
}
