package com.example.ticket.tool;

import com.example.ticket.mock.MetricPoint;
import com.example.ticket.mock.MockDataStore;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @author zhangjinshan
 * @description: 只读工具:查指标返回聚合统计而非原始序列 —— summary 是结论,模型不该自己翻序列算。
 * description 故意写差版(一句话、参数含糊)——Day 5 A/B 实验的 v1 对照组,勿提前优化。
 * @create: 2026/12/15
 **/
@Component
public class GetMetricsTool {

    private final MockDataStore store;

    public GetMetricsTool(MockDataStore store) {
        this.store = store;
    }

    /** 查指标返回 4 行聚合(起点/最新/最大/均值)+ 异常时段定位;未知指标返回 error,无数据返回 ok=true 空结果 */
    @Tool(name = "get_metrics", description = "查询监控指标")
    public ToolResult getMetrics(@ToolParam(description = "服务名") String service,
                                 @ToolParam(description = "指标名") String metric,
                                 @ToolParam(description = "时间范围") String timeRange) {
        TimeRangeParser.ParsedRange range = TimeRangeParser.parse(timeRange);
        List<MetricPoint> points;
        try {
            points = store.queryMetrics(service, metric, range.value());
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        }
        if (points.isEmpty()) {
            return ToolResult.empty(service + " 近 " + range.value() + " 无 " + metric + " 数据"
                    + (range.note().isEmpty() ? "" : ";" + range.note()));
        }

        double first = value(points.get(0), metric);
        double last = value(points.get(points.size() - 1), metric);
        double max = points.stream().mapToDouble(p -> value(p, metric)).max().orElse(0);
        double avg = points.stream().mapToDouble(p -> value(p, metric)).average().orElse(0);
        String anomaly = max > first * 1.5
                ? "异常时段 " + peakTime(points, metric) + ",峰值 " + max
                : "未见明显异常";

        String summary = service + " " + metric + " 近 " + range.value() + ":起点 " + first
                + ",最新 " + last + ",均值 " + String.format("%.1f", avg)
                + ";" + anomaly + (range.note().isEmpty() ? "" : ";" + range.note());

        List<Map<String, String>> items = new ArrayList<>();
        items.add(row("起点", first));
        items.add(row("最新", last));
        items.add(row("最大值", max));
        items.add(row("均值", String.format("%.1f", avg)));
        return ToolResult.ok(summary, items);
    }

    private double value(MetricPoint point, String metric) {
        return switch (metric) {
            case "cpu" -> point.cpu();
            case "errorRate" -> point.errorRate();
            default -> point.p95();
        };
    }

    private String peakTime(List<MetricPoint> points, String metric) {
        MetricPoint peak = points.stream().max((a, b) -> Double.compare(value(a, metric), value(b, metric)))
                .orElse(points.get(0));
        return peak.timestamp();
    }

    private Map<String, String> row(String key, Object value) {
        Map<String, String> row = new LinkedHashMap<>();
        row.put("stat", key);
        row.put("value", String.valueOf(value));
        return row;
    }
}
