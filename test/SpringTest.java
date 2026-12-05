import com.example.mcp.config.McpAutoConfiguration;
import com.example.mcp.config.McpExtProperties;
import com.example.mcp.config.McpServerProperties;
import com.example.mcp.core.McpServer;
import com.example.mcp.core.ToolRegistry;
import com.example.mcp.example.DemoTools;
import com.example.mcp.web.McpEndpointController;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.HashMap;
import java.util.Map;

/**
 * 验证自动配置 + 两个前缀的绑定：
 *   spring.ai.mcp.server.*  官方同名前缀
 *   mcp.ext.*               本实现的扩展项
 */
public class SpringTest {

    public static void main(String[] args) {
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();

        Map<String, Object> yml = new HashMap<String, Object>();
        // 官方前缀
        yml.put("spring.ai.mcp.server.enabled", "true");
        yml.put("spring.ai.mcp.server.name", "bound-from-yml");
        yml.put("spring.ai.mcp.server.version", "9.9.9");
        yml.put("spring.ai.mcp.server.streamable-http.mcp-endpoint", "/custom-mcp");
        // 扩展前缀
        yml.put("mcp.ext.auth-token", "secret-123");
        yml.put("mcp.ext.max-result-bytes", "12345");

        ctx.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("test-yml", yml));

        ctx.register(McpAutoConfiguration.class, DemoTools.class);
        ctx.refresh();

        ToolRegistry registry = ctx.getBean(ToolRegistry.class);
        McpServer server = ctx.getBean(McpServer.class);
        McpEndpointController controller = ctx.getBean(McpEndpointController.class);
        McpServerProperties sp = ctx.getBean(McpServerProperties.class);
        McpExtProperties ep = ctx.getBean(McpExtProperties.class);

        System.out.println("AUTO-CONFIG OK");
        System.out.println("  tools registered : " + registry.size());
        System.out.println("  tool names       : " + names(registry));
        System.out.println("  server bean      : " + (server != null));
        System.out.println("  controller bean  : " + (controller != null));
        System.out.println();
        System.out.println("  [spring.ai.mcp.server.*]");
        System.out.println("    name          = " + sp.getName());
        System.out.println("    version       = " + sp.getVersion());
        System.out.println("    mcpEndpoint   = " + sp.getStreamableHttp().getMcpEndpoint());
        System.out.println("  [mcp.ext.*]");
        System.out.println("    authToken     = " + ep.getAuthToken());
        System.out.println("    maxResultBytes= " + ep.getMaxResultBytes());
        System.out.println();
        System.out.println("  binding ok      : "
                + ("bound-from-yml".equals(sp.getName())
                   && "9.9.9".equals(sp.getVersion())
                   && "/custom-mcp".equals(sp.getStreamableHttp().getMcpEndpoint())
                   && "secret-123".equals(ep.getAuthToken())
                   && ep.getMaxResultBytes() == 12345));

        ctx.close();
    }

    private static String names(ToolRegistry registry) {
        StringBuilder sb = new StringBuilder();
        for (Object o : registry.list()) {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) o;
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(m.get("name"));
        }
        return sb.toString();
    }
}
