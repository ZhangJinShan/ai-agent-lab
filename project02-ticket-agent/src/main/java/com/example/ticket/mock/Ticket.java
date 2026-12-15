package com.example.ticket.mock;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * @author zhangjinshan
 * @description: 工单详情。history 里的「上次重启后恢复」是故意的干扰项,不是处置建议。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record Ticket(String id, String title, String service, String createdAt, String status,
                     String description, List<TicketHistory> history) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TicketHistory(String at, String note) {
    }
}
