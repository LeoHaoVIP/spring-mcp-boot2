import com.example.mcp.annotation.McpTool;
import com.example.mcp.annotation.McpToolParam;
import com.example.mcp.config.McpToolRegistrar;
import com.example.mcp.core.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 超时与线程池饱和。
 */
public class TimeoutTest {

    public static class Slow {
        @McpTool(name = "slow", description = "睡眠指定毫秒")
        public String slow(@McpToolParam(description = "毫秒") int ms) throws InterruptedException {
            Thread.sleep(ms);
            return "slept " + ms;
        }
    }

    public static void main(String[] args) throws Exception {
        int problems = 0;

        // ---- 1. 超时：工具睡 2s，超时 300ms ----
        ThreadPoolExecutor pool1 = newPool(4, 10);
        ToolRegistry r1 = registry(pool1, 300L);
        long t0 = System.currentTimeMillis();
        Map<String, Object> res1 = r1.call("slow", arg(2000));
        long cost1 = System.currentTimeMillis() - t0;
        String text1 = text(res1);
        boolean timedOut = Boolean.TRUE.equals(res1.get("isError")) && text1.contains("timed out");
        System.out.println("1. 超时 300ms / 工具 2000ms -> isError=" + res1.get("isError")
                + " 耗时=" + cost1 + "ms  " + (timedOut ? "✅" : "❌"));
        System.out.println("   " + shorten(text1));
        problems += (timedOut && cost1 < 1000 ? 0 : 1);

        // ---- 2. 未超时：工具睡 100ms，超时 2000ms ----
        ThreadPoolExecutor pool2 = newPool(4, 10);
        ToolRegistry r2 = registry(pool2, 2000L);
        long t1 = System.currentTimeMillis();
        Map<String, Object> res2 = r2.call("slow", arg(100));
        long cost2 = System.currentTimeMillis() - t1;
        boolean ok2 = Boolean.FALSE.equals(res2.get("isError")) && text(res2).equals("slept 100");
        System.out.println("2. 未超时 2000ms / 工具 100ms -> isError=" + res2.get("isError")
                + " 耗时=" + cost2 + "ms  " + (ok2 ? "✅" : "❌"));
        problems += (ok2 ? 0 : 1);

        // ---- 3. 线程池饱和：池 1 + 队列 1，第 3 个请求被拒 ----
        ThreadPoolExecutor tiny = new ThreadPoolExecutor(
                1, 1, 60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(1),
                namedFactory(),
                new ThreadPoolExecutor.AbortPolicy());
        final ToolRegistry r3 = registry(tiny, 5000L);

        ExecutorService caller = Executors.newCachedThreadPool();
        Future<Map<String, Object>> f1 = caller.submit(() -> r3.call("slow", arg(3000)));
        Thread.sleep(120);
        Future<Map<String, Object>> f2 = caller.submit(() -> r3.call("slow", arg(3000)));
        Thread.sleep(120);

        Map<String, Object> res3 = r3.call("slow", arg(3000));   // 应立即被拒
        String text3 = text(res3);
        boolean rejected = Boolean.TRUE.equals(res3.get("isError")) && text3.contains("saturated");
        System.out.println("3. 池饱和（池1+队列1，第3个请求）-> isError=" + res3.get("isError")
                + "  " + (rejected ? "✅ 立即拒绝" : "❌"));
        System.out.println("   " + shorten(text3));
        problems += (rejected ? 0 : 1);

        // 清理：让前两个请求结束
        try {
            f1.get(10, TimeUnit.SECONDS);
            f2.get(10, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }

        // ---- 4. 超时后主线程未被占用（调用方线程立刻回来） ----
        ThreadPoolExecutor pool4 = newPool(1, 1);
        ToolRegistry r4 = registry(pool4, 200L);
        long t2 = System.currentTimeMillis();
        r4.call("slow", arg(5000));
        long cost4 = System.currentTimeMillis() - t2;
        System.out.println("4. 调用方不被阻塞 -> 耗时=" + cost4 + "ms  "
                + (cost4 < 800 ? "✅ 立即返回" : "❌ 被阻塞"));
        problems += (cost4 < 800 ? 0 : 1);

        // ---- 5. 异步工具跑完后线程池可复用 ----
        Thread.sleep(300);
        Map<String, Object> res5 = r4.call("slow", arg(50));
        boolean reuse = Boolean.FALSE.equals(res5.get("isError"));
        System.out.println("5. 线程池复用 -> " + (reuse ? "✅ 仍可服务新请求" : "❌ " + text(res5)));
        problems += (reuse ? 0 : 1);

        pool1.shutdownNow();
        pool2.shutdownNow();
        pool4.shutdownNow();
        tiny.shutdownNow();
        caller.shutdownNow();

        System.out.println();
        System.out.println(problems == 0 ? "=== 超时机制全部通过 ===" : "=== " + problems + " 项失败 ===");
        if (problems > 0) {
            System.exit(1);
        }
    }

    private static ToolRegistry registry(ThreadPoolExecutor pool, long timeoutMs) {
        ToolRegistry reg = new ToolRegistry(new ObjectMapper(), 100000, pool, timeoutMs);
        new McpToolRegistrar(reg).postProcessAfterInitialization(new Slow(), "slow");
        return reg;
    }

    private static ThreadPoolExecutor newPool(int size, int queue) {
        return new ThreadPoolExecutor(size, size, 60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(queue), namedFactory(),
                new ThreadPoolExecutor.AbortPolicy());
    }

    private static java.util.concurrent.ThreadFactory namedFactory() {
        final AtomicInteger n = new AtomicInteger();
        return new java.util.concurrent.ThreadFactory() {
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "test-mcp-" + n.incrementAndGet());
                t.setDaemon(true);
                return t;
            }
        };
    }

    private static Map<String, Object> arg(int ms) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("ms", Integer.valueOf(ms));
        return m;
    }

    @SuppressWarnings("unchecked")
    private static String text(Map<String, Object> r) {
        List<Map<String, Object>> c = (List<Map<String, Object>>) r.get("content");
        return String.valueOf(c.get(0).get("text"));
    }

    private static String shorten(String s) {
        String one = s.replace('\n', ' ');
        return one.length() > 90 ? one.substring(0, 90) + "..." : one;
    }
}
