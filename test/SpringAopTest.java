import com.example.mcp.annotation.McpTool;
import com.example.mcp.annotation.McpToolParam;
import com.example.mcp.config.McpToolRegistrar;
import com.example.mcp.core.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * 最关键的生产风险验证：
 * BeanPostProcessor 的执行顺序是否保证在 AOP 代理创建之后。
 *
 * 如果 McpToolRegistrar 拿到的是原始 Bean 而不是代理，
 * 所有 @Transactional / @Cacheable / 自定义切面都会在 MCP 调用路径上失效——
 * 而且不会有任何报错，只是事务悄悄不生效。
 */
public class SpringAopTest {

    public interface Svc {
        String hello(String name);
    }

    public static class SvcImpl implements Svc {
        @McpTool(name = "hello", description = "打招呼")
        public String hello(@McpToolParam(description = "名字") String name) {
            return "hi " + name;
        }
    }

    /** 模拟 AbstractAutoProxyCreator：实现 Ordered，排序在所有非 Ordered 的 BPP 之前。 */
    public static class FakeProxyCreator implements BeanPostProcessor, Ordered {

        public Object postProcessAfterInitialization(Object bean, String beanName) {
            if (!(bean instanceof Svc)) {
                return bean;
            }
            if (java.lang.reflect.Proxy.isProxyClass(bean.getClass())) {
                return bean;
            }
            ProxyFactory pf = new ProxyFactory();
            pf.setTarget(bean);
            pf.setInterfaces(Svc.class);
            return pf.getProxy();
        }

        public int getOrder() {
            return Ordered.LOWEST_PRECEDENCE;
        }
    }

    @Configuration
    public static class Cfg {
        @Bean
        public static FakeProxyCreator fakeProxyCreator() {
            return new FakeProxyCreator();
        }

        @Bean
        public ToolRegistry registry() {
            return new ToolRegistry(new ObjectMapper(), 100000);
        }

        @Bean
        public static McpToolRegistrar mcpToolRegistrar(ToolRegistry registry) {
            return new McpToolRegistrar(registry);
        }

        @Bean
        public Svc svc() {
            return new SvcImpl();
        }
    }

    public static void main(String[] args) {
        AnnotationConfigApplicationContext ctx =
                new AnnotationConfigApplicationContext(Cfg.class);

        ToolRegistry reg = ctx.getBean(ToolRegistry.class);
        System.out.println("registered tools : " + reg.size());
        System.out.println("bean type        : " + ctx.getBean(Svc.class).getClass().getName());
        System.out.println("tool target type : " + reg.targetTypeOf("hello"));

        String target = reg.targetTypeOf("hello");
        boolean isProxy = target != null && java.lang.reflect.Proxy.isProxyClass(
                ctx.getBean(Svc.class).getClass()) && target.equals(ctx.getBean(Svc.class).getClass().getName());

        System.out.println("AOP 代理被保留   : " + isProxy
                + (isProxy ? "  ✅ 事务/缓存切面会生效" : "  ❌ 拿到的是原始 Bean，切面会失效"));

        ctx.close();

        if (!isProxy) {
            System.exit(1);
        }
    }
}
