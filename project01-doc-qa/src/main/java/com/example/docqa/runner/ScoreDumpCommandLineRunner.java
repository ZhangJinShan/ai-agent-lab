package com.example.docqa.runner;

import com.example.docqa.config.DocQaProperties;
import com.example.docqa.eval.DatasetLoader;
import com.example.docqa.eval.EvalQuestion;
import com.example.docqa.ingest.IndexService;
import com.example.docqa.retriever.RetrievedChunk;
import com.example.docqa.retriever.Retriever;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * @author zhangjinshan
 * @description: 离线打分:逐题只做检索,输出每题 top1 分数 → eval/topscores.csv,
 *               供拒答阈值(min-score)离线扫描用,不调 chat、不判分;
 *               阈值是拒答的后处理,扫描不必重跑回答与 judge
 * @create: 2026/12/8
 **/
@Slf4j
@ConditionalOnProperty(name = "doc-qa.runner.dump-scores", havingValue = "true")
@Component
public class ScoreDumpCommandLineRunner implements CommandLineRunner {

    private static final String OUTPUT = "eval/topscores.csv";

    private final IndexService indexService;

    private final VectorStore vectorStore;

    private final int topK;

    private final String datasetPath;

    public ScoreDumpCommandLineRunner(IndexService indexService,
                                      VectorStore vectorStore,
                                      DocQaProperties props) {
        this.indexService = indexService;
        this.vectorStore = vectorStore;
        this.topK = props.getRetrieve().getTopK();
        this.datasetPath = props.getEval().getDataset();
    }

    @Override
    public void run(@NotNull String... args) throws Exception {
        indexService.ensureIndexed();
        Retriever retriever = new Retriever(vectorStore, topK);
        List<EvalQuestion> questions = new DatasetLoader().load(Path.of(datasetPath));

        StringBuilder csv = new StringBuilder("id,type,top1Score,top1Source\n");
        int empty = 0;
        for (EvalQuestion q : questions) {
            List<RetrievedChunk> chunks = retriever.retrieve(q.question());
            String score = "0.0";
            String source = "-";
            if (chunks.isEmpty()) {
                empty++;
            } else {
                // similaritySearch 按分数降序返回,首元素即 top1
                RetrievedChunk top1 = chunks.get(0);
                score = String.format("%.4f", top1.score());
                source = top1.source() + "#" + top1.heading();
            }
            csv.append(q.id()).append(',')
                    .append(q.type()).append(',')
                    .append(score).append(',')
                    .append(source).append('\n');
        }
        Files.writeString(Path.of(OUTPUT), csv.toString(), StandardCharsets.UTF_8);
        log.info("打分完成: total={}, 空检索={}, 输出={}", questions.size(), empty, OUTPUT);
    }
}
