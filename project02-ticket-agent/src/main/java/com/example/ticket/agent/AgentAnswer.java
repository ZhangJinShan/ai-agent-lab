package com.example.ticket.agent;

import java.util.List;

/**
 * @author zhangjinshan
 * @description: 编排结果。converged=false 表示轮次打满未收敛,answer 是线索清单不是结论。
 * @create: 2026/12/15
 **/
public record AgentAnswer(String answer, List<ToolTrace> traces, int llmRounds, boolean converged) {
}
