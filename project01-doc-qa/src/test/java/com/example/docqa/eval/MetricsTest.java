package com.example.docqa.eval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author zhangjinshan
 * @description: 三指标对拍手算与分母为 0 的边界
 * @create: 2026/12/6
 **/
public class MetricsTest {

    @Test
    void 四题对拍手算_逐项核对分子分母() {
        var items = List.of(
                new Metrics.ItemResult(1, "factual", 1, false, true, true, false),
                new Metrics.ItemResult(2, "factual", 0, false, false, true, false),
                new Metrics.ItemResult(3, "abstain", 1, false, false, false, true),
                new Metrics.ItemResult(4, "trap", 0, false, false, true, false)
        );

        var report = Metrics.summarize(items);

        assertEquals(0.5, report.answerAccuracy(), 1e-9, "判对 1、3 → 2/4");
        assertEquals(1.0 / 3, report.citationAccuracy(), 1e-9, "有 cite 的是 1、2、4,命中 1 → 1/3");
        assertEquals(1.0, report.abstainAccuracy(), 1e-9, "拒对 3 + 未误拒 1、2、4 → 4/4");
        assertEquals(1.0, report.abstainRecall(), 1e-9, "abstain 题 3 拒对 → 1/1");
        assertEquals(0.0, report.falseAbstainRate(), 1e-9, "非 abstain 无误拒 → 0/3");
        assertEquals(0, report.judgeErrors(), "无判分失败");
    }

    @Test
    void 误拒与judgeError_各进对应分子() {
        var items = List.of(
                new Metrics.ItemResult(1, "factual", 1, false, true, true, false),
                new Metrics.ItemResult(2, "factual", 0, true, false, true, true),
                new Metrics.ItemResult(3, "abstain", 0, false, false, false, false),
                new Metrics.ItemResult(4, "trap", 1, false, true, true, false)
        );

        var report = Metrics.summarize(items);

        assertEquals(0.5, report.answerAccuracy(), 1e-9, "judgeError 不计正确 → 仅 1、4 → 2/4");
        assertEquals(2.0 / 3, report.citationAccuracy(), 1e-9, "有 cite 的 1、2、4,命中 1、4 → 2/3");
        assertEquals(0.5, report.abstainAccuracy(), 1e-9, "拒对 0 + 未误拒 1、4 → 2/4");
        assertEquals(0.0, report.abstainRecall(), 1e-9, "abstain 题 3 该拒未拒 → 0/1");
        assertEquals(1.0 / 3, report.falseAbstainRate(), 1e-9, "非 abstain 的 2 误拒 → 1/3");
        assertEquals(1, report.judgeErrors(), "2 号 judgeError 单独计数");
    }

    @Test
    void 全对与全错_指标落在边界() {
        var allRight = List.of(
                new Metrics.ItemResult(1, "factual", 1, false, true, true, false),
                new Metrics.ItemResult(2, "abstain", 1, false, false, false, true)
        );
        var right = Metrics.summarize(allRight);
        assertEquals(1.0, right.answerAccuracy(), 1e-9);
        assertEquals(1.0, right.citationAccuracy(), 1e-9);
        assertEquals(1.0, right.abstainAccuracy(), 1e-9);

        var allWrong = List.of(
                new Metrics.ItemResult(1, "factual", 0, false, false, true, true),
                new Metrics.ItemResult(2, "abstain", 0, false, false, false, false)
        );
        var wrong = Metrics.summarize(allWrong);
        assertEquals(0.0, wrong.answerAccuracy(), 1e-9);
        assertEquals(0.0, wrong.citationAccuracy(), 1e-9);
        assertEquals(0.0, wrong.abstainAccuracy(), 1e-9);
        assertEquals(1.0, wrong.falseAbstainRate(), 1e-9, "非 abstain 的 1 误拒 → 1/1");
    }

    @Test
    void 分母为0时指标为null_而非0() {
        var empty = Metrics.summarize(List.of());
        assertNull(empty.answerAccuracy());
        assertNull(empty.citationAccuracy());
        assertNull(empty.abstainAccuracy());
        assertNull(empty.abstainRecall());
        assertNull(empty.falseAbstainRate());
        assertEquals(0, empty.judgeErrors());

        var noCite = Metrics.summarize(List.of(
                new Metrics.ItemResult(1, "factual", 1, false, false, false, false)));
        assertNull(noCite.citationAccuracy(), "0 个 cite 题 → N/A,不能算成 0");

        var noAbstain = Metrics.summarize(List.of(
                new Metrics.ItemResult(1, "factual", 1, false, false, false, false)));
        assertNull(noAbstain.abstainRecall(), "0 个 abstain 题 → N/A");

        var allAbstain = Metrics.summarize(List.of(
                new Metrics.ItemResult(1, "abstain", 1, false, false, false, true)));
        assertNull(allAbstain.falseAbstainRate(), "全是 abstain 题 → 误拒率 N/A");
    }

    @Test
    void 拒答话术识别_包含即算拒答() {
        assertTrue(Metrics.isAbstainAnswer("文档中没有相关内容"));
        assertTrue(Metrics.isAbstainAnswer("文档中没有相关内容,原因如下"));
        assertFalse(Metrics.isAbstainAnswer("有明确答案"));
        assertFalse(Metrics.isAbstainAnswer(null));
    }
}
