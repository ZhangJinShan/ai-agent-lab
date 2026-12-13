package com.example.docqa.eval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author zhangjinshan
 * @description: 引用判定:source 精确、heading 宽松 contains
 * @create: 2026/12/6
 **/
public class CitationCheckerTest {

    @Test
    void 标准格式_抽取与命中() {
        String answer = "限流 100 次/分钟 [来源:接口文档.md#登录接口]。";
        List<CitationChecker.Citation> citations = CitationChecker.extract(answer);

        assertEquals(1, citations.size());
        assertEquals("接口文档.md", citations.get(0).source());
        assertEquals("登录接口", citations.get(0).heading());
        assertTrue(CitationChecker.isAccurate(answer, "接口文档.md#登录接口"));
    }

    @Test
    void 全角冒号_抽取与命中() {
        String answer = "限流 100 次/分钟 [来源：接口文档.md#登录接口]。";
        List<CitationChecker.Citation> citations = CitationChecker.extract(answer);

        assertEquals(1, citations.size());
        assertEquals("接口文档.md", citations.get(0).source());
        assertEquals("登录接口", citations.get(0).heading());
        assertTrue(CitationChecker.isAccurate(answer, "接口文档.md#登录接口"));
    }

    @Test
    void 半角全角混排_逐条命中() {
        String answer = "[来源:接口文档.md#登录接口] [来源：配置说明.md#超时配置]";
        assertEquals(2, CitationChecker.extract(answer).size());
        assertTrue(CitationChecker.isAccurate(answer, "接口文档.md#登录接口"));
        assertTrue(CitationChecker.isAccurate(answer, "配置说明.md#超时配置"));
    }

    @Test
    void heading走样_包含即命中() {
        String answer = "[来源:接口文档.md#登录接口(注意事项)]";
        assertTrue(CitationChecker.isAccurate(answer, "接口文档.md#登录接口"));
    }

    @Test
    void source不一致_heading相同也不命中() {
        assertFalse(CitationChecker.isAccurate("[来源:其他文档.md#登录接口]", "接口文档.md#登录接口"));
    }

    @Test
    void 无引用_不命中() {
        assertFalse(CitationChecker.isAccurate("限流 100 次/分钟", "接口文档.md#登录接口"));
        assertTrue(CitationChecker.extract("完全没有引用标注").isEmpty());
    }

    @Test
    void 一答多引_命中任一即可() {
        String answer = "[来源:配置说明.md#超时配置] [来源:接口文档.md#登录接口] [来源:接口文档.md#错误码表]";
        assertEquals(3, CitationChecker.extract(answer).size());
        assertTrue(CitationChecker.isAccurate(answer, "接口文档.md#登录接口"));
        assertTrue(CitationChecker.isAccurate(answer, "配置说明.md#超时配置"));
        assertFalse(CitationChecker.isAccurate(answer, "故障手册.md#故障等级定义"));
    }

    @Test
    void 期望引用为空_视为无需引用() {
        assertTrue(CitationChecker.isAccurate("任意回答", null));
        assertTrue(CitationChecker.isAccurate("任意回答", "   "));
    }

    @Test
    void 期望引用无井号_格式非法不命中() {
        assertFalse(CitationChecker.isAccurate("[来源:接口文档.md#登录接口]", "接口文档.md"));
    }
}
