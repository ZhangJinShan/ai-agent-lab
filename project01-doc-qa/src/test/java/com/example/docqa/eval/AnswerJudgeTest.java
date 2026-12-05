package com.example.docqa.eval;

import com.example.docqa.exception.JudgeException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author zhangjinshan
 * @description: judge 解析、重试与留档:坏输出绝不静默变成分数
 * @create: 2026/12/6
 **/
public class AnswerJudgeTest {

    private static final EvalQuestion ABSTAIN_Q = new EvalQuestion(
            7, "max-active 最大能配到多少?", "文档中没有相关内容", "abstain", null);

    private JudgeVerdict judgeWith(FakeJudgeChatModel model) {
        return new AnswerJudge(ChatClient.create(model)).judge(ABSTAIN_Q, "文档中没有相关内容");
    }

    @Test
    void 正常JSON_返回分数理由与原始输出() {
        String raw = "{\"score\": 1, \"reason\": \"明确拒答,未编造上限\"}";
        var model = new FakeJudgeChatModel(raw);

        var verdict = judgeWith(model);

        assertEquals(1, verdict.score());
        assertEquals("明确拒答,未编造上限", verdict.reason());
        assertEquals(raw, verdict.rawResponse(), "判分要可审计,原文必须留档");
        assertEquals(1, model.callCount());
    }

    @Test
    void 带Markdown围栏的JSON_剥壳后正常解析() {
        String raw = "```json\n{\"score\": 0, \"reason\": \"回答编造了上限\"}\n```";
        var verdict = judgeWith(new FakeJudgeChatModel(raw));

        assertEquals(0, verdict.score());
        assertEquals("回答编造了上限", verdict.reason());
    }

    @Test
    void 坏JSON重试成功_第二次prompt带上次坏输出() {
        var model = new FakeJudgeChatModel("这不是 JSON", "{\"score\": 1, \"reason\": \"拒答正确\"}");

        var verdict = judgeWith(model);

        assertEquals(1, verdict.score());
        assertEquals(2, model.callCount(), "第一次解析失败应重试 1 次");
        assertTrue(model.userPromptAt(1).contains("你上一次的输出"), "重试要带坏输出");
        assertTrue(model.userPromptAt(1).contains("这不是 JSON"));
    }

    @Test
    void 两次都解析失败_抛JudgeException不返回默认分() {
        var model = new FakeJudgeChatModel("第一次坏", "第二次坏");

        JudgeException ex = assertThrows(JudgeException.class, () -> judgeWith(model));

        assertEquals(2, model.callCount());
        assertEquals("第二次坏", ex.rawResponse(), "留档的应是最后一次的原始输出");
    }

    @Test
    void score非法或reason空白_都算解析失败走重试() {
        var badScore = new FakeJudgeChatModel(
                "{\"score\": 2, \"reason\": \"分数越界\"}", "{\"score\": 1, \"reason\": \"ok\"}");
        assertEquals(1, judgeWith(badScore).score());
        assertEquals(2, badScore.callCount());

        var blankReason = new FakeJudgeChatModel(
                "{\"score\": 1, \"reason\": \"  \"}", "{\"score\": 0, \"reason\": \"ok\"}");
        assertEquals(0, judgeWith(blankReason).score());
        assertEquals(2, blankReason.callCount());
    }

    @Test
    void 判分细则与问题原文都进user_prompt_便于抽查() {
        var model = new FakeJudgeChatModel("{\"score\": 1, \"reason\": \"ok\"}");

        judgeWith(model);

        String userPrompt = model.userPromptAt(0);
        assertTrue(userPrompt.contains(ABSTAIN_Q.question()), "问题原文要进 prompt");
        assertTrue(userPrompt.contains("<expected>"), "判分细则要单独成段,便于人工抽查");
        assertTrue(userPrompt.contains("文档中没有相关内容"));
        assertTrue(userPrompt.contains("<actual>"), "实际回答要单独成段");
    }

    @Test
    void actual为null_渲染为空串不抛NPE() {
        var model = new FakeJudgeChatModel("{\"score\": 0, \"reason\": \"空回答\"}");

        var verdict = new AnswerJudge(ChatClient.create(model)).judge(ABSTAIN_Q, null);

        assertEquals(0, verdict.score());
        assertTrue(model.userPromptAt(0).contains("<actual>"));
    }
}
