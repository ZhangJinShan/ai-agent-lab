package com.example.ticket.tool;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * @author zhangjinshan
 * @description: 工具收口:6 个工具的注册表与危险分级,注册顺序稳定。
 * Day 4 编排整包喂 ChatClient;第 11 周 MCP Server 暴露这张表,第 13 周权限分级用 dangerLevel。
 * @create: 2026/12/15
 **/
@Component
public class ToolRegistry {

    public record ToolMeta(
            String name,       // 工具名,与 @Tool(name) 一致,供查表与评估比对
            Object tool,       // 工具实例,toolObjects() 整包喂给 ChatClient
            DangerLevel level, // 危险分级,第 11 周 MCP 暴露、第 13 周权限白名单用
            String brief       // 工具用途一句话说明
    ) {
    }

    private final List<ToolMeta> metas;

    public ToolRegistry(SearchLogsTool searchLogs, GetMetricsTool getMetrics, GetAlertsTool getAlerts,
                        QueryKnowledgeTool queryKnowledge, GetTicketDetailTool getTicketDetail,
                        CreateActionPlanTool createActionPlan) {
        this.metas = List.of(
                new ToolMeta("search_logs", searchLogs, DangerLevel.READ, "按服务/关键字/时间窗搜日志"),
                new ToolMeta("get_metrics", getMetrics, DangerLevel.READ, "查服务指标聚合与异常时段"),
                new ToolMeta("get_alerts", getAlerts, DangerLevel.READ, "当前 firing 告警"),
                new ToolMeta("query_knowledge", queryKnowledge, DangerLevel.READ, "历史案例近似匹配"),
                new ToolMeta("get_ticket_detail", getTicketDetail, DangerLevel.READ, "工单详情与历史记录"),
                new ToolMeta("create_action_plan", createActionPlan, DangerLevel.WRITE_PLAN, "生成操作单(只写库,不执行)"));
    }

    /** 整包喂给 ChatClient 的工具对象列表(顺序与 metas 一致) */
    public List<Object> toolObjects() {
        return metas.stream().map(ToolMeta::tool).toList();
    }

    public List<ToolMeta> metas() {
        return List.copyOf(metas);
    }

    /** 按名查元数据;找不到返回 null,编排侧据此识别模型调了未注册的工具 */
    public ToolMeta byName(String name) {
        return metas.stream().filter(m -> m.name().equals(name)).findFirst().orElse(null);
    }
}
