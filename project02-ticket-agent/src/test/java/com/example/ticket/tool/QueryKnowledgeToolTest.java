package com.example.ticket.tool;

import com.example.ticket.mock.MockDataStore;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 知识库工具的纯逻辑测试:打分排序、零分空结果、空特征不倒全量。用真实 data/,不调 API。
 */
class QueryKnowledgeToolTest {

    private final MockDataStore store = new MockDataStore(Path.of("data"));

    private final QueryKnowledgeTool tool = new QueryKnowledgeTool(store);

    @Test
    void 故事线A特征_命中慢SQL案例且排最前() {
        ToolResult result = tool.queryKnowledge("payment p95 飙升 慢查询");

        assertTrue(result.ok());
        assertFalse(result.items().isEmpty());
        assertEquals("payment-service p95 飙升 且日志出现 slow query",
                result.items().get(0).get("errorPattern"), "重合词最多的案例应排第一");
        assertTrue(Integer.parseInt(result.items().get(0).get("score")) >= 2, result.summary());
        assertTrue(result.summary().contains("近似匹配"), result.summary());
        assertTrue(result.summary().contains("慢查询"), "summary 应带首条命中词:" + result.summary());
    }

    @Test
    void 完全无关的特征_零分返回空而不是弱相关案例() {
        ToolResult result = tool.queryKnowledge("区块链共识算法分叉");

        assertTrue(result.ok(), "查无结果不是错误");
        assertTrue(result.items().isEmpty(), "零分案例不许冒充命中");
        assertTrue(result.summary().contains("无相近案例"), result.summary());
    }

    @Test
    void 空特征_不把案例全量倒给模型() {
        ToolResult blank = tool.queryKnowledge("  ");
        ToolResult nullInput = tool.queryKnowledge(null);

        assertTrue(blank.ok());
        assertTrue(blank.items().isEmpty());
        assertTrue(nullInput.ok());
        assertTrue(nullInput.items().isEmpty());
    }

    @Test
    void 打分命中数上限3条() {
        ToolResult result = tool.queryKnowledge("服务 检查 下游 日志 磁盘 时钟 漂移 连接池 超时 CPU");

        assertTrue(result.ok());
        assertTrue(result.items().size() <= 3, "最多返回 top3,实际 " + result.items().size());
    }
}
