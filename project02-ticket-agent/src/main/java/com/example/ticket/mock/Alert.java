package com.example.ticket.mock;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * @author zhangjinshan
 * @description: 告警。status=firing 才是当前告警,resolved 行是故意掺的历史干扰项。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record Alert(String service, String metric, String startedAt, String currentValue,
                    String threshold, String status, String resolvedAt, String summary) {
}
