package com.example.ticket.tool;

import com.example.ticket.mock.MockDataStore;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 工单详情工具的纯逻辑测试:存在/不存在两条路,history 干扰项原样透传。用真实 data/,不调 API。
 */
class GetTicketDetailToolTest {

    private final MockDataStore store = new MockDataStore(Path.of("data"));

    private final GetTicketDetailTool tool = new GetTicketDetailTool(store);

    @Test
    void 工单存在_详情与历史干扰项原样透传() {
        ToolResult result = tool.getTicketDetail("T-1001");

        assertTrue(result.ok());
        assertTrue(result.summary().contains("T-1001"), result.summary());
        assertTrue(result.summary().contains("payment-service"), result.summary());
        assertTrue(result.items().stream().anyMatch(row -> "T-1001".equals(row.get("id"))),
                "基础信息要在 items 里");
        assertTrue(result.items().stream()
                        .anyMatch(row -> row.get("historyNote") != null
                                && row.get("historyNote").contains("上次重启后恢复")),
                "history 干扰项原样透传,不做加工或提示 —— 判断留给模型");
    }

    @Test
    void 工单不存在_空结果不是错误() {
        ToolResult result = tool.getTicketDetail("T-9999");

        assertTrue(result.ok(), "查无结果不是错误");
        assertTrue(result.items().isEmpty());
        assertTrue(result.summary().contains("工单不存在"), result.summary());
    }
}
