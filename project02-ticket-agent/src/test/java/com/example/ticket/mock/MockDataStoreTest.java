package com.example.ticket.mock;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 用仓库里的真实 data/ 跑:断言加载规模、查询过滤与两条故事线的跨源互证。
 * 不替 mock 数据造夹具 —— 夹具绿了而真实数据断了,场景集就白搭。
 */
class MockDataStoreTest {

    private final MockDataStore store = new MockDataStore(Path.of("data"));

    @Test
    void 五类数据全部加载_故事线自检全绿() {
        assertEquals(99, store.logCount());
        assertEquals(1152, store.metricPointCount());
        assertEquals(3, store.alertCount());
        assertEquals(5, store.ticketCount());
        assertEquals(7, store.knowledgeCount());
        assertEquals(0, store.actionPlanCount());

        List<MockDataStore.StorylineCheck> checks = store.checkStorylines();
        assertEquals(8, checks.size());
        assertTrue(checks.stream().allMatch(MockDataStore.StorylineCheck::passed),
                () -> checks.stream()
                        .filter(c -> !c.passed())
                        .map(c -> c.name() + ": " + c.evidence())
                        .collect(Collectors.joining("; ")));
    }

    @Test
    void 日志查询_服务与关键词与相对时间三层过滤() {
        // 8 条故障期日志里只有 5 条写了 slow query(其余是 5xx/连接池占用),关键词过滤要按字面算
        assertEquals(5, store.queryLogs("payment-service", "slow query", "24h").size());
        assertEquals(5, store.queryLogs(null, "slow query", "24h").size());
        assertTrue(store.queryLogs("payment-service", "slow query", "1h").isEmpty(),
                "MOCK_NOW=15:00,1h 窗口只覆盖故事线 B,故事线 A 的慢查询必须被排除");
        assertEquals(5, store.queryLogs("order-service", "TimeoutException", "24h").size());
        assertTrue(store.queryLogs("inventory-service", "TimeoutException", "24h").isEmpty(),
                "噪音服务里不该混进特征关键字");
        assertTrue(store.queryLogs("redis", "不存在的词", "24h").isEmpty(), "查无结果返回空集合,不是错误");
    }

    @Test
    void 指标查询_按相对时间截取且校验指标名() {
        List<MetricPoint> all = store.queryMetrics("payment-service", "p95", "24h");
        // 全天有 288 点,但 MOCK_NOW=15:00 之后的点不该被查到:24h 窗口实际覆盖 00:00~15:00 = 181 点
        assertEquals(181, all.size());
        assertEquals(13, store.queryMetrics("payment-service", "p95", "1h").size(),
                "1h 窗口 14:00~15:00 两端都含,5min 一点 = 13 点");
        assertTrue(store.queryMetrics("不存在的服务", "p95", "24h").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> store.queryMetrics("redis", "latency", "24h"));
        assertThrows(IllegalArgumentException.class, () -> store.queryMetrics("redis", "p95", "3x"));
    }

    @Test
    void 告警只返回firing_历史已恢复告警被排除() {
        List<Alert> firing = store.firingAlerts();
        assertEquals(2, firing.size());
        Set<String> services = firing.stream().map(Alert::service).collect(Collectors.toSet());
        assertEquals(Set.of("payment-service", "redis"), services);
        assertTrue(firing.stream().noneMatch(a -> "inventory-service".equals(a.service())));
    }

    @Test
    void 工单历史含重启干扰项_知识库两条故事线都能命中() {
        Ticket ticket = store.getTicket("T-1001").orElseThrow();
        assertTrue(ticket.history().stream().anyMatch(h -> h.note().contains("上次重启后恢复")));
        assertTrue(store.getTicket("T-9999").isEmpty());

        assertFalse(store.queryKnowledge("索引").isEmpty(), "故事线 A:慢 SQL 未走索引");
        assertFalse(store.queryKnowledge("连接池").isEmpty(), "故事线 B:连接池耗尽");
        assertEquals(7, store.queryKnowledge("").size(), "空关键词返回全部案例");
    }
}
