package com.example.docqa.cache;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 语义向量桩:按文本给固定向量,用来测缓存的相似度判定,不测向量质量。
 */
public class FakeSemanticEmbeddingModel implements EmbeddingModel {

    private final Map<String, float[]> vectors;

    public FakeSemanticEmbeddingModel() {
        this(Map.of());
    }

    public FakeSemanticEmbeddingModel(Map<String, float[]> vectors) {
        this.vectors = vectors;
    }

    @Override
    public float[] embed(String text) {
        return vectors.getOrDefault(text, new float[]{1f, 0f, 0f});
    }

    @Override
    public float[] embed(Document document) {
        return embed(document.getText());
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> embeddings = new ArrayList<>();
        List<String> instructions = request.getInstructions();
        for (int i = 0; i < instructions.size(); i++) {
            embeddings.add(new Embedding(embed(instructions.get(i)), i));
        }
        return new EmbeddingResponse(embeddings);
    }
}
