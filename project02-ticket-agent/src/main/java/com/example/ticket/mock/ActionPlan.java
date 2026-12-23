package com.example.ticket.mock;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * @author zhangjinshan
 * @description: 操作单。只追加写 action-plans.json,永远没有执行路径 —— 项目二的安全底线。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record ActionPlan(
        String id,          // 操作单编号,如 AP-001
        String ticketId,    // 关联工单编号(mock 暂留空)
        String summary,     // 操作单标题与背景
        List<String> steps, // 有序步骤,只写文本不执行
        String status,      // 固定 PENDING_CONFIRM,等待人工确认
        String createdAt    // 创建时间,ISO 时间串
) {
}
