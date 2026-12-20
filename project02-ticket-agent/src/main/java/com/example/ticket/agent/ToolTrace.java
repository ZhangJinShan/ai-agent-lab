package com.example.ticket.agent;

/**
 * @author zhangjinshan
 * @description: 一次工具调用的轨迹:Day 4 选择正确率量尺与归因的原料,没有轨迹就没有量尺。
 * @create: 2026/12/15
 **/
public record ToolTrace(String tool, String argsSummary, boolean ok, int itemCount, long elapsedMs, String error) {
}
