package com.example.ticket.tool;

import com.example.ticket.mock.Alert;
import com.example.ticket.mock.MockDataStore;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @author zhangjinshan
 * @description: 只读工具:列出当前告警。无参数 —— 全量告警本来就少,参数越少选错的机会越少。
 * description 故意写差版(一句话)——Day 5 A/B 实验的 v1 对照组,勿提前优化。
 * @create: 2026/12/15
 **/
@Component
public class GetAlertsTool {

    private final MockDataStore store;

    public GetAlertsTool(MockDataStore store) {
        this.store = store;
    }

    /** 无参数:全量告警本来就少,参数越少模型选错的机会越少;summary 直接点名哪些服务在告警 */
    @Tool(name = "get_alerts", description = "查询告警")
    public ToolResult getAlerts() {
        List<Alert> firing = store.firingAlerts();
        if (firing.isEmpty()) {
            return ToolResult.empty("当前无 firing 告警");
        }
        List<Map<String, String>> items = new ArrayList<>(firing.size());
        for (Alert alert : firing) {
            Map<String, String> row = new LinkedHashMap<>();
            row.put("service", alert.service());
            row.put("metric", alert.metric());
            row.put("startedAt", alert.startedAt());
            row.put("currentValue", alert.currentValue());
            row.put("threshold", alert.threshold());
            row.put("summary", alert.summary());
            items.add(row);
        }
        return ToolResult.ok("当前 " + firing.size() + " 条 firing 告警:" + services(firing), items);
    }

    private String services(List<Alert> alerts) {
        return alerts.stream().map(Alert::service).reduce((a, b) -> a + "、" + b).orElse("");
    }
}
