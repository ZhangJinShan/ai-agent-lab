package com.example.docqa.runner;

import com.example.docqa.cache.QueryCache;
import com.example.docqa.config.DocQaProperties;
import com.example.docqa.eval.AnswerJudge;
import com.example.docqa.prompt.AnswerPromptLoader;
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

    private final String datasetPath;

    private final String outputPath;

    /** 按 prompt-version 加载的回答模板;实验切版本只动配置 */
    private final String answerTemplate;

    private final QueryCache queryCache;

    private final boolean cacheEnabled;

    public EvalCommandLineRunner(IndexService indexService,
                                 VectorStore vectorStore,
                                 @Qualifier("agenticClient") ChatClient agenticClient,
                                 DocQaProperties props,
                                 QueryCache queryCache) {
        this.indexService = indexService;
        this.vectorStore = vectorStore;
        this.agenticClient = agenticClient;
        this.topK = props.getRetrieve().getTopK();
        this.minScore = props.getRetrieve().getMinScore();
        this.datasetPath = props.getEval().getDataset();
        this.outputPath = props.getEval().getOutput();
        this.answerTemplate = AnswerPromptLoader.load(props.getAnswer().getPromptVersion());
        this.queryCache = queryCache;
        this.cacheEnabled = props.getCache().isEnabled();
    }

    @Override
    public void run(@NotNull String... args) throws Exception {
        Retriever retriever = initRetriever();
        AnswerService answerService = new AnswerService(retriever, new ChatClientAnswerGenerator(agenticClient), minScore, "default", null, null, answerTemplate,
                cacheEnabled ? queryCache : null);
        EvalRunner runner = new EvalRunner(answerService, new AnswerJudge(agenticClient));

        RunSummary summary = runner.run(Path.of(datasetPath), Path.of(outputPath));
        log.info("评估完成: dataset={}, output={}, {}", datasetPath, outputPath, summary);
    }

    /** 索引由 IndexService 保证,这里只装配检索器 */
    private Retriever initRetriever() {
        indexService.ensureIndexed();
        return new Retriever(vectorStore, topK);
    }
}
