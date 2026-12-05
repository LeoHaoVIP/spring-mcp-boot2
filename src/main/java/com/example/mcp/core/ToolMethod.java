package com.example.mcp.core;

import com.example.mcp.annotation.McpTool;
import com.example.mcp.annotation.McpToolParam;
import org.springframework.aop.support.AopUtils;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一个已注册的工具：被调用对象 + 方法 + 参数元数据 + 对外定义。
 */
public class ToolMethod {

    /** 单个参数的元数据。 */
    public static final class ParamMeta {
        public final String name;
        public final Class<?> rawType;
        public final Type genericType;
        public final boolean required;
        public final boolean header;
        public final String description;
        public final String title;

        public ParamMeta(String name, Class<?> rawType, Type genericType,
                         boolean required, boolean header,
                         String description, String title) {
            this.name = name;
            this.rawType = rawType;
            this.genericType = genericType;
            this.required = required;
            this.header = header;
            this.description = description;
            this.title = title;
        }
    }

    private final Object target;
    private final Method method;
    private final Method invokeMethod;
    private final ToolDefinition definition;
    private final List<ParamMeta> params;

    public ToolMethod(Object target, Method method, McpTool ann) {
        this.target = target;
        this.method = method;

        String name = ann.name();
        if (name == null || name.trim().isEmpty()) {
            name = method.getName();
        }
        name = name.trim();

        String description = ann.description();
        if (description == null || description.isEmpty()) {
            description = method.getName();
        }

        method.setAccessible(true);

        // 关键：bean 可能被 JDK 动态代理（@Transactional / @Cacheable / AOP）。
        // 直接拿 target class 的 Method 去 invoke 代理实例会抛 IllegalArgumentException，
        // 必须换成代理类上可调用的方法（接口方法或 CGLIB 覆写方法）。
        this.invokeMethod = AopUtils.selectInvocableMethod(method, target.getClass());
        this.invokeMethod.setAccessible(true);

        Parameter[] ps = method.getParameters();
        List<ParamMeta> list = new ArrayList<ParamMeta>(ps.length);
        for (int i = 0; i < ps.length; i++) {
            Parameter p = ps[i];
            McpToolParam mp = p.getAnnotation(McpToolParam.class);

            String pname = p.getName();
            if (pname == null || pname.matches("arg\\d+")) {
                throw new IllegalStateException(
                        "参数名不可用。给 " + target.getClass().getName() + "#" + method.getName()
                                + " 的第 " + (i + 1) + " 个参数加 @McpToolParam，"
                                + "并给 maven-compiler-plugin 加 <parameters>true</parameters>。"
                                + "（官方 Spring AI 同样要求 -parameters）");
            }

            list.add(new ParamMeta(
                    pname,
                    p.getType(),
                    p.getParameterizedType(),
                    mp == null || mp.required(),
                    mp != null && mp.header(),
                    mp == null ? "" : mp.description(),
                    mp == null ? "" : mp.title()));
        }
        this.params = list;

        String title = ann.title();
        if (title == null || title.isEmpty()) {
            title = ann.annotations().title();
        }

        Map<String, Object> annos = new LinkedHashMap<String, Object>();
        annos.put("readOnlyHint", Boolean.valueOf(ann.annotations().readOnlyHint()));
        annos.put("destructiveHint", Boolean.valueOf(ann.annotations().destructiveHint()));
        annos.put("idempotentHint", Boolean.valueOf(ann.annotations().idempotentHint()));
        annos.put("openWorldHint", Boolean.valueOf(ann.annotations().openWorldHint()));

        Map<String, Object> outputSchema = null;
        if (ann.generateOutputSchema()) {
            outputSchema = SchemaGenerator.forType(
                    method.getReturnType(), method.getGenericReturnType());
        }

        this.definition = new ToolDefinition(
                name, description, title, annos,
                SchemaGenerator.generate(list), outputSchema);
    }

    public String getName() {
        return definition.getName();
    }

    public ToolDefinition getDefinition() {
        return definition;
    }

    public List<ParamMeta> getParams() {
        return params;
    }

    public Object getTarget() {
        return target;
    }

    public Method getMethod() {
        return method;
    }

    /** 在实际 Bean 实例上可调用的方法，已适配 JDK / CGLIB 代理。 */
    public Method getInvokeMethod() {
        return invokeMethod;
    }
}
