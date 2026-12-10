package com.example.docqa.qa;

import com.example.docqa.cache.QueryCache;
import com.example.docqa.prompt.AnswerPromptLoader;
import com.example.docqa.retriever.RetrievedChunk;
import com.example.docqa.retriever.Retriever;
import com.example.docqa.tool.Fragments;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.List;
import java.util.Optional;

/**
 * @author zhangjinshan
 * @description: 问答主链路：检索 → 拼引用片段 → 调用 chat → 带引用回答;
 *               回答模板来自 prompts/answer-{version}.md,按 doc-qa.answer.prompt-version 加载
 * @create: 2026/11/1
 **/
public class AnswerService {

    private final static Logger logger = LoggerFactory.getLogger(AnswerService.class);

    private final Retriever retriever;

    private final AnswerGenerator answerGenerator;

    private final double minScore;

    // 多轮记忆的会话标识;默认 "default" 即让同一 AnswerService 实例共享上下文
    private final String conversationId;

    private final QueryRewriter queryRewriter;

    private final ChatMemory chatMemory;

    private final String systemTemplate;

    /** 语义缓存,可选:评估跑批默认不接,换措辞实验显式传入 */
    private final QueryCache queryCache;

    public AnswerService(Retriever retriever, AnswerGenerator answerGenerator, double minScore) {
       this(retriever, answerGenerator, minScore, "default");
    }

    public AnswerService(Retriever retriever, AnswerGenerator answerGenerator, double minScore, String conversationId) {
       this(retriever, answerGenerator, minScore, conversationId, null);
    }

    public AnswerService(Retriever retriever, AnswerGenerator answerGenerator, double minScore, String conversationId, QueryRewriter queryRewriter) {
        this(retriever, answerGenerator, minScore, conversationId, queryRewriter, null);
    }

    /** 短构造器默认 v1 模板,供测试用;生产装配一律走 7 参构造器显式传版本化模板 */
    public AnswerService(Retriever retriever, AnswerGenerator answerGenerator, double minScore, String conversationId, QueryRewriter queryRewriter, ChatMemory chatMemory) {
        this(retriever, answerGenerator, minScore, conversationId, queryRewriter, chatMemory, AnswerPromptLoader.load("v1"));
    }

    public AnswerService(Retriever retriever, AnswerGenerator answerGenerator, double minScore, String conversationId, QueryRewriter queryRewriter, ChatMemory chatMemory, String systemTemplate) {
        this(retriever, answerGenerator, minScore, conversationId, queryRewriter, chatMemory, systemTemplate, null);
    }

    public AnswerService(Retriever retriever, AnswerGenerator answerGenerator, double minScore, String conversationId, QueryRewriter queryRewriter, ChatMemory chatMemory, String systemTemplate, QueryCache queryCache) {
        this.retriever = retriever;
        this.answerGenerator = answerGenerator;
        this.minScore = minScore;
        this.conversationId = conversationId;
        this.queryRewriter = queryRewriter;
        this.chatMemory = chatMemory;
        this.systemTemplate = systemTemplate;
        this.queryCache = queryCache;
    }

    public String answer(String question) {

        // 缓存按原始问题命中:改写依赖多轮上下文,同一句话在不同会话里可能不同答,故放在改写前
        if (queryCache != null) {
            Optional<String> cached = queryCache.lookup(question);
            if (cached.isPresent()) {
                recordTurn(question, cached.get());
                return cached.get();
            }
        }

        // 改写后的独立问题走检索，后续链路不变
        String effectiveQuestion = (queryRewriter != null) ? queryRewriter.rewrite(conversationId, question) : question;

        // 1. 检索 top-5
        List<RetrievedChunk> chunks = retriever.retrieve(effectiveQuestion);
        if (chunks.isEmpty()) {
            logger.info("No chunks found for question {}", effectiveQuestion);
            recordTurn(question, "文档中没有相关内容");
            return cache(question, "文档中没有相关内容");
        }
        logger.info("question={}, top_1.source={}, top_1.score={}", effectiveQuestion, chunks.get(0).source() + "#" + chunks.get(0).heading(), chunks.get(0).score());
        if (chunks.get(0).score() < this.minScore) {
            logger.info("拒答: question={}, top_1.score={}", effectiveQuestion, chunks.get(0).score());
            recordTurn(question, "文档中没有相关内容");
            return cache(question, "文档中没有相关内容");
        }
        // 2. 拼 fragments → 每块格式[来源: {source}#{heading}]\n{text}\n\n
        String fragments = Fragments.format(chunks);
        // 3. 把 fragments + question 填进回答模板
        String userPrompt = buildUserPrompt(fragments, effectiveQuestion);
        // 4. 调 chat, 拿回文本。空响应偶发(v2 基线 id12 run2、v1 的 id47/48),重试一次;
        //    仍空则原样返回——链路问题保持可观测,不伪装成拒答
        String answer = answerGenerator.generate(systemTemplate, userPrompt, conversationId);
        if (answer == null || answer.isBlank()) {
            logger.warn("生成结果为空,重试 1 次: question={}", effectiveQuestion);
            answer = answerGenerator.generate(systemTemplate, userPrompt, conversationId);
        }
        return cache(question, answer);
    }

    private String cache(String question, String answer) {
        if (queryCache != null) {
            queryCache.put(question, answer);
        }
        return answer;
    }

    /** 拒答/缓存命中不进模型,但要补这一轮对话,否则后续追问的记忆链断;没接记忆时跳过 */
    private void recordTurn(String question, String answer) {
        if (chatMemory == null) {
            return;
        }
        chatMemory.add(conversationId, List.of(
                new UserMessage(question),
                new AssistantMessage(answer)));
    }

    private String buildUserPrompt(String fragments, String question) {
        // 自己调措辞:片段按 score 降序放(检索已排序);要不要 few-shot 示例你自己试,理由写注释
        return """
                <fragments>
                %s
                </fragments>
                问题:%s
                """.formatted(fragments, question);
    }
}
