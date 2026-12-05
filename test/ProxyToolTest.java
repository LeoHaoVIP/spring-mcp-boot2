import com.example.mcp.annotation.McpTool;
import com.example.mcp.annotation.McpToolParam;
import com.example.mcp.config.McpToolRegistrar;
import com.example.mcp.core.McpServer;
import com.example.mcp.core.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.framework.ProxyFactory;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 端到端验证：被 Spring JDK 动态代理的 Bean（@Transactional / @Cacheable 场景），
 * 加了 @McpTool 后仍然能正常调用。
 */
public class ProxyToolTest {

    public interface Svc {
        String hello(String name);
    }

    public static class SvcImpl implements Svc {
        @McpTool(name = "hello",
                 description = "打招呼",
                 annotations = @McpTool.McpAnnotations(
                         readOnlyHint = true, destructiveHint = false))
        public String hello(@McpToolParam(description = "名字") String name) {
            return "hi " + name;
        }
    }

    public static void main(String[] args) throws Exception {
        ProxyFactory pf = new ProxyFactory(new SvcImpl());
        pf.setInterfaces(Svc.class);          // 强制 JDK 动态代理，而不是 CGLIB
        pf.addAdvice(new MethodInterceptor() {
            public Object invoke(MethodInvocation mi) throws Throwable {
                return mi.proceed();
            }
        });
        Object proxy = pf.getProxy();

        System.out.println("Bean 类型 : " + proxy.getClass().getName());
        System.out.println("是 JDK 代理: " + proxy.getClass().getName().startsWith("com.sun.proxy")
                + " / " + java.lang.reflect.Proxy.isProxyClass(proxy.getClass()));

        ToolRegistry registry = new ToolRegistry(new ObjectMapper(), 10000);
        new McpToolRegistrar(registry).postProcessAfterInitialization(proxy, "svc");
        System.out.println("注册工具数 : " + registry.size());

        McpServer server = new McpServer(registry, "t", "1");
        Map<String, Object> req = new LinkedHashMap<String, Object>();
        req.put("jsonrpc", "2.0");
        req.put("id", 1);
        req.put("method", "tools/call");
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("name", "hello");
        Map<String, Object> arguments = new LinkedHashMap<String, Object>();
        arguments.put("name", "LeoHao");
        params.put("arguments", arguments);
        req.put("params", params);

        System.out.println();
        System.out.println(new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(server.handle(req)));
    }
}
