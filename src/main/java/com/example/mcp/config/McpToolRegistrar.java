package com.example.mcp.config;

import com.example.mcp.annotation.McpTool;
import com.example.mcp.core.ToolMethod;
import com.example.mcp.core.ToolRegistry;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 扫描所有 Spring Bean，把带 @McpTool 的方法注册进注册表。
 *
 * <p>用 BeanPostProcessor 而不是 ClassPath 扫描：能拿到代理后的真实 Bean，
 * 不需要额外的包名配置。
 *
 * <p>三条防护：
 * <ul>
 *   <li>按类去重——同一个类只扫一次，避免 prototype Bean 重复扫描</li>
 *   <li>捕获 LinkageError——某个 Bean 方法签名引用了缺失的可选依赖时，
 *       不拖垮整个应用启动</li>
 *   <li>只接受 public 方法——非 public 无法被 CGLIB/JDK 代理链调用，
 *       注册了也只会得到一个运行时错误</li>
 * </ul>
 */
public class McpToolRegistrar implements BeanPostProcessor {

    private static final Logger log = Logger.getLogger(McpToolRegistrar.class.getName());

    private final ToolRegistry registry;
    private final Set<Class<?>> scanned =
            Collections.newSetFromMap(new ConcurrentHashMap<Class<?>, Boolean>());

    public McpToolRegistrar(ToolRegistry registry) {
        this.registry = registry;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        Class<?> target;
        try {
            target = AopUtils.getTargetClass(bean);
        } catch (Throwable t) {
            return bean;
        }
        if (target == null) {
            return bean;
        }

        String cn = target.getName();
        if (cn.startsWith("java.") || cn.startsWith("javax.")
                || cn.startsWith("jakarta.") || cn.startsWith("org.springframework.")) {
            return bean;
        }

        // 同一个类只扫一次
        if (!scanned.add(target)) {
            return bean;
        }

        Method[] methods;
        try {
            methods = ReflectionUtils.getAllDeclaredMethods(target);
        } catch (LinkageError e) {
            // 方法签名引用了 classpath 上不存在的类（可选依赖）
            log.log(Level.WARNING, "Skip MCP scan for " + cn + ": " + e, e);
            return bean;
        }

        for (int i = 0; i < methods.length; i++) {
            Method m = methods[i];
            // 桥接方法 / 编译器生成的方法跳过，避免同一逻辑注册两次
            if (m.isBridge() || m.isSynthetic()) {
                continue;
            }
            McpTool ann = AnnotationUtils.findAnnotation(m, McpTool.class);
            if (ann == null) {
                continue;
            }
            if (!Modifier.isPublic(m.getModifiers())) {
                log.severe("MCP tool method must be public, skipped: "
                        + cn + "#" + m.getName());
                continue;
            }
            try {
                registry.register(new ToolMethod(bean, m, ann));
            } catch (RuntimeException e) {
                // 单个工具注册失败不能拖垮整个应用启动
                log.log(Level.SEVERE, "MCP tool registration failed: "
                        + cn + "#" + m.getName(), e);
            }
        }
        return bean;
    }
}
