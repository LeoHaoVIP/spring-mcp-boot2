package com.example.mcp.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 描述一个 MCP 工具方法参数。
 *
 * <p><b>属性签名与 Spring AI 2.x 的
 * {@code org.springframework.ai.mcp.annotation.McpToolParam} 一致。</b>
 *
 * <p>与官方相同：<b>没有 name 属性</b>。参数名来自编译时的
 * {@code -parameters} 选项。没开的话注册会直接报错。
 *
 * <p>与官方相同：<b>没有 defaultValue 属性</b>。可选参数请用包装类型
 * （Integer 而非 int）并声明 {@code required = false}，方法内判 null 取默认值。
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface McpToolParam {

    /** 参数说明。写清单位与取值范围。 */
    String description() default "";

    /** 是否必填。默认 true。 */
    boolean required() default true;

    /** 面向 UI 的显示名。 */
    String title() default "";

    /**
     * true 时在 schema 中标注 {@code x-mcp-header: <name>}，
     * 供 Streamable HTTP 客户端以 {@code Mcp-Param-<name>} 头传递。
     * 仅支持 string / integer / boolean（含枚举）。
     */
    boolean header() default false;
}
