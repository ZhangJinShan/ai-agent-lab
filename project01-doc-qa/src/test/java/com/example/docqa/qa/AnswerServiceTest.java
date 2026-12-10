package com.example.docqa.qa;

import com.example.docqa.cache.FakeSemanticEmbeddingModel;
import com.example.docqa.cache.QueryCache;
import com.example.docqa.retriever.FakeRetriever;
import com.example.docqa.retriever.RetrievedChunk;
import com.example.docqa.retriever.Retriever;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author zhangjinshan
 * @description: 主测试
 * @create: 2026/11/1
 **/
public class AnswerServiceTest {

    private static final double MIN_SCORE = 0.3; // 测试里写死,与真实配置解耦

    // ===== 5 个「有答案」:fake 给高分相关块 =====

    @Test
    void 登录限流_走回答路径_含来源_调了chat() {
        var retriever = new FakeRetriever(Map.of(
                "限流", List.of(new RetrievedChunk(
                        "登录接口限流为 100 次/分钟", "接口文档.md", "登录接口", 0.82))
        ));
        var fakeChat = new FakeAnswerGenerator();
        fakeChat.setAnswer("接口限流 100 次/分钟 [接口文档.md#登录接口]");
        var service = new AnswerService(retriever, fakeChat, MIN_SCORE);

        String result = service.answer("登录接口的限流是多少?");

        assertFalse(result.contains("文档中没有相关内容"), "有答案不应拒答");
        assertEquals(1, fakeChat.callCount(), "应调用一次 chat");
        assertTrue(fakeChat.lastPrompt().contains("接口文档.md#登录接口"), "fragments 应带来源");
        assertTrue(fakeChat.lastPrompt().contains("登录接口的限流是多少?"), "模板应含问题原文");
    }

    @Test
    void 密码锁定_走回答路径_含来源() {
        var retriever = new FakeRetriever(Map.of(
                "锁定", List.of(new RetrievedChunk(
                        "密码错 5 次锁定 30 分钟", "接口文档.md", "密码策略", 0.78))
        ));
        var fakeChat = new FakeAnswerGenerator();
        var service = new AnswerService(retriever, fakeChat, MIN_SCORE);

        String result = service.answer("密码错几次会锁定?");

        assertFalse(result.contains("文档中没有相关内容"));
        assertEquals(1, fakeChat.callCount());
        assertTrue(fakeChat.lastPrompt().contains("接口文档.md#密码策略"));
    }

    @Test
    void 改密码限流_走回答路径() {
        var retriever = new FakeRetriever(Map.of(
                "改密码", List.of(new RetrievedChunk(
                        "修改密码每分钟最多 3 次", "接口文档.md", "密码策略", 0.75))
        ));
        var service = new AnswerService(retriever, new FakeAnswerGenerator(), MIN_SCORE);
        assertFalse(service.answer("改密码有限流吗?").contains("文档中没有相关内容"));
    }

    @Test
    void readTimeout默认_走回答路径() {
        var retriever = new FakeRetriever(Map.of(
                "read-timeout", List.of(new RetrievedChunk(
                        "read-timeout 默认 60 秒", "配置说明.md", "超时配置", 0.71))
        ));
        var service = new AnswerService(retriever, new FakeAnswerGenerator(), MIN_SCORE);
        assertFalse(service.answer("read-timeout 默认多少?").contains("文档中没有相关内容"));
    }

    @Test
    void maxActive默认_走回答路径() {
        var retriever = new FakeRetriever(Map.of(
                "max-active", List.of(new RetrievedChunk(
                        "max-active 默认 8", "配置说明.md", "连接池", 0.73))
        ));
        var service = new AnswerService(retriever, new FakeAnswerGenerator(), MIN_SCORE);
        assertFalse(service.answer("max-active 默认多少?").contains("文档中没有相关内容"));
    }

    // ===== 3 个「幻觉诱导」:fake 给低分块(< 0.3) =====

    @Test
    void 灰度发布_低分确定性拒答_且不调chat() {
        var retriever = new FakeRetriever(Map.of(
                "灰度", List.of(new RetrievedChunk(
                        "灰度相关描述", "配置说明.md", "开关配置", 0.18)) // 低分
        ));
        var fakeChat = new FakeAnswerGenerator();
        var service = new AnswerService(retriever, fakeChat, MIN_SCORE);

        String result = service.answer("服务支持灰度发布吗?");

        assertEquals("文档中没有相关内容", result, "低分应拒答");
        assertEquals(0, fakeChat.callCount(), "拒答路径绝不能调 chat(行为级保证,比断言文案更本质)");
    }

    @Test
    void maxActive上限_低分拒答_且不调chat() {
        var retriever = new FakeRetriever(Map.of(
                "max-active 上限", List.of(new RetrievedChunk(
                        "无上限描述", "配置说明.md", "连接池", 0.12))
        ));
        var fakeChat = new FakeAnswerGenerator();
        var service = new AnswerService(retriever, fakeChat, MIN_SCORE);
        assertEquals("文档中没有相关内容", service.answer("max-active 最大能配多少?"));
        assertEquals(0, fakeChat.callCount());
    }

    @Test
    void 不存在配置项_空结果也拒答_且不调chat() {
        // 关键词完全不匹配 → FakeRetriever 返回空 → 也应拒答
        var retriever = new FakeRetriever(Map.of());
        var fakeChat = new FakeAnswerGenerator();
        var service = new AnswerService(retriever, fakeChat, MIN_SCORE);
        assertEquals("文档中没有相关内容", service.answer("某个不存在的配置项是多少?"));
        assertEquals(0, fakeChat.callCount());
    }

    @Test
    void 拒答补记忆_两条拒答路径都写入_且仍不调chat() {
        ChatMemory memory = MessageWindowChatMemory.builder().maxMessages(20).build();
        var fakeChat = new FakeAnswerGenerator();
        var lowScoreRetriever = new FakeRetriever(Map.of(
                "灰度", List.of(new RetrievedChunk("灰度相关描述", "配置说明.md", "开关配置", 0.18))));
        var emptyRetriever = new FakeRetriever(Map.of());
        String cid = "abstain-test";

        var lowService = new AnswerService(lowScoreRetriever, fakeChat, MIN_SCORE, cid, null, memory);
        var emptyService = new AnswerService(emptyRetriever, fakeChat, MIN_SCORE, cid, null, memory);

        assertEquals("文档中没有相关内容", lowService.answer("服务支持灰度发布吗?"));
        assertEquals("文档中没有相关内容", emptyService.answer("某个不存在的配置项是多少?"));

        assertEquals(4, memory.get(cid).size(), "每轮拒答应写入 user + assistant 两条");
        assertEquals(0, fakeChat.callCount(), "补记忆不能变成调 chat");
    }

    // ===== 空响应重试(任务 5:基线 id47/48/id12 出现过偶发空回答) =====

    @Test
    void 空响应_重试一次_第二次成功() {
        var retriever = new FakeRetriever(Map.of(
                "限流", List.of(new RetrievedChunk(
                        "登录接口限流为 100 次/分钟", "接口文档.md", "登录接口", 0.82))
        ));
        var flakyChat = new FakeAnswerGenerator();
        flakyChat.scriptAnswers("  ", "接口限流 100 次/分钟 [接口文档.md#登录接口]"); // 第一次空白,第二次正常
        var service = new AnswerService(retriever, flakyChat, MIN_SCORE);

        String result = service.answer("登录接口的限流是多少?");

        assertFalse(result.isBlank(), "重试后应拿到正常回答");
        assertEquals(2, flakyChat.callCount(), "空响应应触发恰好一次重试");
    }

    @Test
    void 空响应_重试仍空_原样返回不伪装成拒答() {
        var retriever = new FakeRetriever(Map.of(
                "限流", List.of(new RetrievedChunk(
                        "登录接口限流为 100 次/分钟", "接口文档.md", "登录接口", 0.82))
        ));
        var alwaysEmpty = new FakeAnswerGenerator();
        alwaysEmpty.scriptAnswers("", ""); // 两轮都空
        var service = new AnswerService(retriever, alwaysEmpty, MIN_SCORE);

        String result = service.answer("登录接口的限流是多少?");

        assertEquals("", result, "重试仍空原样返回,链路问题保持可观测");
        assertNotEquals("文档中没有相关内容", result, "生成失败不能伪装成拒答");
        assertEquals(2, alwaysEmpty.callCount(), "只重试一次,不无限重试");
    }

    // ===== 语义缓存:命中直接返回,不走检索/生成 =====

    private AnswerService serviceWithCache(Retriever retriever, FakeAnswerGenerator generator, QueryCache cache) {
        return new AnswerService(retriever, generator, MIN_SCORE, "default", null, null,
                "测试模板", cache);
    }

    @Test
    void 缓存命中_第二次不再调chat() {
        var retriever = new FakeRetriever(Map.of(
                "限流", List.of(new RetrievedChunk(
                        "登录接口限流为 100 次/分钟", "接口文档.md", "登录接口", 0.82))
        ));
        var fakeChat = new FakeAnswerGenerator();
        fakeChat.setAnswer("接口限流 100 次/分钟 [接口文档.md#登录接口]");
        var cache = new QueryCache(new FakeSemanticEmbeddingModel(), 0.95);
        var service = serviceWithCache(retriever, fakeChat, cache);

        assertEquals("接口限流 100 次/分钟 [接口文档.md#登录接口]", service.answer("登录接口的限流是多少?"));
        assertEquals("接口限流 100 次/分钟 [接口文档.md#登录接口]", service.answer("登录接口的限流是多少?"));

        assertEquals(1, fakeChat.callCount(), "命中缓存不应再调 chat");
        assertEquals(1, cache.hits());
        assertEquals(1, cache.misses());
    }

    @Test
    void 未接缓存_同问题两次都调chat() {
        var retriever = new FakeRetriever(Map.of(
                "限流", List.of(new RetrievedChunk("登录限流 100 次/分钟", "接口文档.md", "登录接口", 0.82))
        ));
        var fakeChat = new FakeAnswerGenerator();
        var service = new AnswerService(retriever, fakeChat, MIN_SCORE);

        service.answer("登录接口的限流是多少?");
        service.answer("登录接口的限流是多少?");

        assertEquals(2, fakeChat.callCount(), "没接缓存时行为不变");
    }

    @Test
    void 空回答不写缓存_下次仍重试生成() {
        var retriever = new FakeRetriever(Map.of(
                "限流", List.of(new RetrievedChunk("登录限流 100 次/分钟", "接口文档.md", "登录接口", 0.82))
        ));
        var alwaysEmpty = new FakeAnswerGenerator();
        alwaysEmpty.scriptAnswers("", "", "", "");
        var cache = new QueryCache(new FakeSemanticEmbeddingModel(), 0.95);
        var service = serviceWithCache(retriever, alwaysEmpty, cache);

        service.answer("登录接口的限流是多少?");
        service.answer("登录接口的限流是多少?");

        assertEquals(4, alwaysEmpty.callCount(), "空回答不缓存,第二轮仍各重试一次");
        assertEquals(0, cache.size());
    }

    @Test
    void 拒答也缓存_第二次不再重复检索() {
        var retriever = new FakeRetriever(Map.of(
                "灰度", List.of(new RetrievedChunk("灰度相关描述", "配置说明.md", "开关配置", 0.18))
        ));
        var fakeChat = new FakeAnswerGenerator();
        var cache = new QueryCache(new FakeSemanticEmbeddingModel(), 0.95);
        var service = serviceWithCache(retriever, fakeChat, cache);

        assertEquals("文档中没有相关内容", service.answer("服务支持灰度发布吗?"));
        assertEquals("文档中没有相关内容", service.answer("服务支持灰度发布吗?"));

        assertEquals(1, cache.size());
        assertEquals(1, cache.hits());
        assertEquals(0, fakeChat.callCount());
    }

}
