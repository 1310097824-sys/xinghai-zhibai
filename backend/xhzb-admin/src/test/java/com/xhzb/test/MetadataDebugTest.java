package com.xhzb.test;

import com.xhzb.ai.service.RagService;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

/**
 * 诊断用：打印 Document 的完整 metadata，确认 source / 分数 的实际键名
 */
@SpringBootTest
public class MetadataDebugTest {

    private static final Logger log = LoggerFactory.getLogger(MetadataDebugTest.class);

    @Autowired
    private RagService ragService;

    @Test
    public void debugMetadata() {
        List<Document> docs = ragService.search("一级护理包含哪些服务？", 2, 0.0);
        for (int i = 0; i < docs.size(); i++) {
            Document d = docs.get(i);
            log.info("Doc{} id={}", i + 1, d.getId());
            log.info("     metadata keys = {}", d.getMetadata().keySet());
            log.info("     metadata = {}", d.getMetadata());
            log.info("     text 前50字 = {}", d.getText().substring(0, Math.min(50, d.getText().length())));
        }
    }
}
