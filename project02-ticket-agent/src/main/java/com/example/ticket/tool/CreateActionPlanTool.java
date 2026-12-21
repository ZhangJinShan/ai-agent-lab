package com.example.ticket.tool;

import com.example.ticket.mock.ActionPlan;
import com.example.ticket.mock.MockDataStore;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @author zhangjinshan
 * @description: 危险边界工具:操作单只追加写 action-plans.json,类里没有任何执行路径
 * (ProcessBuilder/Runtime.exec/HTTP 客户端一律不许出现,写进 README 安全边界)。
 * description 的安全文案保留、不参与 Day 5 A/B —— 安全底线优先于实验对照。
 * @create: 2026/12/15
 **/
@Component
public class CreateActionPlanTool {

    private final MockDataStore store;

    public CreateActionPlanTool(MockDataStore store) {
        this.store = store;
    }

    /** 空步骤直接拒绝;成功后 id 状态时间由 store 生成,items 只回传步骤清单方便模型复述 */
    @Tool(name = "create_action_plan", description = "生成运维操作单。仅当结论涉及重启、改配置、扩容等需要人工执行的动作时调用。操作单只会被记录,不会被自动执行")
    public ToolResult createActionPlan(@ToolParam(description = "操作单标题与背景") String summary,
                                       @ToolParam(description = "有序步骤列表") List<String> steps) {
        if (steps == null || steps.isEmpty()) {
            return ToolResult.error("操作单步骤为空,至少给出一步");
        }
        ActionPlan plan;
        try {
            plan = store.appendActionPlan(summary, steps);
        } catch (UncheckedIOException e) {
            return ToolResult.error(e.getMessage());
        }
        List<Map<String, String>> items = new ArrayList<>();
        for (int i = 0; i < plan.steps().size(); i++) {
            Map<String, String> row = new LinkedHashMap<>();
            row.put("step", String.valueOf(i + 1));
            row.put("action", plan.steps().get(i));
            items.add(row);
        }
        // 固定文案防模型在最终回答里宣称「已重启」——这是安全约束不是措辞偏好
        return ToolResult.ok("操作单 " + plan.id() + " 已创建,等待人工确认,未执行任何操作", items);
    }
}
