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
 * <p>这个类可以整个删掉，换成你自己的 Service。
 */
@Service
public class DemoTools {

    @McpTool(
            name = "get_weather",
            description = "查询指定城市的当前天气。用于回答'今天天气怎么样'这类问题。",
            title = "天气查询",
            annotations = @McpTool.McpAnnotations(
                    readOnlyHint = true,
                    destructiveHint = false,
                    idempotentHint = true,
                    openWorldHint = false))
    public Map<String, Object> getWeather(
            @McpToolParam(description = "城市名，如 上海 / 北京，省略为上海", required = false)
                    String city) {

        // 真实项目里换成：return weatherService.query(city);
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("city", city == null ? "上海" : city);
        r.put("temperature", 18);
        r.put("condition", "多云");
        r.put("humidity", 62);
        r.put("updatedAt", "2026-12-06T08:00:00+08:00");
        return r;
    }

    @McpTool(
            name = "get_latest_news",
            description = "获取最新新闻列表。用于回答'最近有什么新闻'这类问题。",
            title = "最新新闻",
            generateOutputSchema = true,
            annotations = @McpTool.McpAnnotations(
                    readOnlyHint = true,
                    destructiveHint = false,
                    idempotentHint = true,
                    openWorldHint = false))
    public Map<String, Object> getLatestNews(
            @McpToolParam(description = "分类：tech / finance / sports，省略为 all", required = false)
                    String category,
            @McpToolParam(description = "返回条数，省略为 5", required = false)
                    Integer limit) {

        // 真实项目里换成：return newsService.latest(category, limit);
        int n = limit == null ? 5 : Math.max(1, Math.min(limit.intValue(), 20));

        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < n; i++) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("id", "n-" + (1000 + i));
            item.put("title", "示例新闻标题 " + (i + 1));
            item.put("source", "示例来源");
            item.put("category", category == null ? "all" : category);
            item.put("publishedAt", "2026-12-06T07:" + (10 + i) + ":00+08:00");
            items.add(item);
        }

        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("items", items);
        r.put("total", 42);
        r.put("hasMore", Boolean.TRUE);
        r.put("nextOffset", Integer.valueOf(n));
        return r;
    }

    @McpTool(
            name = "search_news",
            description = "按关键词搜索新闻，支持分页。结果较多时用 offset 翻页。",
            title = "新闻搜索",
            annotations = @McpTool.McpAnnotations(
                    readOnlyHint = true,
                    destructiveHint = false,
                    idempotentHint = true,
                    openWorldHint = false))
    public Map<String, Object> searchNews(
            @McpToolParam(description = "搜索关键词") String keyword,
            @McpToolParam(description = "每页条数，最多 50，省略为 10", required = false)
                    Integer limit,
            @McpToolParam(description = "偏移量，从 0 开始，省略为 0", required = false)
                    Integer offset) {

        // 真实项目里换成：return newsService.search(keyword, limit, offset);
        int size = limit == null ? 10 : Math.max(1, Math.min(limit.intValue(), 50));
        int from = offset == null ? 0 : Math.max(0, offset.intValue());

        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("keyword", keyword);
        r.put("offset", Integer.valueOf(from));
        r.put("limit", Integer.valueOf(size));
        r.put("matched", 128);
        return r;
    }
}
