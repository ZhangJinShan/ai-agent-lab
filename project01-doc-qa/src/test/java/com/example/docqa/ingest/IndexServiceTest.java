package com.example.docqa.ingest;

import com.example.docqa.cache.FakeSemanticEmbeddingModel;
import com.example.docqa.cache.QueryCache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 索引持久化与增量判定:只数 embed(Document) 的调用次数,
 * 不测向量质量 —— 与 FakeEmbeddingModel 的分工一致。
 */
class IndexServiceTest {

    private static final int CHUNK_SIZE = 800;

    private static final int OVERLAP = 100;

    @Test
    void 首次启动全量向量化并持久化(@TempDir Path dir) throws IOException {
        Path docs = prepareDocs(dir);
        Path index = dir.resolve("index");
        CountingEmbeddingModel model = new CountingEmbeddingModel();
        SimpleVectorStore store = SimpleVectorStore.builder(model).build();

        newService(docs, index, store, "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();

        assertEquals(2, model.documentEmbeds);
        assertEquals(2, allTexts(store).size());
        assertTrue(Files.isRegularFile(index.resolve("vector-store.json")));
        assertTrue(Files.isRegularFile(index.resolve("index-manifest.json")));
    }

    @Test
    void 二次启动无变更不重新向量化(@TempDir Path dir) throws IOException {
        Path docs = prepareDocs(dir);
        Path index = dir.resolve("index");
        CountingEmbeddingModel first = new CountingEmbeddingModel();
        SimpleVectorStore firstStore = SimpleVectorStore.builder(first).build();
        newService(docs, index, firstStore, "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();
        List<String> before = allTexts(firstStore);

        CountingEmbeddingModel second = new CountingEmbeddingModel();
        SimpleVectorStore secondStore = SimpleVectorStore.builder(second).build();
        newService(docs, index, secondStore, "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();

        assertEquals(0, second.documentEmbeds);
        assertEquals(before, allTexts(secondStore));
    }

    @Test
    void 单篇变更只重向量化该篇(@TempDir Path dir) throws IOException {
        Path docs = prepareDocs(dir);
        Path index = dir.resolve("index");
        CountingEmbeddingModel first = new CountingEmbeddingModel();
        newService(docs, index, SimpleVectorStore.builder(first).build(), "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();
        Files.writeString(docs.resolve("甲.md"), "## 甲\n" + "c".repeat(100));

        CountingEmbeddingModel second = new CountingEmbeddingModel();
        SimpleVectorStore secondStore = SimpleVectorStore.builder(second).build();
        newService(docs, index, secondStore, "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();

        assertEquals(1, second.documentEmbeds);
        List<String> texts = allTexts(secondStore);
        assertEquals(2, texts.size());
        assertTrue(texts.contains("c".repeat(100)));
        assertFalse(texts.contains("a".repeat(100)));
        assertTrue(texts.contains("b".repeat(100)));
    }

    @Test
    void 新增和删除文档只处理增量(@TempDir Path dir) throws IOException {
        Path docs = prepareDocs(dir);
        Path index = dir.resolve("index");
        CountingEmbeddingModel first = new CountingEmbeddingModel();
        newService(docs, index, SimpleVectorStore.builder(first).build(), "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();
        Files.delete(docs.resolve("乙.md"));
        Files.writeString(docs.resolve("丙.md"), "## 丙\n" + "d".repeat(100));

        CountingEmbeddingModel second = new CountingEmbeddingModel();
        SimpleVectorStore secondStore = SimpleVectorStore.builder(second).build();
        newService(docs, index, secondStore, "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();

        assertEquals(1, second.documentEmbeds);
        List<String> texts = allTexts(secondStore);
        assertEquals(2, texts.size());
        assertTrue(texts.contains("a".repeat(100)));
        assertFalse(texts.contains("b".repeat(100)));
        assertTrue(texts.contains("d".repeat(100)));
    }

    @Test
    void 换Embedding模型整库重建(@TempDir Path dir) throws IOException {
        Path docs = prepareDocs(dir);
        Path index = dir.resolve("index");
        CountingEmbeddingModel first = new CountingEmbeddingModel();
        newService(docs, index, SimpleVectorStore.builder(first).build(), "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();

        CountingEmbeddingModel second = new CountingEmbeddingModel();
        SimpleVectorStore secondStore = SimpleVectorStore.builder(second).build();
        newService(docs, index, secondStore, "m2", false, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();

        assertEquals(2, second.documentEmbeds);
        assertEquals(2, allTexts(secondStore).size());
    }

    @Test
    void 切块参数变化整库重建(@TempDir Path dir) throws IOException {
        Path docs = prepareDocs(dir);
        Path index = dir.resolve("index");
        CountingEmbeddingModel first = new CountingEmbeddingModel();
        newService(docs, index, SimpleVectorStore.builder(first).build(), "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();

        CountingEmbeddingModel second = new CountingEmbeddingModel();
        SimpleVectorStore secondStore = SimpleVectorStore.builder(second).build();
        TextSplitter changedSplitter = new TextSplitter(CHUNK_SIZE, OVERLAP) {
            @Override
            public String configKey() {
                return "changed";
            }
        };
        newService(docs, index, secondStore, "m1", false, changedSplitter).ensureIndexed();

        assertEquals(2, second.documentEmbeds);
        assertEquals(2, allTexts(secondStore).size());
    }

    @Test
    void 强制重建开关忽略缓存(@TempDir Path dir) throws IOException {
        Path docs = prepareDocs(dir);
        Path index = dir.resolve("index");
        CountingEmbeddingModel first = new CountingEmbeddingModel();
        newService(docs, index, SimpleVectorStore.builder(first).build(), "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();

        CountingEmbeddingModel second = new CountingEmbeddingModel();
        SimpleVectorStore secondStore = SimpleVectorStore.builder(second).build();
        newService(docs, index, secondStore, "m1", true, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();

        assertEquals(2, second.documentEmbeds);
        assertEquals(2, allTexts(secondStore).size());
    }

    @Test
    void 索引实际变更才清空语义缓存(@TempDir Path dir) throws IOException {
        Path docs = prepareDocs(dir);
        Path index = dir.resolve("index");
        // 先建好索引,再放缓存条目:首次全量重建本来就该清缓存
        newService(docs, index, SimpleVectorStore.builder(new CountingEmbeddingModel()).build(),
                "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP)).ensureIndexed();
        QueryCache cache = new QueryCache(new FakeSemanticEmbeddingModel(), 0.95);
        cache.put("登录接口的限流是多少?", "旧答案");

        newService(docs, index, SimpleVectorStore.builder(new CountingEmbeddingModel()).build(),
                "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP), cache).ensureIndexed();
        assertEquals(1, cache.size(), "索引无变更不该清缓存");

        Files.writeString(docs.resolve("甲.md"), "## 甲\n" + "c".repeat(100));
        newService(docs, index, SimpleVectorStore.builder(new CountingEmbeddingModel()).build(),
                "m1", false, new TextSplitter(CHUNK_SIZE, OVERLAP), cache).ensureIndexed();

        assertEquals(0, cache.size(), "文档变更重建后旧答案失效");
    }

    private Path prepareDocs(Path dir) throws IOException {
        Path docs = dir.resolve("docs");
        Files.createDirectories(docs);
        Files.writeString(docs.resolve("甲.md"), "## 甲\n" + "a".repeat(100));
        Files.writeString(docs.resolve("乙.md"), "## 乙\n" + "b".repeat(100));
        return docs;
    }

    private IndexService newService(Path docs, Path index, SimpleVectorStore store,
                                    String modelName, boolean rebuild, TextSplitter splitter) {
        return new IndexService(new DocumentLoader(docs.toString()), splitter, store,
                docs.toString(), modelName, index.toString(), rebuild);
    }

    private IndexService newService(Path docs, Path index, SimpleVectorStore store,
                                    String modelName, boolean rebuild, TextSplitter splitter, QueryCache cache) {
        return new IndexService(new DocumentLoader(docs.toString()), splitter, store,
                docs.toString(), modelName, index.toString(), rebuild, cache);
    }

    private List<String> allTexts(SimpleVectorStore store) {
        return store.similaritySearch(SearchRequest.builder().query("任意查询").topK(100).build())
                .stream().map(Document::getText).toList();
    }

    static class CountingEmbeddingModel implements EmbeddingModel {

        /** 只统计入库时的 embed(Document),不含查询向量化 */
        int documentEmbeds;

        @Override
        public float[] embed(Document document) {
            documentEmbeds++;
            return fixedVector();
        }

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            List<Embedding> embeddings = new ArrayList<>();
            for (int i = 0; i < request.getInstructions().size(); i++) {
                embeddings.add(new Embedding(fixedVector(), i));
            }
            return new EmbeddingResponse(embeddings);
        }

        private float[] fixedVector() {
            return new float[]{1f, 0f, 0f};
        }
    }
}
