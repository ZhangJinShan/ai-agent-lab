package com.example.docqa.config;

import com.example.docqa.ingest.DocumentLoader;
import com.example.docqa.ingest.IndexService;
import com.example.docqa.ingest.TextSplitter;
import com.example.docqa.cache.QueryCache;
import com.example.docqa.qa.QueryRewriter;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

/**
 * @author zhangjinshan
 * @description: 文档 QA 相关 Bean 的集中配置(参数统一来自 DocQaProperties)
 * @create: 2026/11/1
 **/
@Configuration
public class DocQaConfig {

    @Bean
    DocumentLoader documentLoader(DocQaProperties props) {
        return new DocumentLoader(props.getDocsDir());
    }

    @Bean
    TextSplitter textSplitter(DocQaProperties props) {
        return new TextSplitter(props.getChunk().getSize(), props.getChunk().getOverlap());
    }

    @Bean
    IndexService indexService(DocumentLoader loader,
                              TextSplitter splitter,
                              SimpleVectorStore vectorStore,
                              DocQaProperties props,
                              @Value("${spring.ai.openai.embedding.model}") String embeddingModel,
                              QueryCache queryCache) {
        // 索引按切块参数分目录:不同实验参数的库并存,切换参数免重建
        Path paramDir = Path.of(props.getIndex().getDir(), splitter.configKey());
        return new IndexService(loader, splitter, vectorStore,
                props.getDocsDir(), embeddingModel,
                paramDir.toString(), props.getIndex().isRebuild(), queryCache);
    }

    @Bean
    SimpleVectorStore vectorStore(EmbeddingModel embeddingModel) {
        return SimpleVectorStore.builder(embeddingModel).build();
    }

    @Bean
    QueryCache queryCache(EmbeddingModel embeddingModel, DocQaProperties props) {
        return new QueryCache(embeddingModel, props.getCache().getSimilarityThreshold());
    }

    @Bean
    ChatMemory chatMemory(DocQaProperties props) {
        return MessageWindowChatMemory.builder().maxMessages(props.getMaxMessage()).build();
    }

    @Bean
    QueryRewriter queryRewriter(ChatModel chatModel, ChatMemory chatMemory){
        return new QueryRewriter(chatModel, chatMemory);
    }

    @Bean(name = "chatClient")
    ChatClient chatClient(ChatModel chatModel, ChatMemory chatMemory) {
        return ChatClient.builder(chatModel)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    @Bean(name = "agenticClient")
    ChatClient agenticClient(ChatModel chatModel){
        return ChatClient.builder(chatModel).build();
    }
}
