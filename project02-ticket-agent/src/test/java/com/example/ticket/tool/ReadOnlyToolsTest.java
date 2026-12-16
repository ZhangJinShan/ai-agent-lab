package com.example.ticket.tool;

import com.example.ticket.mock.MockDataStore;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 三个只读工具的纯逻辑测试:时间窗、关键字、截断、聚合、空结果。不调 API、不起 Spring 上下文。
 */
class ReadOnlyToolsTest {

    private final MockDataStore store = new MockDataStore(Path.of("data"));

    private final SearchLogsTool logs = new SearchLogsTool(store);

    private final GetMetricsTool metrics = new GetMetricsTool(store);

    private final GetAlertsTool alerts = new GetAlertsTool(store);

    @Test
    void 搜索日志_关键字大小写不敏感() {
        ToolResult lower = logs.searchLogs("payment-service", "slow query", "24h");
        ToolResult upper = logs.searchLogs("payment-service", "SLOW QUERY", "24h");

        assertEquals(5, lower.items().size());
        assertEquals(5, upper.items().size(), "大小写不应改变命中数");
        assertTrue(upper.summary().contains("整词匹配"), upper.summary());
    }

    @Test
    void 搜索日志_整句话落空时分词OR兜底() {
        ToolResult result = logs.searchLogs("payment-service", "slow query timeout 500", "24h");

        assertTrue(result.ok());
        assertFalse(result.items().isEmpty(), "整句 contains 落空,拆词后应命中 slow query 行");
        assertTrue(result.summary().contains("分词OR匹配"), result.summary());
    }

    @Test
    void 搜索日志_时间窗边界排除故事线A() {
        ToolResult oneHour = logs.searchLogs("payment-service", "slow query", "1h");
        ToolResult day = logs.searchLogs("payment-service", "slow query", "24h");

        assertTrue(oneHour.items().isEmpty(), "MOCK_NOW=15:00,1h 内没有 09:15 的慢查询");
        assertTrue(oneHour.ok(), "查无结果不是错误");
        assertTrue(oneHour.summary().contains("未匹配到"), oneHour.summary());
        assertEquals(5, day.items().size());
    }

    @Test
    void 搜索日志_超20条截断且summary计入总数() {
        ToolResult result = logs.searchLogs(null, null, "all");

        assertEquals(20, result.items().size());
        // all 仍受 MOCK_NOW 截止:99 条里有 23 条在 15:00 之后,窗口内是 76 条
        assertTrue(result.summary().contains("共 76 条,仅返回前 20 条"), result.summary());
    }

    @Test
    void 搜索日志_时间范围宽容解析并在summary注明降级() {
        ToolResult minutes = logs.searchLogs("redis", "connection pool exhausted", "60m");
        ToolResult nonsense = logs.searchLogs("redis", "connection pool exhausted", "最近三天");

        assertEquals(5, minutes.items().size(), "60m 应折算为 1h");
        assertTrue(minutes.summary().contains("折算为 1h"), minutes.summary());
        assertTrue(nonsense.ok(), "解析失败降级不是工具错误");
        assertTrue(nonsense.summary().contains("按默认 1h 处理"), nonsense.summary());
    }

    @Test
    void 指标查询_返回聚合与异常时段而非原始序列() {
        ToolResult result = metrics.getMetrics("payment-service", "p95", "24h");

        assertTrue(result.ok());
        assertEquals(4, result.items().size(), "items 只放 4 行聚合,不放 181 个原始点");
        assertTrue(result.summary().contains("起点"), result.summary());
        assertTrue(result.summary().contains("异常时段"), result.summary());
        assertTrue(result.summary().contains("1786"), "峰值应直接出现在结论里:" + result.summary());
    }

    @Test
    void 指标查询_未知指标走error_无数据走empty() {
        ToolResult badMetric = metrics.getMetrics("redis", "latency", "24h");
        ToolResult noService = metrics.getMetrics("不存在的服务", "p95", "24h");

        assertFalse(badMetric.ok());
        assertTrue(badMetric.error().contains("未知指标: latency"), badMetric.error());
        assertTrue(noService.ok());
        assertTrue(noService.items().isEmpty());
    }

    @Test
    void 告警查询_只返回firing_已恢复的历史告警不混入() {
        ToolResult result = alerts.getAlerts();

        assertTrue(result.ok());
        assertEquals(2, result.items().size());
        assertTrue(result.summary().contains("payment-service"), result.summary());
        assertTrue(result.summary().contains("redis"), result.summary());
        assertFalse(result.summary().contains("inventory-service"), "已恢复告警不该出现在当前告警里");
    }
}
