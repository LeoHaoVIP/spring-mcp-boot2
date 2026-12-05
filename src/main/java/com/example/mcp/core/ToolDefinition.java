package com.example.mcp.core;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一个工具的对外描述，对应 MCP tools/list 返回数组里的一项。
 *
 * <p>字段与 Spring AI 2.x 的输出对齐：name / title / description /
 * inputSchema / outputSchema（可选）/ annotations。
 */
public class ToolDefinition {

    private final String name;
    private final String description;
    private final String title;
    private final Map<String, Object> annotations;
    private final Map<String, Object> inputSchema;
    private final Map<String, Object> outputSchema;

    public ToolDefinition(String name,
                          String description,
                          String title,
                          Map<String, Object> annotations,
                          Map<String, Object> inputSchema,
                          Map<String, Object> outputSchema) {
        this.name = name;
        this.description = description;
        this.title = title;
        this.annotations = annotations;
        this.inputSchema = inputSchema;
        this.outputSchema = outputSchema;
    }

    public String getName() {
        return name;
    }

    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("name", name);
        if (title != null && !title.isEmpty()) {
            m.put("title", title);
        }
        m.put("description", description);
        m.put("inputSchema", inputSchema);
        if (outputSchema != null) {
            m.put("outputSchema", outputSchema);
        }
        if (annotations != null && !annotations.isEmpty()) {
            m.put("annotations", annotations);
        }
        return m;
    }
}
