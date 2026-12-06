package com.example.docqa.runner;

import com.example.docqa.config.DocQaProperties;
import com.example.docqa.ingest.IndexService;
import com.example.docqa.prompt.AnswerPromptLoader;
import com.example.docqa.qa.AnswerService;
import com.example.docqa.qa.ChatClientAnswerGenerator;
import com.example.docqa.qa.QueryRewriter;
import com.example.docqa.retriever.Retriever;
import com.example.docqa.tool.DocQaTools;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * @author zhangjinshan
 * @description: 问答对照演示 Runner;索引由 IndexService 维护
 * @create: 2026/11/1
 **/
@ConditionalOnProperty(name = "doc-qa.runner.doc", havingValue = "true")
@Component
public class DocCommandLineRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DocCommandLineRunner.class);

    private final IndexService indexService;
    private final VectorStore vectorStore;
    private final ChatClient chatClient;
    private final int topK;
    private final double minScore;
    private final QueryRewriter queryRewriter;
    private final ChatMemory chatMemory;

    private final ChatClient agenticClient;

    /** 按 prompt-version 加载的回答模板;路径 A/B 共用同一份,控制变量 */
    private final String answerTemplate;

    public DocCommandLineRunner(IndexService indexService,
                                VectorStore vectorStore,
                                @Qualifier(value = "chatClient") ChatClient chatClient,
                                DocQaProperties props,
                                QueryRewriter queryRewriter,
                                ChatMemory chatMemory,
                                @Qualifier(value = "agenticClient") ChatClient agenticClient) {
        this.indexService = indexService;
        this.vectorStore = vectorStore;
        this.chatClient = chatClient;
        this.topK = props.getRetrieve().getTopK();
        this.minScore = props.getRetrieve().getMinScore();
        this.queryRewriter = queryRewriter;
        this.chatMemory = chatMemory;
        this.agenticClient = agenticClient;
        this.answerTemplate = AnswerPromptLoader.load(props.getAnswer().getPromptVersion());
    }

    @Override
    public void run(@NotNull String... args) throws Exception {

        Retriever retriever = initRetriever();

        // 路径 A
        AnswerService answerService = new AnswerService(retriever, new ChatClientAnswerGenerator(chatClient), minScore, "w7d4-A", queryRewriter, chatMemory, answerTemplate);

        // 路径 B
        DocQaTools docQaTools = new DocQaTools(retriever, minScore);

        List<String> questions = List.of(
                "你好,你是谁?",
                "登录接口的限流是多少?",
                "登录限流和密码锁定策略,哪个更严格?",
                "明天的天气怎么样?"
        );

        for (String q : questions) {
            String a = answerService.answer(q);
            log.info("[A] {} → {}", q, a);

            String b = agenticClient.prompt()
                    .system(answerTemplate)   // 与路径 A 同一份模板,控制变量
                    .user(q)
                    .tools(docQaTools)
                    .call().content();
            log.info("[B] {} → {}", q, b);
        }
    }


    /** 索引由 IndexService 保证,这里只装配检索器 */
    private Retriever initRetriever() {
        indexService.ensureIndexed();
        return new Retriever(vectorStore, topK);
    }
}
