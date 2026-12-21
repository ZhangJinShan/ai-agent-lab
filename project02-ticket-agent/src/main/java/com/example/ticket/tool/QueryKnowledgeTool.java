package com.example.ticket.tool;

import com.example.ticket.mock.KnowledgeCase;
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
 * @description: 只读工具:历史案例近似匹配(关键词重合打分)。零分返回空,不许弱相关案例冒充命中带偏结论。
 * description 故意写差版(一句话)——Day 5 A/B 实验的 v1 对照组,勿提前优化。
 * @create: 2026/12/15
 **/
@Component
public class QueryKnowledgeTool {

    private final MockDataStore store;

    public QueryKnowledgeTool(MockDataStore store) {
        this.store = store;
    }

    /** 打分口径:关键词重合;top1 命中词写进 summary 方便模型判断相关性;零分返回空,不给弱相关案例 */
    @Tool(name = "query_knowledge", description = "查询知识库历史案例")
    public ToolResult queryKnowledge(@ToolParam(description = "错误特征") String errorPattern) {
        List<MockDataStore.ScoredCase> scored = store.queryKnowledgeScored(errorPattern);
        if (scored.isEmpty()) {
            return ToolResult.empty("知识库无相近案例(打分口径:关键词重合)");
        }
        List<Map<String, String>> items = new ArrayList<>(scored.size());
        for (MockDataStore.ScoredCase hit : scored) {
            KnowledgeCase kase = hit.kase();
            Map<String, String> row = new LinkedHashMap<>();
            row.put("errorPattern", kase.errorPattern());
            row.put("rootCause", kase.rootCause());
            row.put("resolution", kase.resolution());
            row.put("score", String.valueOf(hit.score()));
            items.add(row);
        }
        return ToolResult.ok("近似匹配 " + scored.size() + " 条历史案例,首条命中词 ["
                + String.join("/", scored.get(0).matchedTokens()) + "]", items);
    }
}
