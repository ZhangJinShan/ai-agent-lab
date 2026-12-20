package com.example.ticket.tool;

import com.example.ticket.mock.MockDataStore;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 注册表测试:6 个工具收口、危险分级唯一、toolObjects 与注册表一一对应。不调 API。
 */
class ToolRegistryTest {

    private final ToolRegistry registry;

    {
        MockDataStore store = new MockDataStore(Path.of("data"));
        registry = new ToolRegistry(new SearchLogsTool(store), new GetMetricsTool(store),
                new GetAlertsTool(store), new QueryKnowledgeTool(store),
                new GetTicketDetailTool(store), new CreateActionPlanTool(store));
    }

    @Test
    void 六个工具全部注册_顺序稳定() {
        List<String> names = registry.metas().stream().map(ToolRegistry.ToolMeta::name).toList();
        assertEquals(List.of("search_logs", "get_metrics", "get_alerts", "query_knowledge",
                "get_ticket_detail", "create_action_plan"), names);
    }

    @Test
    void 危险分级_只有操作单是WRITE_PLAN() {
        for (ToolRegistry.ToolMeta meta : registry.metas()) {
            if ("create_action_plan".equals(meta.name())) {
                assertEquals(DangerLevel.WRITE_PLAN, meta.level());
            } else {
                assertEquals(DangerLevel.READ, meta.level(), meta.name() + " 应为只读");
            }
        }
    }

    @Test
    void toolObjects与注册表一一对应_按名可查() {
        List<Object> objects = registry.toolObjects();
        assertEquals(6, objects.size());
        assertSame(registry.byName("create_action_plan").tool(), objects.get(5));
        assertSame(registry.byName("search_logs").tool(), objects.get(0));
        assertNull(registry.byName("不存在的工具"));
    }
}
