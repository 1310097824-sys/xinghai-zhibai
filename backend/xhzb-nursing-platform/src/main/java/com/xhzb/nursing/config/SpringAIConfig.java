package com.xhzb.nursing.config;

import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.redis.RedisVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import redis.clients.jedis.JedisPooled;

/**
 * Spring AI 向量库配置
 *
 * 使用独立的 Redis Stack 实例存放向量，不与业务 Redis 共用。
 * 地址和端口通过 VECTOR_REDIS_HOST / VECTOR_REDIS_PORT 环境变量配置。
 */
@Configuration
public class SpringAIConfig {

    @Value("${vector.redis.host:localhost}")
    private String vectorRedisHost;

    @Value("${vector.redis.port:6379}")
    private int vectorRedisPort;

    /**
     * Redis 向量存储
     *
     * @param openAiEmbeddingModel 千问 OpenAI 兼容模式的向量模型（由 spring-ai-starter-model-openai 自动装配）
     * @return VectorStore
     */
    @Bean
    public VectorStore redisVectorStore(OpenAiEmbeddingModel openAiEmbeddingModel) {
        // 向量库独立 redis 地址，不和业务 redis 共用
        JedisPooled jedisPooled = new JedisPooled(vectorRedisHost, vectorRedisPort);

        return RedisVectorStore.builder(jedisPooled, openAiEmbeddingModel)
                .indexName("spring-ai-index")   // 向量索引名称
                .prefix("doc:")                 // Redis key 前缀
                // 把自定义 metadata 字段加入索引，否则检索返回的 Document 拿不到来源信息
                // （默认只索引 content 和 embedding，检索时 source 等字段会丢失）
                .metadataFields(
                        RedisVectorStore.MetadataField.tag("source"),        // 来源文件名
                        RedisVectorStore.MetadataField.tag("source_id"),     // 同一文件的批次ID
                        RedisVectorStore.MetadataField.numeric("chunk_index")) // 块序号
                .initializeSchema(true)         // 应用启动自动创建索引，首次启动 true；生产环境改为 false
                .build();
    }
}
