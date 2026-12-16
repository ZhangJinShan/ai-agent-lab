package com.example.ticket.tool;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 契约本身的两条硬规则:超限截断注明、查无结果不是错误。 */
class ToolResultTest {

    @Test
    void 超限截断_只留前20条且summary注明总数() {
        List<Map<String, String>> items = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            items.add(Map.of("seq", String.valueOf(i)));
        }

        ToolResult result = ToolResult.ok("payment 匹配 25 条", items);

        assertTrue(result.ok());
        assertEquals(20, result.items().size());
        assertTrue(result.summary().contains("共 25 条,仅返回前 20 条"), result.summary());
        assertNull(result.error());
    }

    @Test
    void 未超限不截断_summary保持原样() {
        ToolResult result = ToolResult.ok("匹配 3 条", List.of(Map.of("a", "1")));

        assertEquals(1, result.items().size());
        assertEquals("匹配 3 条", result.summary());
    }

    @Test
    void 查无结果是ok_true加空items_不是错误() {
        ToolResult result = ToolResult.empty("未匹配到");

        assertTrue(result.ok());
        assertTrue(result.items().isEmpty());
        assertEquals("未匹配到", result.summary());
        assertNull(result.error());
    }

    @Test
    void 真错误才置ok_false() {
        ToolResult result = ToolResult.error("未知指标: latency");

        assertFalse(result.ok());
        assertEquals("未知指标: latency", result.error());
        assertTrue(result.items().isEmpty());
    }
}
