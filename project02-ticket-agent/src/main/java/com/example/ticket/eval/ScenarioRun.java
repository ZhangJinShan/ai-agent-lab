package com.example.ticket.eval;

import com.example.ticket.agent.ToolTrace;

import java.util.List;

/**
 * @author zhangjinshan
 * @description: 一次「场景 × 遍次」的跑批记录:期望轨迹 + 实际轨迹 + 过程指标,Day 4.3 量尺与肉眼复核的原料。
 * @create: 2026/12/15
 **/
public record ScenarioRun(int scenarioId, String note, List<String> mustCall, List<String> forbidden,
                          List<ToolTrace> traces, int llmRounds, boolean converged, long totalTokens, String answer) {
}
