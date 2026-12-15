package com.example.ticket.mock;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * @author zhangjinshan
 * @description: 一个采样点(5min)。cpu/p95/errorRate 同点同存,取哪一列由查询方决定。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record MetricPoint(String timestamp, double cpu, double p95, double errorRate) {
}
