package com.example.ticket.agent;

/**
 * @author zhangjinshan
 * @description: 一次编排累计的 token:逐轮把 ChatResponse 的 Usage 相加,落进轨迹供 Day 5 算成本与跑 2 遍对比。
 * 供应商没给 usage 就记 0,不猜 —— 缺数据本身也是信息。
 * @create: 2026/12/21
 **/
public record TokenUsage(int promptTokens, int completionTokens, int totalTokens) {

    public static final TokenUsage ZERO = new TokenUsage(0, 0, 0);

    public TokenUsage plus(TokenUsage other) {
        return new TokenUsage(promptTokens + other.promptTokens,
                completionTokens + other.completionTokens,
                totalTokens + other.totalTokens);
    }
}
