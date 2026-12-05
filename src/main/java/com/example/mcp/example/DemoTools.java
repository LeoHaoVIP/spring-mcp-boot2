package com.example.mcp.example;

import com.example.mcp.annotation.McpTool;
import com.example.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 示例：把现有 Service 方法直接暴露成 MCP 工具。
 *
 * <p>注解写法与 Spring AI 2.x 完全一致。将来迁到 Java 21 项目时，
 * 只需把两个 import 换成 org.springframework.ai.mcp.annotation.*，
 * 下面这些方法一个字都不用改。
 *
 * <p>这个类可以整个删掉。
 */
@Service
public class DemoTools {

    @McpTool(
            name = "count_targets",
            description = "统计某一时刻的目标总数。用于回答'现在有多少目标'这类问题。不传类型则统计全部。",
            title = "目标计数",
            annotations = @McpTool.McpAnnotations(
                    readOnlyHint = true,
                    destructiveHint = false,
                    idempotentHint = true,
                    openWorldHint = false))
    public Map<String, Object> countTargets(
            @McpToolParam(description = "目标类型：plane / ship / all，省略为 all", required = false)
                    String type) {

        // 真实项目里换成：return targetService.count(type);
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("total", 3482);
        r.put("type", type == null ? "all" : type);
        r.put("snapshotTime", "2026-12-05T14:32:11+08:00");
        return r;
    }

    @McpTool(
            name = "nearest_to_coast",
            description = "找出距海岸线最近的目标。用于回答'离海岸最近的是哪个'这类问题。"
                    + "返回目标 ID、名称、坐标和距海岸公里数。",
            title = "最近海岸目标",
            generateOutputSchema = true,
            annotations = @McpTool.McpAnnotations(
                    readOnlyHint = true,
                    destructiveHint = false,
                    idempotentHint = true,
                    openWorldHint = false))
    public Map<String, Object> nearestToCoast(
            @McpToolParam(description = "返回前 N 个，省略为 1", required = false)
                    Integer limit) {

        // 真实项目里换成：return gisService.nearestToCoast(limit == null ? 1 : limit);
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        row.put("id", "413123456");
        row.put("name", "浙岱渔12345");
        row.put("lon", 122.31);
        row.put("lat", 30.15);
        row.put("kmToCoast", 12.4);
        rows.add(row);

        int n = limit == null ? 1 : Math.min(limit.intValue(), rows.size());
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("items", rows.subList(0, Math.max(n, 1)));
        return r;
    }

    @McpTool(
            name = "get_track",
            description = "取一个目标在指定时间窗内的历史轨迹点。用于绘制运动轨迹。",
            annotations = @McpTool.McpAnnotations(
                    readOnlyHint = true,
                    destructiveHint = false,
                    idempotentHint = true,
                    openWorldHint = false))
    public Map<String, Object> getTrack(
            @McpToolParam(description = "目标 ID") String targetId,
            @McpToolParam(description = "回溯小时数，省略为 6", required = false)
                    Integer hours,
            @McpToolParam(description = "抽稀后最大点数，省略为 500", required = false)
                    Integer maxPoints) {

        // 真实项目里换成：return trackService.getTrack(targetId, hours, maxPoints);
        List<double[]> points = new ArrayList<double[]>();
        points.add(new double[]{122.10, 30.02});
        points.add(new double[]{122.22, 30.09});
        points.add(new double[]{122.31, 30.15});

        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("targetId", targetId);
        r.put("hours", hours == null ? 6 : hours);
        r.put("maxPoints", maxPoints == null ? 500 : maxPoints);
        r.put("points", points);
        return r;
    }
}
