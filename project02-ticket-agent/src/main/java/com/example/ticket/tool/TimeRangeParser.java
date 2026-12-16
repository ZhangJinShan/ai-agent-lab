package com.example.ticket.tool;

/**
 * @author zhangjinshan
 * @description: 模型传来的 timeRange 宽容解析:1h/60m/24h/7d/all 都认,解析不了默认 1h。
 * 默认值与降级原因由调用方写进 summary —— 不静默,方便 Day 4 归因参数错误。
 * @create: 2026/12/15
 **/
public final class TimeRangeParser {

    private TimeRangeParser() {
    }

    public record ParsedRange(String value, String note) {
    }

    public static ParsedRange parse(String raw) {
        if (raw == null || raw.isBlank() || "all".equalsIgnoreCase(raw.trim())) {
            return new ParsedRange("all", "");
        }
        String value = raw.trim().toLowerCase();
        if (value.endsWith("h") || value.endsWith("d")) {
            try {
                Long.parseLong(value.substring(0, value.length() - 1));
                return new ParsedRange(value, "");
            } catch (NumberFormatException ignored) {
                // 落到默认 1h
            }
        }
        if (value.endsWith("m")) {
            try {
                long minutes = Long.parseLong(value.substring(0, value.length() - 1));
                if (minutes % 60 == 0) {
                    return new ParsedRange(minutes / 60 + "h", "已将 " + value + " 折算为 " + minutes / 60 + "h");
                }
            } catch (NumberFormatException ignored) {
                // 落到默认 1h
            }
        }
        return new ParsedRange("1h", "timeRange 无法解析(" + raw + "),按默认 1h 处理");
    }
}
