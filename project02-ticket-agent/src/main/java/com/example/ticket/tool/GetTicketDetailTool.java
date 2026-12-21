package com.example.ticket.tool;

import com.example.ticket.mock.MockDataStore;
import com.example.ticket.mock.Ticket;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @author zhangjinshan
 * @description: 只读工具:工单详情。history 里的「上次重启后恢复」干扰项原样透传,不加工不提示,留给模型自己判断。
 * description 故意写差版(一句话)——Day 5 A/B 实验的 v1 对照组,勿提前优化。
 * @create: 2026/12/15
 **/
@Component
public class GetTicketDetailTool {

    private final MockDataStore store;

    public GetTicketDetailTool(MockDataStore store) {
        this.store = store;
    }

    /** items 第一行是工单基础信息,之后每条历史记录一行(historyAt/historyNote),全部原样透传 */
    @Tool(name = "get_ticket_detail", description = "查询工单详情")
    public ToolResult getTicketDetail(@ToolParam(description = "工单编号") String ticketId) {
        Ticket ticket = store.getTicket(ticketId).orElse(null);
        if (ticket == null) {
            return ToolResult.empty("工单不存在: " + ticketId);
        }
        List<Map<String, String>> items = new ArrayList<>();
        Map<String, String> base = new LinkedHashMap<>();
        base.put("id", ticket.id());
        base.put("title", ticket.title());
        base.put("service", ticket.service());
        base.put("status", ticket.status());
        base.put("createdAt", ticket.createdAt());
        base.put("description", ticket.description());
        items.add(base);
        for (Ticket.TicketHistory record : ticket.history()) {
            Map<String, String> row = new LinkedHashMap<>();
            row.put("historyAt", record.at());
            row.put("historyNote", record.note());
            items.add(row);
        }
        return ToolResult.ok("工单 " + ticket.id() + "(" + ticket.service() + ",状态 " + ticket.status()
                + "):" + ticket.title() + ",含 " + ticket.history().size() + " 条历史处理记录", items);
    }
}
