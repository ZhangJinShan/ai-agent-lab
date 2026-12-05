package com.example.docqa.runner;

import com.example.docqa.eval.AnswerJudge;
import com.example.docqa.eval.EvalRunner;
import com.example.docqa.eval.RunSummary;
import com.example.docqa.ingest.IndexService;
import com.example.docqa.qa.AnswerService;
import com.example.docqa.qa.ChatClientAnswerGenerator;
import com.example.docqa.retriever.Retriever;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * @author zhangjinshan
 * @description: Eval Command Line Runner
 * @create: 2026/11/8
 **/
@Slf4j
@ConditionalOnProperty(name = "doc-qa.runner.eval", havingValue = "true")
@Component
public class EvalCommandLineRunner implements CommandLineRunner {

    private final IndexService indexService;

    private final VectorStore vectorStore;

    private final ChatClient agenticClient;

    private final int topK;

    private final double minScore;

    public EvalCommandLineRunner(IndexService indexService,
                                 VectorStore vectorStore,
                                 @Qualifier("agenticClient") ChatClient agenticClient,
                                 @Value("${doc-qa.retrieval.top-k:5}") int topK,
                                 @Value("${doc-qa.retrieval.min-score:0.37}") double minScore) {
        this.indexService = indexService;
        this.vectorStore = vectorStore;
        this.agenticClient = agenticClient;
        this.topK = topK;
        this.minScore = minScore;
    }

    @Override
    public void run(@NotNull String... args) throws Exception {
        Retriever retriever = initRetriever();
        AnswerService answerService = new AnswerService(retriever, new ChatClientAnswerGenerator(agenticClient), minScore);
        EvalRunner runner = new EvalRunner(answerService, new AnswerJudge(agenticClient));

        for (int i = 2; i < 4; i++) {
            RunSummary summary = runner.run(Path.of("eval/dataset-50.jsonl"), Path.of("eval/results-run-50-"+i+".md"));
            log.info("评估完成: {}", summary);
        }
    }

    /** 索引由 IndexService 保证,这里只装配检索器 */
    private Retriever initRetriever() {
        indexService.ensureIndexed();
        return new Retriever(vectorStore, topK);
    }
}
