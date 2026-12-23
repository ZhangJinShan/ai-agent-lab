package com.example.ticket.eval;

import com.example.ticket.agent.TokenUsage;
import com.example.ticket.agent.ToolTrace;

import java.util.List;

/**
 * @author zhangjinshan
 * @description: 一次「场景 × 遍次」的跑批记录:期望轨迹 + 实际轨迹 + 过程指标,Day 4.3 量尺与肉眼复核的原料。
 * error 非空表示这次执行炸了(调用异常),轨迹照落不中断整批。
 * @create: 2026/12/15
 **/
public record ScenarioRun(int scenarioId, int pass, String ticket, String note,
                          List<String> mustCall, List<String> forbidden,
                          List<ToolTrace> traces, String answer, int llmRounds,
                          TokenUsage tokenUsage, boolean converged, String error) {
}
