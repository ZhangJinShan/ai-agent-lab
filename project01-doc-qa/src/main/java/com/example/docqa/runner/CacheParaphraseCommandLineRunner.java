package com.example.docqa.runner;

import com.example.docqa.cache.QueryCache;
import com.example.docqa.config.DocQaProperties;
import com.example.docqa.ingest.IndexService;
import com.example.docqa.prompt.AnswerPromptLoader;
import com.example.docqa.qa.AnswerGenerator;
import com.example.docqa.qa.AnswerService;
import com.example.docqa.qa.ChatClientAnswerGenerator;
import com.example.docqa.retriever.Retriever;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * @author zhangjinshan
 * @description: 语义缓存换措辞实测:10 对原题/改写题走真实 embedding + chat,
 *               记录命中率、串题误命中、chat 调用减少量 → eval/results-w9-cache-paraphrase.md
 * @create: 2026/12/9
 **/
@Slf4j
@ConditionalOnProperty(name = "doc-qa.runner.cache-paraphrase", havingValue = "true")
@Component
public class CacheParaphraseCommandLineRunner implements CommandLineRunner {

    private static final String SCAN_PATH = "eval/results-w9-cache-threshold-scan.md";

    private final IndexService indexService;

    private final VectorStore vectorStore;

    private final ChatClient agenticClient;

    private final EmbeddingModel embeddingModel;

    private final int topK;

    private final double minScore;

    private final double threshold;

    private final String answerTemplate;

    /** 只算 embedding 扫阈值,不调 chat:0.95 全未命中后的追因实验 */
    private final boolean embeddingsOnly;

    private final String pairsPath;

    private final String outputPath;

    public CacheParaphraseCommandLineRunner(IndexService indexService,
                                            VectorStore vectorStore,
                                            @Qualifier("agenticClient") ChatClient agenticClient,
                                            EmbeddingModel embeddingModel,
                                            DocQaProperties props,
                                            @Value("${doc-qa.runner.cache-paraphrase.embeddings-only:false}") boolean embeddingsOnly,
                                            @Value("${doc-qa.runner.cache-paraphrase.pairs:eval/paraphrase-pairs.jsonl}") String pairsPath,
                                            @Value("${doc-qa.runner.cache-paraphrase.output:eval/results-w9-cache-paraphrase.md}") String outputPath) {
        this.indexService = indexService;
        this.vectorStore = vectorStore;
        this.agenticClient = agenticClient;
        this.embeddingModel = embeddingModel;
        this.topK = props.getRetrieve().getTopK();
        this.minScore = props.getRetrieve().getMinScore();
        this.threshold = props.getCache().getSimilarityThreshold();
        this.answerTemplate = AnswerPromptLoader.load(props.getAnswer().getPromptVersion());
        this.embeddingsOnly = embeddingsOnly;
        this.pairsPath = pairsPath;
        this.outputPath = outputPath;
    }

    @Override
    public void run(@NotNull String... args) throws Exception {
        JsonMapper mapper = new JsonMapper();
        List<Pair> pairs = loadPairs(mapper);
        if (embeddingsOnly) {
            scanThresholds(pairs);
            return;
        }

        indexService.ensureIndexed();
        Retriever retriever = new Retriever(vectorStore, topK);
        QueryCache cache = new QueryCache(embeddingModel, threshold);
        CountingGenerator generator = new CountingGenerator(new ChatClientAnswerGenerator(agenticClient));
        AnswerService answerService = new AnswerService(retriever, generator, minScore,
                "default", null, null, answerTemplate, cache);

        StringBuilder md = new StringBuilder("# 语义缓存换措辞实测(W9D4)\n\n")
                .append("- 阈值: ").append(threshold).append("(问题 embedding 余弦相似度)\n")
                .append("- 对照组: 原题先问,改写题后问;命中=改写题没有再调 chat\n")
                .append("- 误命中: 改写题匹配到别的原题,或后一道原题命中了前面的缓存\n\n")
                .append("| # | type | 原题 | 改写题 | 改写相似度 | 匹配到 | 命中 | chat 调用(改写) | 答案一致 | 备注 |\n")
                .append("|---|---|---|---|---|---|---|---|---|---|\n");

        int hits = 0;
        int falseHits = 0;
        int paraphraseCalls = 0;
        double simSum = 0.0;
        double simMin = Double.MAX_VALUE;
        double simMax = 0.0;

        for (Pair pair : pairs) {
            QueryCache.LookupResult pre = cache.match(pair.original);
            boolean preFalseHit = pre.hit();
            if (preFalseHit) {
                falseHits++;
            }

            String originalAnswer = answerService.answer(pair.original);
            QueryCache.LookupResult match = cache.match(pair.paraphrase);
            boolean selfHit = match.hit() && pair.original.equals(match.matchedQuestion());
            boolean crossHit = match.hit() && !selfHit;
            if (crossHit) {
                falseHits++;
            }

            int before = generator.calls;
            String paraphraseAnswer = answerService.answer(pair.paraphrase);
            int calls = generator.calls - before;
            paraphraseCalls += calls;
            boolean worked = selfHit && calls == 0;
            if (worked) {
                hits++;
            }
            simSum += match.score();
            simMin = Math.min(simMin, match.score());
            simMax = Math.max(simMax, match.score());

            String note = preFalseHit ? "原题串题(命中 " + pre.matchedQuestion() + ")"
                    : crossHit ? "改写串题" : worked ? "" : "未命中,走完整链路";
            md.append("| ").append(pair.id)
                    .append(" | ").append(pair.type)
                    .append(" | ").append(cell(pair.original))
                    .append(" | ").append(cell(pair.paraphrase))
                    .append(" | ").append(String.format("%.4f", match.score()))
                    .append(" | ").append(cell(match.matchedQuestion()))
                    .append(" | ").append(worked ? "是" : "否")
                    .append(" | ").append(calls)
                    .append(" | ").append(Objects.equals(originalAnswer, paraphraseAnswer) ? "是" : "否")
                    .append(" | ").append(note)
                    .append(" |\n");
        }

        double avg = pairs.isEmpty() ? 0.0 : simSum / pairs.size();
        md.append("\n## 汇总\n\n")
                .append("- 命中率: ").append(hits).append('/').append(pairs.size())
                .append(" (").append(String.format("%.1f%%", 100.0 * hits / pairs.size())).append(")\n")
                .append("- 误命中数: ").append(falseHits).append('\n')
                .append("- 改写题 chat 调用次数: ").append(paraphraseCalls)
                .append(" (未命中的题各 1 次)\n")
                .append("- 改写相似度: min ").append(String.format("%.4f", simMin))
                .append(" / avg ").append(String.format("%.4f", avg))
                .append(" / max ").append(String.format("%.4f", simMax)).append('\n')
                .append("- 缓存命中/未命中计数: ").append(cache.hits()).append('/').append(cache.misses()).append('\n');

        Files.createDirectories(Path.of(outputPath).getParent());
        Files.writeString(Path.of(outputPath), md.toString(), StandardCharsets.UTF_8);
        log.info("缓存换措辞实测完成: 命中={}/{}, 误命中={}, 输出={}", hits, pairs.size(), falseHits, outputPath);
    }

    private List<Pair> loadPairs(JsonMapper mapper) throws Exception {
        List<Pair> pairs = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of(pairsPath), StandardCharsets.UTF_8)) {
            if (!line.isBlank()) {
                pairs.add(mapper.readValue(line, Pair.class));
            }
        }
        return pairs;
    }

    /** 0.95 全未命中后的追因:20 个问题的 embedding 已算好,扫多档阈值只花 embedding 的钱 */
    private void scanThresholds(List<Pair> pairs) throws Exception {
        List<String> labels = new ArrayList<>();
        List<float[]> vectors = new ArrayList<>();
        for (Pair pair : pairs) {
            labels.add("O:" + pair.id);
            vectors.add(embeddingModel.embed(pair.original));
            labels.add("P:" + pair.id);
            vectors.add(embeddingModel.embed(pair.paraphrase));
        }

        StringBuilder md = new StringBuilder("# 缓存阈值离线扫描(W9D4)\n\n")
                .append("- 纯 embedding 计算,无 chat;与线上同一余弦口径(QueryCache.cosine)\n")
                .append("- 改写命中 = 改写题与自己的原题相似度 ≥ t 且高于其他原题\n\n")
                .append("| 阈值 | 改写命中(共 ").append(pairs.size()).append(") | 改写串题 | 原题互撞 | 注释 |\n")
                .append("|---|---|---|---|---|\n");
        for (double t : new double[]{0.60, 0.65, 0.70, 0.75, 0.80, 0.85, 0.90, 0.95}) {
            int selfHits = 0;
            int paraFalseHits = 0;
            int originCollisions = 0;
            for (int i = 0; i < pairs.size(); i++) {
                int paraIdx = 2 * i + 1;
                int bestOriginal = -1;
                double bestScore = -1.0;
                for (int j = 0; j < pairs.size(); j++) {
                    int originalIdx = 2 * j;
                    double score = QueryCache.cosine(vectors.get(paraIdx), vectors.get(originalIdx));
                    if (score > bestScore) {
                        bestScore = score;
                        bestOriginal = j;
                    }
                }
                if (bestScore >= t) {
                    if (bestOriginal == i) {
                        selfHits++;
                    } else {
                        paraFalseHits++;
                    }
                }
            }
            for (int i = 0; i < pairs.size(); i++) {
                for (int j = i + 1; j < pairs.size(); j++) {
                    if (QueryCache.cosine(vectors.get(2 * i), vectors.get(2 * j)) >= t) {
                        originCollisions++;
                    }
                }
            }
            md.append("| ").append(String.format("%.2f", t))
                    .append(" | ").append(selfHits)
                    .append(" | ").append(paraFalseHits)
                    .append(" | ").append(originCollisions)
                    .append(" | ").append(t == threshold ? "当前配置" : "")
                    .append(" |\n");
        }
        md.append("\n## 各对改写 ↔ 原题相似度\n\n");
        for (int i = 0; i < pairs.size(); i++) {
            md.append("- ").append(pairs.get(i).id).append(": ")
                    .append(String.format("%.4f", QueryCache.cosine(vectors.get(2 * i + 1), vectors.get(2 * i))))
                    .append(" (").append(labels.get(2 * i + 1)).append(" → ").append(labels.get(2 * i)).append(")\n");
        }

        Files.writeString(Path.of(SCAN_PATH), md.toString(), StandardCharsets.UTF_8);
        log.info("缓存阈值扫描完成: 输出={}", SCAN_PATH);
    }

    private static String cell(String text) {
        if (text == null) {
            return "-";
        }
        return text.replace("|", "\\|").replace("\n", " ");
    }

    private static class CountingGenerator implements AnswerGenerator {

        private final AnswerGenerator delegate;

        private int calls;

        CountingGenerator(AnswerGenerator delegate) {
            this.delegate = delegate;
        }

        @Override
        public String generate(String systemPrompt, String userPrompt, String conversationId) {
            calls++;
            return delegate.generate(systemPrompt, userPrompt, conversationId);
        }
    }

    public static class Pair {
        public String id;
        public String type;
        public String original;
        public String paraphrase;
    }
}
