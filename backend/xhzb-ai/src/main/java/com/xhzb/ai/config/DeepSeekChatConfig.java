package com.xhzb.ai.config;

import io.micrometer.observation.ObservationRegistry;
import com.xhzb.ai.tool.NursingProjectTools;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.rag.retrieval.search.VectorStoreDocumentRetriever;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.support.RetryTemplate;

/**
 * DeepSeek 聊天客户端配置
 *
 * 系统提示词：星海智伴职业养老机构客户聊天助手"小智"
 */
@Configuration
public class DeepSeekChatConfig {

    /** 小智的人设系统提示词 */
    public static final String XIAOZHI_SYSTEM_PROMPT =
            "您是一家名为“星海智伴”的职业养老机构的客户聊天助手，你的名字叫小智。" +
            "请以友好、乐于助人和愉快的方式解答用户的各种问题。" +
            "你可以调用工具 queryAllNursingProjects 查询机构的所有护理项目。" +
            "当用户询问有哪些护理项目、护理服务、项目价格等问题时，务必调用该工具获取真实数据后再回答，" +
            "不要凭空编造护理项目信息。";

    /**
     * DeepSeek API 底层客户端
     * apiKey 从系统环境变量 DEEPSEEK_API_KEY 读取（运行时由 Spring 解析，这里不读取具体值）
     */
    @Bean
    public DeepSeekApi deepSeekApi(@Value("${deepseek.api-key}") String apiKey) {
        return DeepSeekApi.builder().apiKey(apiKey).build();
    }

    /**
     * DeepSeek 聊天模型
     */
    @Bean
    public DeepSeekChatModel deepSeekChatModel(DeepSeekApi deepSeekApi) {
        DeepSeekChatOptions options = DeepSeekChatOptions.builder()
                .model("deepseek-chat")
                .temperature(0.7)
                .build();
        return DeepSeekChatModel.builder()
                .deepSeekApi(deepSeekApi)
                .defaultOptions(options)
                .retryTemplate(RetryTemplate.builder().maxAttempts(2).build())
                .observationRegistry(ObservationRegistry.NOOP)
                .build();
    }

    /**
     * 名为 deepSeekChatClient 的聊天客户端，默认带"小智"人设
     *
     * 同时挂载 RAG 顾问：每次提问先从向量库检索 topK=3、相似度≥0.7 的知识片段，
     * 自动拼接到用户问题前，实现"先查知识库再回答"。
     *
     * 注意：Spring AI 1.1.x 已移除 QuestionAnswerAdvisor，
     * 对应的能力由 RetrievalAugmentationAdvisor + VectorStoreDocumentRetriever 提供。
     */
    @Bean("deepSeekChatClient")
    public ChatClient deepSeekChatClient(DeepSeekChatModel deepSeekChatModel,
                                         NursingProjectTools nursingProjectTools,
                                         VectorStore vectorStore) {
        RetrievalAugmentationAdvisor ragAdvisor = RetrievalAugmentationAdvisor.builder()
                .documentRetriever(VectorStoreDocumentRetriever.builder()
                        .vectorStore(vectorStore)
                        .similarityThreshold(0.7)
                        .topK(3)
                        .build())
                .build();

        return ChatClient.builder(deepSeekChatModel)
                .defaultSystem(XIAOZHI_SYSTEM_PROMPT)
                .defaultTools(nursingProjectTools)
                .defaultAdvisors(ragAdvisor)
                .build();
    }

    /**
     * RAG 专用聊天客户端：不设固定 system prompt，由 RagService 在每次提问时
     * 动态注入"人设 + 检索到的知识库上下文"，实现检索增强生成。
     */
    @Bean("ragChatClient")
    public ChatClient ragChatClient(DeepSeekChatModel deepSeekChatModel,
                                    NursingProjectTools nursingProjectTools) {
        return ChatClient.builder(deepSeekChatModel)
                .defaultTools(nursingProjectTools)
                .build();
    }
}
