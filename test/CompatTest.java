import com.example.mcp.annotation.McpTool;
import com.example.mcp.annotation.McpToolParam;
import com.example.mcp.config.McpToolRegistrar;
import com.example.mcp.core.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 兼容性：泛型桥接方法、重载、Error、同类多实例、陌生 Bean。
 * 目的是"不重复注册、不崩、不误报"。
 */
public class CompatTest {

    // ---- 1. 泛型接口实现会产生 bridge method ----
    public static class User {
        public String name;
    }

    public interface Repo<T> {
        T save(T t);
    }

    public static class UserRepo implements Repo<User> {
        @McpTool(name = "save_user", description = "保存用户")
        public User save(@McpToolParam(description = "用户") User u) {
            return u;
        }
    }

    // ---- 2. 重载方法，都没写 name ----
    public static class Overloaded {
        @McpTool(description = "按 id 查")
        public String find(@McpToolParam(description = "id") String id) {
            return "by-id:" + id;
        }

        @McpTool(description = "按名称查")
        public String find(@McpToolParam(description = "名称") String name,
                           @McpToolParam(description = "城市") String city) {
            return "by-name:" + name + "@" + city;
        }
    }

    // ---- 3. 抛 Error ----
    public static class ErrorTool {
        @McpTool(name = "deep_recursion", description = "递归到栈溢出")
        public int deep(@McpToolParam(description = "n") int n) {
            return deep(n + 1);
        }
    }

    // ---- 4. 同类多实例（prototype） ----
    public static class StatefulTool {
        private final String id;

        public StatefulTool(String id) {
            this.id = id;
        }

        @McpTool(name = "who", description = "返回实例 ID")
        public String who() {
            return "instance=" + id;
        }
    }

    // ---- 5. 没有注解的普通 Bean ----
    public static class PlainBean {
        public String a() {
            return "a";
        }

        public String b(String x) {
            return x;
        }
    }

    public static void main(String[] args) {
        int problems = 0;

        // 1. bridge method 不应导致重复注册
        ToolRegistry r1 = new ToolRegistry(new ObjectMapper(), 100000);
        new McpToolRegistrar(r1).postProcessAfterInitialization(new UserRepo(), "userRepo");
        System.out.println("1. 泛型实现注册数 = " + r1.size() + (r1.size() == 1 ? "  ✅ 未重复" : "  ❌ 重复注册"));
        problems += (r1.size() == 1 ? 0 : 1);

        // 2. 重载同名应覆盖并保留一个
        ToolRegistry r2 = new ToolRegistry(new ObjectMapper(), 100000);
        new McpToolRegistrar(r2).postProcessAfterInitialization(new Overloaded(), "ov");
        System.out.println("2. 重载方法注册数 = " + r2.size()
                + (r2.size() == 1 ? "  ✅ 已按名覆盖" : "  ⚠️ " + r2.size() + " 个"));
        problems += (r2.size() == 1 ? 0 : 1);

        // 3. Error（栈溢出）应被包装成 isError，不向外抛
        ToolRegistry r3 = new ToolRegistry(new ObjectMapper(), 100000);
        new McpToolRegistrar(r3).postProcessAfterInitialization(new ErrorTool(), "err");
        try {
            Map<String, Object> res = r3.call("deep_recursion", one("n", Integer.valueOf(0)));
            boolean isError = Boolean.TRUE.equals(res.get("isError"));
            String text = extract(res);
            System.out.println("3. 栈溢出返回 isError=" + isError + "  msg="
                    + (text.length() > 80 ? text.substring(0, 80) + "..." : text)
                    + (isError ? "  ✅ 未逃逸" : "  ❌ 未捕获"));
            problems += (isError ? 0 : 1);
        } catch (Throwable t) {
            System.out.println("3. 栈溢出逃逸出 registry: " + t.getClass().getName() + "  ❌");
            problems++;
        }

        // 4. 同类两个实例：只注册一次（这是设计取舍，要确认不会重复）
        ToolRegistry r4 = new ToolRegistry(new ObjectMapper(), 100000);
        McpToolRegistrar reg4 = new McpToolRegistrar(r4);
        reg4.postProcessAfterInitialization(new StatefulTool("A"), "tA");
        reg4.postProcessAfterInitialization(new StatefulTool("B"), "tB");
        System.out.println("4. 同类两实例注册数 = " + r4.size()
                + "  (设计上同类只扫一次，保留首个实例)");

        // 5. 无注解 Bean：不应注册、不应报错
        ToolRegistry r5 = new ToolRegistry(new ObjectMapper(), 100000);
        new McpToolRegistrar(r5).postProcessAfterInitialization(new PlainBean(), "plain");
        System.out.println("5. 无注解 Bean 注册数 = " + r5.size()
                + (r5.size() == 0 ? "  ✅ 无副作用" : "  ❌"));
        problems += (r5.size() == 0 ? 0 : 1);

        // 6. 大量陌生 Bean：模拟扫描生产容器
        ToolRegistry r6 = new ToolRegistry(new ObjectMapper(), 100000);
        McpToolRegistrar reg6 = new McpToolRegistrar(r6);
        long t0 = System.currentTimeMillis();
        int n = 2000;
        for (int i = 0; i < n; i++) {
            reg6.postProcessAfterInitialization(new PlainBean(), "p" + i);
        }
        long ms = System.currentTimeMillis() - t0;
        System.out.println("6. 扫描 " + n + " 个无注解 Bean: " + ms + " ms  "
                + (ms < 2000 ? "✅" : "⚠️ 偏慢"));
        problems += (ms < 2000 ? 0 : 1);

        System.out.println();
        System.out.println(problems == 0 ? "=== 兼容性全部通过 ===" : "=== " + problems + " 项需要关注 ===");
        if (problems > 0) {
            System.exit(1);
        }
    }

    private static Map<String, Object> one(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    @SuppressWarnings("unchecked")
    private static String extract(Map<String, Object> r) {
        List<Map<String, Object>> c = (List<Map<String, Object>>) r.get("content");
        return String.valueOf(c.get(0).get("text"));
    }
}
