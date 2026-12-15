package com.example.ticket.mock;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * @author zhangjinshan
 * @description: 一条日志。字段对齐 logs/*.jsonl,额外字段忽略 —— 加噪音字段不用改代码。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record LogEntry(String timestamp, String level, String service, String message, String traceId) {
}
