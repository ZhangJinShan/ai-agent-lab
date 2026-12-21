package com.example.ticket.tool;

import com.example.ticket.mock.LogEntry;
import com.example.ticket.mock.MockDataStore;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * @author zhangjinshan
 * @description: 只读工具:按服务/关键字/时间窗查日志,返回统一 ToolResult。
 * description 与 @ToolParam 故意写差版(一句话、参数含糊)——Day 5 A/B 实验的 v1 对照组,勿提前优化。
 * @create: 2026/12/15
 **/
@Component
public class SearchLogsTool {

    private final MockDataStore store;

    public SearchLogsTool(MockDataStore store) {
        this.store = store;
    }

    /**
     * 查询日志。service 传 null/空表示全部服务;keyword 大小写不敏感 contains,整句落空自动分词 OR 兜底;
     * 结果按 ToolResult 契约截断与汇总,查无结果是 ok=true 而不是错误。
     */
    @Tool(name = "search_logs", description = "搜索日志")
    public ToolResult searchLogs(@ToolParam(description = "服务名") String service,
                                 @ToolParam(description = "关键字") String keyword,
                                 @ToolParam(description = "时间范围") String timeRange) {
        TimeRangeParser.ParsedRange range = TimeRangeParser.parse(timeRange);
        List<LogEntry> matched = store.queryLogs(service, keyword, range.value());
        String strategy = "整词匹配";

        if (matched.isEmpty() && keyword != null && !keyword.isBlank()) {
            // 模型把整句话塞进 keyword 时 contains 全落空 —— 拆词 OR 兜底,别直接返回空让它瞎猜
            matched = matchByTokens(service, keyword, range.value());
            strategy = "分词OR匹配";
        }

        String scope = (service == null || service.isBlank() ? "全部服务" : service)
                + " 近 " + range.value();
        String note = range.note().isEmpty() ? "" : ";" + range.note();
        if (matched.isEmpty()) {
            return ToolResult.empty(scope + " 未匹配到「" + keyword + "」" + note);
        }

        List<Map<String, String>> items = new ArrayList<>(matched.size());
        for (LogEntry entry : matched) {
            Map<String, String> row = new LinkedHashMap<>();
            row.put("timestamp", entry.timestamp());
            row.put("level", entry.level());
            row.put("service", entry.service());
            row.put("message", entry.message());
            row.put("traceId", entry.traceId());
            items.add(row);
        }
        long errors = matched.stream().filter(e -> "ERROR".equals(e.level())).count();
        String summary = scope + " 匹配「" + keyword + "」" + matched.size() + " 条,其中 ERROR "
                + errors + " 条(" + strategy + ")" + note;
        return ToolResult.ok(summary, items);
    }

    private List<LogEntry> matchByTokens(String service, String keyword, String range) {
        String[] tokens = keyword.toLowerCase(Locale.ROOT).split("[\\s,，。;；:：/]+");
        List<LogEntry> matched = new ArrayList<>();
        for (LogEntry entry : store.queryLogs(service, null, range)) {
            String message = entry.message().toLowerCase(Locale.ROOT);
            for (String token : tokens) {
                if (!token.isBlank() && message.contains(token)) {
                    matched.add(entry);
                    break;
                }
            }
        }
        return matched;
    }
}
