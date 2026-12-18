package com.xhzb.test;

import com.xhzb.ai.service.RagService;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import org.springframework.ai.document.Document;

/**
 * RAG 检索测试：验证从 Redis 向量库召回知识库文档
 */
@SpringBootTest
public class RagChatTest {

    private static final Logger log = LoggerFactory.getLogger(RagChatTest.class);

    @Autowired
    private RagService ragService;

    @Test
    public void testSearch() {
        String query = "RAG 是什么？";
        List<Document> docs = ragService.search(query);
        log.info("RAG 检索 [{}] 命中 {} 条:", query, docs.size());
        docs.forEach(d -> log.info("  - {}", d.getText()));

        String context = ragService.buildContext(query);
        log.info("拼接上下文:\n{}", context);

        String systemPrompt = ragService.buildSystemPrompt(query);
        log.info("RAG 系统提示词长度: {}", systemPrompt.length());
    }
}
