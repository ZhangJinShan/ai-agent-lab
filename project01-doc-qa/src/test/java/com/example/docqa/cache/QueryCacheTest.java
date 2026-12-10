package com.example.docqa.cache;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class QueryCacheTest {

    private static final double THRESHOLD = 0.95;

    private static final String ORIGINAL = "登录接口的限流是多少?";

    private static final String PARAPHRASE = "同一个 IP 一分钟最多能登录几次?";

    private static final String UNRELATED = "明天的天气怎么样?";

    private QueryCache newCache() {
        return new QueryCache(new FakeSemanticEmbeddingModel(Map.of(
                ORIGINAL, new float[]{1f, 0f, 0f},
                PARAPHRASE, new float[]{0.99f, 0.14f, 0f},   // 余弦 ≈ 0.99,过阈值
                UNRELATED, new float[]{0f, 1f, 0f})), THRESHOLD);
    }

    @Test
    void 空缓存_未命中_统计只记miss() {
        QueryCache cache = newCache();

        assertTrue(cache.lookup(ORIGINAL).isEmpty());
        assertEquals(0, cache.hits());
        assertEquals(1, cache.misses());
    }

    @Test
    void 同义改写超阈值_命中并返回原答案() {
        QueryCache cache = newCache();
        cache.put(ORIGINAL, "单 IP 100 次/分钟 [接口文档.md#登录接口]");

        assertEquals("单 IP 100 次/分钟 [接口文档.md#登录接口]", cache.lookup(PARAPHRASE).orElseThrow());
        assertEquals(1, cache.hits());
        assertEquals(0, cache.misses());
        assertEquals(ORIGINAL, cache.lookupDetail(PARAPHRASE).matchedQuestion(), "误命中核对靠 matchedQuestion");
    }

    @Test
    void 不同问题低于阈值_不命中() {
        QueryCache cache = newCache();
        cache.put(ORIGINAL, "单 IP 100 次/分钟");

        assertTrue(cache.lookup(UNRELATED).isEmpty());
        assertTrue(cache.match(UNRELATED).score() < THRESHOLD);
        assertEquals(0, cache.hits());
    }

    @Test
    void 空回答不缓存_避免固化生成故障() {
        QueryCache cache = newCache();

        cache.put(ORIGINAL, "  ");
        cache.put(ORIGINAL, null);

        assertEquals(0, cache.size());
    }

    @Test
    void clear清空全部条目() {
        QueryCache cache = newCache();
        cache.put(ORIGINAL, "单 IP 100 次/分钟");

        cache.clear();

        assertEquals(0, cache.size());
        assertTrue(cache.lookup(ORIGINAL).isEmpty());
    }

    @Test
    void 阈值越界_构造即拒绝() {
        assertThrows(IllegalArgumentException.class, () -> new QueryCache(new FakeSemanticEmbeddingModel(), 0));
        assertThrows(IllegalArgumentException.class, () -> new QueryCache(new FakeSemanticEmbeddingModel(), 1.1));
    }
}
