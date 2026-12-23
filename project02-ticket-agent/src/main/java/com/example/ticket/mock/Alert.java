package com.example.ticket.mock;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * @author zhangjinshan
 * @description: 告警。status=firing 才是当前告警,resolved 行是故意掺的历史干扰项。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record Alert(
        String service,      // 告警服务名
        String metric,       // 触发告警的指标名,如 p95_latency
        String startedAt,    // 告警开始时间,ISO 时间串
        String currentValue, // 当前值,如 1420ms/98%
        String threshold,    // 触发阈值,如 500ms/80%
        String status,       // firing=当前告警,resolved=历史已恢复(干扰项)
        String resolvedAt,   // 恢复时间,仅 status=resolved 时有值
        String summary       // 告警摘要
) {
}
