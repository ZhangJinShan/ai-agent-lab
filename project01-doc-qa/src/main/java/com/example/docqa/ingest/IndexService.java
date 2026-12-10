package com.example.docqa.ingest;

import com.example.docqa.cache.QueryCache;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @author zhangjinshan
 * @description: 索引维护:vector-store.json 存向量,index-manifest.json 存文档指纹与切块参数;
 *               只重切/向量化变化的文档。参数在构造器传入,bean 由 DocQaConfig 装配
 * @create: 2026/12/2
 **/
@Slf4j
public class IndexService {

    /** 向量库快照:文本 + metadata + 向量,由 SimpleVectorStore.save 写出 */
    private static final String VECTOR_FILE = "vector-store.json";

    /** 索引清单:模型/切块参数 + 每篇文档的 hash 与块数,增量判定的依据 */
    private static final String MANIFEST_FILE = "index-manifest.json";

    /** 清单结构版本;结构变了旧缓存必须失效 */
    private static final String SCHEMA_VERSION = "1";

    private final DocumentLoader loader;

    private final TextSplitter splitter;

    private final SimpleVectorStore vectorStore;

    /** 清单里比对的文档目录,构造时转绝对路径 */
    private final String docsDir;

    /** 清单里比对的 embedding 模型名 */
    private final String embeddingModel;

    /** 缓存目录;相对路径转绝对路径,避免启动目录不同导致缓存漂移 */
    private final Path indexDir;

    /** 手动强制全量重建,跳过缓存读取 */
    private final boolean rebuild;

    /** 索引变了要清空语义缓存,老构造器不接缓存(测试用) */
    private final QueryCache queryCache;

    private final JsonMapper jsonMapper = new JsonMapper();

    public IndexService(DocumentLoader loader,
                        TextSplitter splitter,
                        SimpleVectorStore vectorStore,
                        String docsDir,
                        String embeddingModel,
                        String indexDir,
                        boolean rebuild) {
        this(loader, splitter, vectorStore, docsDir, embeddingModel, indexDir, rebuild, null);
    }

    public IndexService(DocumentLoader loader,
                        TextSplitter splitter,
                        SimpleVectorStore vectorStore,
                        String docsDir,
                        String embeddingModel,
                        String indexDir,
                        boolean rebuild,
                        QueryCache queryCache) {
        this.loader = loader;
        this.splitter = splitter;
        this.vectorStore = vectorStore;
        this.docsDir = Paths.get(docsDir).toAbsolutePath().normalize().toString();
        this.embeddingModel = embeddingModel;
        this.indexDir = Paths.get(indexDir).toAbsolutePath().normalize();
        this.rebuild = rebuild;
        this.queryCache = queryCache;
    }

    /**
     * 两个 Runner 共用的唯一入口:先判断缓存,再加载文档算 hash。
     * 缓存命中时只比对 hash,不切块、不调 embedding。
     */
    public synchronized void ensureIndexed() {
        Path vectorPath = indexDir.resolve(VECTOR_FILE);
        Path manifestPath = indexDir.resolve(MANIFEST_FILE);

        Manifest manifest = rebuild ? null : readManifest(manifestPath);
        // 清单和向量文件必须成对存在,缺一就当缓存不可用
        boolean cacheHit = manifest != null && Files.isRegularFile(vectorPath);
        if (cacheHit) {
            try {
                vectorStore.load(vectorPath.toFile());
            } catch (Exception e) {
                log.warn("向量缓存读取失败,转为全量重建: path={}", vectorPath, e);
                cacheHit = false;
            }
        }

        List<Document> docs;
        try {
            docs = loader.loadAll();
        } catch (IOException e) {
            throw new IllegalStateException("文档加载失败", e);
        }
        log.info("Loaded {} documents", docs.size());

        // key=source,value=正文 SHA-256;增量判定就靠这张表
        Map<String, String> hashes = new LinkedHashMap<>();
        for (Document doc : docs) {
            hashes.put(doc.source(), sha256(doc.content()));
        }

        if (!cacheHit) {
            rebuildAll(docs, hashes, vectorPath, manifestPath);
        } else {
            applyIncremental(docs, hashes, manifest.documents, vectorPath, manifestPath);
        }
    }

    /** 返回 null 表示缓存不可用;模型/切块参数/目录不匹配都按失效处理 */
    private Manifest readManifest(Path path) {
        if (!Files.isRegularFile(path)) {
            return null;
        }
        try {
            Manifest manifest = jsonMapper.readValue(Files.readString(path, StandardCharsets.UTF_8), Manifest.class);
            if (manifest == null || !SCHEMA_VERSION.equals(manifest.schemaVersion)
                    || !embeddingModel.equals(manifest.embeddingModel)
                    || !splitter.configKey().equals(manifest.splitter)
                    || !docsDir.equals(manifest.docsDir)
                    || manifest.documents == null) {
                log.info("索引清单不兼容,全量重建: path={}", path);
                return null;
            }
            return manifest;
        } catch (Exception e) {
            log.warn("索引清单读取失败,全量重建: path={}", path, e);
            return null;
        }
    }

    /** 缓存不可用或强制重建:全部文档切块入库,并重写两份缓存文件 */
    private void rebuildAll(List<Document> docs, Map<String, String> hashes,
                            Path vectorPath, Path manifestPath) {
        Map<String, DocState> states = new LinkedHashMap<>();
        List<org.springframework.ai.document.Document> springDocs = new ArrayList<>();
        for (Document doc : docs) {
            List<Chunk> chunks = splitter.split(doc);
            springDocs.addAll(toSpringDocs(chunks));
            states.put(doc.source(), new DocState(hashes.get(doc.source()), chunks.size()));
        }
        if (!springDocs.isEmpty()) {
            vectorStore.add(springDocs);
        }
        writeIndex(vectorPath, manifestPath, states);
        log.info("索引全量重建完成: {} 篇, {} 块", docs.size(), springDocs.size());
        // 库换了,旧答案失效
        if (queryCache != null) {
            queryCache.clear();
        }
    }

    /**
     * 缓存可用时的增量更新:按旧清单删除旧块,再只写入变化的文档。
     * 块数可能变少,必须按旧 chunkCount 全删,不能只覆盖同 id 的块。
     */
    private void applyIncremental(List<Document> docs, Map<String, String> hashes,
                                  Map<String, DocState> oldStates,
                                  Path vectorPath, Path manifestPath) {
        // 本轮最新清单:未变文档原样带入
        Map<String, DocState> states = new LinkedHashMap<>();
        List<String> removeIds = new ArrayList<>();
        List<org.springframework.ai.document.Document> addDocs = new ArrayList<>();
        boolean changed = false;

        // 当前已不存在的文档:按旧块数全部删除
        for (Map.Entry<String, DocState> entry : oldStates.entrySet()) {
            if (!hashes.containsKey(entry.getKey())) {
                removeIds.addAll(chunkIds(entry.getKey(), entry.getValue().chunkCount));
                changed = true;
                log.info("文档已删除,移除索引: source={}", entry.getKey());
            }
        }

        for (Document doc : docs) {
            String source = doc.source();
            String hash = hashes.get(source);
            DocState old = oldStates.get(source);
            if (old != null && old.hash.equals(hash)) {
                // hash 相同视为未变,沿用旧状态
                states.put(source, old);
                continue;
            }
            if (old != null) {
                // 变了就先清旧 id,避免块数变少时残留
                removeIds.addAll(chunkIds(source, old.chunkCount));
            }
            List<Chunk> chunks = splitter.split(doc);
            addDocs.addAll(toSpringDocs(chunks));
            states.put(source, new DocState(hash, chunks.size()));
            changed = true;
            log.info("文档变更,重新入库: source={}, chunks={}", source, chunks.size());
        }

        if (!changed) {
            // 无变更不重写缓存,第二次启动就是纯读
            log.info("索引命中缓存, {} 篇文档增量 0 块", docs.size());
            return;
        }
        if (!removeIds.isEmpty()) {
            vectorStore.delete(removeIds);
        }
        if (!addDocs.isEmpty()) {
            vectorStore.add(addDocs);
        }
        // 库换了,旧答案失效
        if (queryCache != null) {
            queryCache.clear();
        }
        writeIndex(vectorPath, manifestPath, states);
        log.info("索引增量更新完成: 删除 {} 块, 新增 {} 块", removeIds.size(), addDocs.size());
    }

    private List<org.springframework.ai.document.Document> toSpringDocs(List<Chunk> chunks) {
        return chunks.stream().map(this::toSpringDoc).toList();
    }

    private org.springframework.ai.document.Document toSpringDoc(Chunk chunk) {
        // source/heading/chunkIndex 进 metadata —— 第 6 周引用标注靠它,别漏
        return org.springframework.ai.document.Document.builder()
                // 显式 id,不用随机 id
                .id(chunkId(chunk.source(), chunk.chunkIndex()))
                .text(chunk.text())
                .metadata(Map.of("source", chunk.source(),
                        "heading", chunk.heading(),
                        "chunkIndex", String.valueOf(chunk.chunkIndex())))
                .build();
    }

    /** 按旧块数生成待删 id 列表 */
    private List<String> chunkIds(String source, int chunkCount) {
        List<String> ids = new ArrayList<>(chunkCount);
        for (int i = 0; i < chunkCount; i++) {
            ids.add(chunkId(source, i));
        }
        return ids;
    }

    /** toSpringDoc 与旧块删除共用同一 id 格式 */
    private String chunkId(String source, int chunkIndex) {
        return source + "#" + chunkIndex;
    }

    /** 向量库和清单成对落盘,缓存文件始终反映本轮索引状态 */
    private void writeIndex(Path vectorPath, Path manifestPath, Map<String, DocState> states) {
        try {
            Files.createDirectories(indexDir);
            Manifest manifest = new Manifest();
            manifest.schemaVersion = SCHEMA_VERSION;
            manifest.embeddingModel = embeddingModel;
            manifest.splitter = splitter.configKey();
            manifest.docsDir = docsDir;
            manifest.documents = states;
            writeJson(manifestPath, manifest);
            vectorStore.save(vectorPath.toFile());
        } catch (IOException e) {
            throw new IllegalStateException("索引持久化失败", e);
        }
    }

    /** 先写临时文件再 move,避免中途失败留下半截 JSON */
    private void writeJson(Path path, Object value) throws IOException {
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Files.writeString(tmp, jsonMapper.writeValueAsString(value), StandardCharsets.UTF_8);
        } catch (JacksonException e) {
            throw new IOException("JSON 写入失败: " + path, e);
        }
        Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
    }

    /** 内容指纹:只比正文,不受修改时间影响 */
    private String sha256(String content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JDK 缺少 SHA-256", e);
        }
    }

    public static class Manifest {
        public String schemaVersion;                // 清单结构版本
        public String embeddingModel;               // 生成向量时用的模型
        public String splitter;                     // 切块参数指纹
        public String docsDir;                      // 文档目录绝对路径
        public Map<String, DocState> documents;     // source → 文档状态
    }

    public static class DocState {
        public String hash;                         // 正文 SHA-256
        public int chunkCount;                      // 切出的块数,用来反推旧块 id

        public DocState() {
        }

        public DocState(String hash, int chunkCount) {
            this.hash = hash;
            this.chunkCount = chunkCount;
        }
    }
}
