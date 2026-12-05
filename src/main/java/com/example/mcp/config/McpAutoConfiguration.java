package com.example.mcp.config;

import com.example.mcp.core.McpServer;
import com.example.mcp.core.ToolRegistry;
import com.example.mcp.web.McpEndpointController;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 自动配置。通过 META-INF/spring.factories 注册（Spring Boot 2.5 机制）。
 */
@Configuration
@ConditionalOnProperty(prefix = "spring.ai.mcp.server", name = "enabled",
        havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties({McpServerProperties.class, McpExtProperties.class})
public class McpAutoConfiguration {

    /**
     * 工具执行线程池。刻意与 Tomcat 线程池分离——故障隔离。
     *
     * <p>池满 + 队列满时抛 RejectedExecutionException，由 ToolRegistry 转成 isError，
     * 不会阻塞、不会拖慢主业务接口。
     *
     * <p>名称固定为 {@code mcpToolExecutor}，避免和项目里已有的 Executor Bean 冲突。
     */
    @Bean(name = "mcpToolExecutor", destroyMethod = "shutdownNow")
    @ConditionalOnMissingBean(name = "mcpToolExecutor")
    public ThreadPoolExecutor mcpToolExecutor(McpExtProperties ext) {
        int size = Math.max(1, ext.getToolPoolSize());
        int queue = Math.max(1, ext.getToolQueueCapacity());

        final AtomicInteger seq = new AtomicInteger();
        ThreadFactory factory = new ThreadFactory() {
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "mcp-tool-" + seq.incrementAndGet());
                t.setDaemon(true);
                return t;
            }
        };

        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                size, size, 60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(queue),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    @Bean
    @ConditionalOnMissingBean
    public ToolRegistry mcpToolRegistry(ObjectProvider<ObjectMapper> objectMapperProvider,
                                        McpExtProperties ext,
                                        @Qualifier("mcpToolExecutor")
                                        ObjectProvider<ThreadPoolExecutor> executorProvider) {
        ObjectMapper mapper;
        try {
            // getIfUnique：容器里有多个 ObjectMapper 且无唯一候选时返回 null，
            // 不会像 getIfAvailable 那样抛 NoUniqueBeanDefinitionException
            mapper = objectMapperProvider.getIfUnique();
        } catch (RuntimeException e) {
            mapper = null;
        }
        if (mapper == null) {
            mapper = new ObjectMapper();
        }

        ThreadPoolExecutor executor = executorProvider.getIfUnique();
        long timeoutMs = 0L;
        if (ext.getToolTimeout() != null) {
            timeoutMs = ext.getToolTimeout().toMillis();
        }
        return new ToolRegistry(mapper, ext.getMaxResultBytes(), executor, timeoutMs);
    }

    /**
     * BeanPostProcessor 必须是 static @Bean，
     * 否则会导致容器提前实例化业务 Bean，可能引发循环依赖。
     */
    @Bean
    public static McpToolRegistrar mcpToolRegistrar(ToolRegistry registry) {
        return new McpToolRegistrar(registry);
    }

    @Bean
    @ConditionalOnMissingBean
    public McpServer mcpServer(ToolRegistry registry, McpServerProperties props) {
        return new McpServer(registry, props.getName(), props.getVersion());
    }

    @Bean
    @ConditionalOnMissingBean
    public McpEndpointController mcpEndpointController(McpServer server, McpExtProperties ext) {
        return new McpEndpointController(server, ext);
    }
}
