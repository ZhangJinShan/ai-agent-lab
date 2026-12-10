package com.example.docqa.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * @author zhangjinshan
 * @description: DocQa 配置类:yml doc-qa 前缀的全部可调参数(kebab-case 自动绑定);
 *               默认值与 application.yml 保持一致,yml 缺项时行为不变
 * @create: 2026/12/6
 **/
@Configuration
@ConfigurationProperties(prefix = "doc-qa")
public class DocQaProperties {

    private String docsDir = "docs";

    private int maxMessage = 20;

    private final Chunk chunk = new Chunk();

    private final Retrieve retrieve = new Retrieve();

    private final Answer answer = new Answer();

    private final Index index = new Index();

    private final Eval eval = new Eval();

    private final Cache cache = new Cache();

    public String getDocsDir() {
        return docsDir;
    }

    public void setDocsDir(String docsDir) {
        this.docsDir = docsDir;
    }

    public int getMaxMessage() {
        return maxMessage;
    }

    public void setMaxMessage(int maxMessage) {
        this.maxMessage = maxMessage;
    }

    public Chunk getChunk() {
        return chunk;
    }

    public Retrieve getRetrieve() {
        return retrieve;
    }

    public Answer getAnswer() {
        return answer;
    }

    public Index getIndex() {
        return index;
    }

    public Eval getEval() {
        return eval;
    }

    public Cache getCache() {
        return cache;
    }

    public static class Chunk {

        private int size = 800;     // 块大小上限

        private int overlap = 100;  // 相邻块重叠大小

        public int getSize() {
            return size;
        }

        public void setSize(int size) {
            this.size = size;
        }

        public int getOverlap() {
            return overlap;
        }

        public void setOverlap(int overlap) {
            this.overlap = overlap;
        }
    }

    public static class Retrieve {

        private int topK = 5;

        private double minScore = 0.37; // 拒答阈值

        public int getTopK() {
            return topK;
        }

        public void setTopK(int topK) {
            this.topK = topK;
        }

        public double getMinScore() {
            return minScore;
        }

        public void setMinScore(double minScore) {
            this.minScore = minScore;
        }
    }

    public static class Answer {

        private String promptVersion = "v1"; // 回答模板版本,Day 4 接消费方

        public String getPromptVersion() {
            return promptVersion;
        }

        public void setPromptVersion(String promptVersion) {
            this.promptVersion = promptVersion;
        }
    }

    public static class Index {

        private String dir = "doc-qa-index"; // 向量索引缓存目录(相对启动工作目录)

        private boolean rebuild = false;     // true=忽略缓存,强制全量重建

        public String getDir() {
            return dir;
        }

        public void setDir(String dir) {
            this.dir = dir;
        }

        public boolean isRebuild() {
            return rebuild;
        }

        public void setRebuild(boolean rebuild) {
            this.rebuild = rebuild;
        }
    }

    public static class Eval {

        private String dataset = "eval/dataset-50.jsonl"; // 评估数据集路径

        private String output = "eval/results-run.md";    // 单次跑批的留档路径

        public String getDataset() {
            return dataset;
        }

        public void setDataset(String dataset) {
            this.dataset = dataset;
        }

        public String getOutput() {
            return output;
        }

        public void setOutput(String output) {
            this.output = output;
        }
    }

    public static class Cache {

        /** 默认关闭:评估跑批要保持无缓存的可比性,命中率实验用命令行显式打开 */
        private boolean enabled = false;

        private double similarityThreshold = 0.95;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public double getSimilarityThreshold() {
            return similarityThreshold;
        }

        public void setSimilarityThreshold(double similarityThreshold) {
            this.similarityThreshold = similarityThreshold;
        }
    }
}
