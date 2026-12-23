package com.example.ticket.mock;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * @author zhangjinshan
 * @description: 一个采样点(5min)。cpu/p95/errorRate 同点同存,取哪一列由查询方决定。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record MetricPoint(
        String timestamp, // 采样时间,ISO 时间串
        double cpu,       // CPU 使用率(%)
        double p95,       // P95 延迟(ms)
        double errorRate  // 错误率(%)
) {
}
