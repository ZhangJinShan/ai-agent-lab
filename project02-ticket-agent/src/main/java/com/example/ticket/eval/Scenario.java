package com.example.ticket.eval;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * @author zhangjinshan
 * @description: 一条场景的期望轨迹。按集合比对,不卡顺序 —— 顺序合理性人工看,不进自动指标。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record Scenario(int id, String ticket,
                       @JsonProperty("must_call") List<String> mustCall,
                       List<String> forbidden, String note) {
}
