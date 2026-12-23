package com.example.ticket.tool;

import java.util.List;
import java.util.Map;

/**
 * @author zhangjinshan
 * @description: 工具统一返回契约。不返回原始 dump,返回「摘要 + 结构化条目(截断)」。
 * 上下文窗口是预算:10 条 2000 字的日志能把编排搞死,截断是契约的一部分不是可选项。
 * @create: 2026/12/15
 **/
public record ToolResult(
        boolean ok,                       // 执行是否成功;查无结果也算 true(ok=true + 空 items)
        String summary,                   // 给模型看的一句话结论,如「payment 近 1h 匹配 'timeout' 43 条,5xx 占比 31%」
        List<Map<String, String>> items,  // 结构化条目,超限截断
        String error                      // ok=false 时非空
) {

    /** 单次返回上限:logs 20 条;Day 5 参数 schema 收口也不改这个数 */
    public static final int MAX_ITEMS = 20;

    /** 查无结果不是错误:ok=true + 空 items,让模型自己判断下一步 */
    public static ToolResult empty(String summary) {
        return new ToolResult(true, summary, List.of(), null);
    }

    public static ToolResult error(String error) {
        return new ToolResult(false, "工具执行失败", List.of(), error);
    }

    /** 有结果且可能超限:截断并把「共 X 条,仅返回前 N」写进 summary,别让模型以为看全了 */
    public static ToolResult ok(String summary, List<Map<String, String>> items) {
        if (items.size() <= MAX_ITEMS) {
            return new ToolResult(true, summary, List.copyOf(items), null);
        }
        String truncated = summary + "。共 " + items.size() + " 条,仅返回前 " + MAX_ITEMS + " 条";
        return new ToolResult(true, truncated, List.copyOf(items.subList(0, MAX_ITEMS)), null);
    }
}
