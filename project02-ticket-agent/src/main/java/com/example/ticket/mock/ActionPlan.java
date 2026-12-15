package com.example.ticket.mock;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * @author zhangjinshan
 * @description: 操作单。只追加写 action-plans.json,永远没有执行路径 —— 项目二的安全底线。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record ActionPlan(String id, String ticketId, String summary, List<String> steps,
                         String status, String createdAt) {
}
