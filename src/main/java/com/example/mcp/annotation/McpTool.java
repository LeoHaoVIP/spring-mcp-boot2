package com.example.mcp.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 把一个方法暴露为 MCP 工具。
 *
 * <p><b>属性签名与 Spring AI 2.x 的 {@code org.springframework.ai.mcp.annotation.McpTool}
 * 完全一致</b>，只为在 Java 8 上自实现。将来迁到 Java 21 项目时，
 * 只需把 import 换成官方包名，业务代码零改动。
 *
 * <pre>
 *   &#64;McpTool(name = "calculate-area",
 *            description = "Calculate the area of a rectangle",
 *            title = "Rectangle Area Calculator",
 *            annotations = &#64;McpTool.McpAnnotations(
 *                    readOnlyHint = true,
 *                    destructiveHint = false,
 *                    idempotentHint = true))
 *   public double area(&#64;McpToolParam(description = "Width") double w,
 *                      &#64;McpToolParam(description = "Height") double h) { ... }
 * </pre>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface McpTool {

    /** 工具标识。为空时取方法名。全局唯一。 */
    String name() default "";

    /** 人类可读说明。为空时取方法名。模型靠它决定是否调用。 */
    String description() default "";

    /** 面向 UI 的标题。优先级：annotations.title > title > name。 */
    String title() default "";

    /** 是否为非基本类型返回值自动生成 outputSchema。 */
    boolean generateOutputSchema() default false;

    /** 客户端提示。默认值与官方一致：不声明即视为"可能有害"。 */
    McpAnnotations annotations() default @McpAnnotations;

    /**
     * 客户端提示。语义同 MCP 规范的 tool annotations。
     *
     * <p>注意默认值：{@code destructiveHint} 默认 true——这是官方的"安全默认"，
     * 未显式声明就当作有破坏性，客户端会向用户确认。
     */
    @Target({})
    @Retention(RetentionPolicy.RUNTIME)
    @Documented
    @interface McpAnnotations {

        /** 人类可读标题。 */
        String title() default "";

        /** true 表示不修改任何环境。 */
        boolean readOnlyHint() default false;

        /** true 表示可能有破坏性更新。仅在 readOnlyHint=false 时有意义。 */
        boolean destructiveHint() default true;

        /** true 表示相同参数重复调用无额外影响。仅在 readOnlyHint=false 时有意义。 */
        boolean idempotentHint() default false;

        /** true 表示可能访问外部实体（如联网检索）。false 表示封闭域。 */
        boolean openWorldHint() default true;
    }
}
