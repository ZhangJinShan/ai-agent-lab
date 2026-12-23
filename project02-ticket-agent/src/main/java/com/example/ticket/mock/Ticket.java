package com.example.ticket.mock;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * @author zhangjinshan
 * @description: 工单详情。history 里的「上次重启后恢复」是故意的干扰项,不是处置建议。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record Ticket(
        String id,                  // 工单编号,如 T-1001
        String title,               // 工单标题,用户视角的现象描述
        String service,             // 关联服务名,未知填 unknown
        String createdAt,           // 工单创建时间,ISO 时间串
        String status,              // 工单状态,如 OPEN
        String description,         // 工单正文:只给现象和抱怨,不写排查指令
        List<TicketHistory> history // 历史处理记录,含「上次重启后恢复」干扰项
) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TicketHistory(
            String at,    // 记录时间,ISO 时间串
            String note   // 处理记录文本,干扰项不是处置建议
    ) {
    }
}
