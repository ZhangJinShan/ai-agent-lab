package com.example.ticket.eval;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * @author zhangjinshan
 * @description: 一条场景的期望轨迹。ticket = 工单原文(像用户写的,只给现象不给排查指令);
 * must_call = 必须调用的工具,全中才判对;forbidden = 不许调用的工具,出现即判错;note = 出题意图,人工复核用。
 * 按「集合」比对不卡顺序 —— 顺序合理性人工看,不进自动指标。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record Scenario(int id, String ticket,
                       @JsonProperty("must_call") List<String> mustCall,
                       List<String> forbidden, String note) {
}
