package com.example.ticket.mock;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * @author zhangjinshan
 * @description: 一条日志。字段对齐 logs/*.jsonl,额外字段忽略 —— 加噪音字段不用改代码。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record LogEntry(
        String timestamp, // 日志时间,ISO 时间串
        String level,     // 日志级别,如 INFO/ERROR
        String service,   // 产生日志的服务名
        String message,   // 日志正文,埋特征关键字(slow query/TimeoutException 等)
        String traceId    // 链路追踪 ID,串起同一次请求
) {
}
