package com.example.docqa.cache;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * @author zhangjinshan
 * @description: 语义缓存:问题 embedding 余弦相似度 ≥ 阈值视为同一问题,直接返回上次答案;
 *               线性扫描 O(n),入门期可接受,问题多了换向量库近似检索
 * @create: 2026/12/9
 **/
@Slf4j
public class QueryCache {

    private record Entry(String question, float[] embedding, String answer) {
    }

    /** 命中诊断:matchedQuestion 用来核对是不是串到了别的问题(误命中) */
    public record LookupResult(boolean hit, String answer, String matchedQuestion, double score) {
    }

    private final List<Entry> entries = new ArrayList<>();

    private final EmbeddingModel embeddingModel;

    private final double threshold;

    private long hits;

    private long misses;

    public QueryCache(EmbeddingModel embeddingModel, double threshold) {
        if (threshold <= 0 || threshold > 1) {
            throw new IllegalArgumentException("cache threshold must be in (0, 1]");
        }
        this.embeddingModel = embeddingModel;
        this.threshold = threshold;
    }

    public Optional<String> lookup(String question) {
        LookupResult result = lookupDetail(question);
        return result.hit() ? Optional.of(result.answer()) : Optional.empty();
    }

    /** 带命中来源的查询,供换措辞实验核对误命中;命中率统计只走 lookup */
    public LookupResult lookupDetail(String question) {
        LookupResult result = match(question);
        if (result.hit()) {
            hits++;
            log.info("cache hit: question={}, matched={}, score={}", question, result.matchedQuestion(), result.score());
        } else {
            misses++;
            log.info("cache miss: question={}, best={}, score={}", question, result.matchedQuestion(), result.score());
        }
        return result;
    }

    /** 只算相似度、不改统计也不打日志,实验里对同一问题做二次核对时用 */
    public LookupResult match(String question) {
        if (question == null || question.isBlank() || entries.isEmpty()) {
            return new LookupResult(false, null, null, 0.0);
        }
        float[] query = embeddingModel.embed(question);
        String matchedQuestion = null;
        String answer = null;
        double best = -1.0;
        for (Entry entry : entries) {
            double score = cosine(query, entry.embedding);
            if (score > best) {
                best = score;
                matchedQuestion = entry.question;
                answer = entry.answer;
            }
        }
        return new LookupResult(best >= threshold, answer, matchedQuestion, best);
    }

    /** 拒答文案也缓存:同一份文档下拒答稳定;空回答是生成故障,不缓存以免固化偶发失败 */
    public synchronized void put(String question, String answer) {
        if (question == null || question.isBlank() || answer == null || answer.isBlank()) {
            log.debug("cache put skipped: question={}, answer blank={}", question, answer == null || answer.isBlank());
            return;
        }
        entries.add(new Entry(question, embeddingModel.embed(question), answer));
    }

    /** 重新摄入后库变了,旧答案失效;由 IndexService 在索引实际变更时调用 */
    public synchronized void clear() {
        int oldSize = entries.size();
        entries.clear();
        log.info("cache cleared: entries={}", oldSize);
    }

    public synchronized long hits() {
        return hits;
    }

    public synchronized long misses() {
        return misses;
    }

    public synchronized int size() {
        return entries.size();
    }

    /** 余弦相似度;离线阈值扫描也用它,和线上命中判定同一口径 */
    public static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) {
            return 0.0;
        }
        double dot = 0.0;
        double normA = 0.0;
        double normB = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA == 0.0 || normB == 0.0) {
            return 0.0;
        }
        return dot / Math.sqrt(normA * normB);
    }
}
