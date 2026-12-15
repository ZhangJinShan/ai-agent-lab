package com.example.ticket.mock;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * @author zhangjinshan
 * @description: metrics/<service>.json 的顶层结构:服务名 + 采样间隔 + 点序列。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record MetricSeries(String service, int intervalMinutes, List<MetricPoint> points) {
}
