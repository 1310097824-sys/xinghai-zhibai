package com.xhzb.test;

import com.xhzb.nursing.domain.KnowledgeBase;
import com.xhzb.nursing.service.IKnowledgeBaseService;
import com.xhzb.oss.client.OSSAliyunFileStorageService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 知识库管理端到端测试
 *
 * 覆盖：上传到OSS → 解析PDF → 切分 → 向量化入库 → 保存数据库 → 检索 → 删除（OSS+向量+数据库）
 */
@SpringBootTest
public class KnowledgeBaseFlowTest {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBaseFlowTest.class);

    /** 仓库根目录下的示例 PDF */
    private static final Path SAMPLE_PDF = Path.of("D:/heimaproject/xinghai-code/星海智伴养老机构服务手册.pdf");

    @Autowired
    private IKnowledgeBaseService knowledgeBaseService;

    @Autowired
    private OSSAliyunFileStorageService fileStorageService;

    @Autowired
    private VectorStore vectorStore;

    @Test
    public void testUploadIngestSearchDelete() throws Exception {
        Assertions.assertTrue(Files.exists(SAMPLE_PDF), "示例PDF不存在: " + SAMPLE_PDF);

        // 1. 模拟上传：文件写入 OSS（与 /nursing/knowledgeBase/upload 相同的目录规则）
        String objectName = "xhzb/knowledge/test/knowledge-test-" + System.currentTimeMillis() + ".pdf";
        String url;
        try (InputStream in = Files.newInputStream(SAMPLE_PDF)) {
            url = fileStorageService.store(objectName, in);
        }
        log.info("上传OSS成功: {}", url);
        Assertions.assertTrue(StringUtils.hasText(url), "OSS上传返回地址为空");

        // 2. 下载回来验证（新增知识库时会走同一方法）
        try (InputStream in = fileStorageService.download(url)) {
            Assertions.assertTrue(in.read() > 0, "从OSS下载的文件为空");
        }
        log.info("从OSS下载校验通过");

        Long id = null;
        try {
            // 3. 新增知识库：解析 + 切分 + 向量化 + 存库
            KnowledgeBase kb = new KnowledgeBase();
            kb.setTitle("自动化测试-养老机构服务手册");
            kb.setCategory(2);
            kb.setTags("测试");
            kb.setStatus(1);
            kb.setPriority(3);
            kb.setDocumentUrl(url);

            int rows = knowledgeBaseService.insertKnowledgeBase(kb);
            Assertions.assertEquals(1, rows, "新增知识库应返回1");
            id = kb.getId();
            Assertions.assertNotNull(id, "新增后应回填主键");

            KnowledgeBase saved = knowledgeBaseService.selectKnowledgeBaseById(id);
            Assertions.assertNotNull(saved, "数据库中应能查到刚保存的知识库");
            Assertions.assertEquals("自动化测试-养老机构服务手册", saved.getTitle());
            Assertions.assertNotNull(saved.getRemark(), "remark 中应保存文档块ID列表");
            log.info("入库成功 id={}, 文档块ID: {}", id, saved.getRemark());
            Assertions.assertTrue(saved.getRemark().startsWith("["), "remark 应为JSON数组");

            // 4. 列表查询（走自定义 XML 的 like/等值条件）
            KnowledgeBase query = new KnowledgeBase();
            query.setTitle("自动化测试");
            query.setStatus(1);
            List<KnowledgeBase> list = knowledgeBaseService.selectKnowledgeBaseList(query);
            Assertions.assertEquals(1, list.size(), "按标题模糊查询应命中1条");

            // 5. 检索验证：向量库中能搜到手册内容
            List<Document> docs = vectorStore.similaritySearch(SearchRequest.builder()
                    .query("护理服务宗旨是什么")
                    .topK(3)
                    .similarityThreshold(0.3)
                    .build());
            Assertions.assertNotNull(docs);
            log.info("向量检索命中 {} 条，首条内容片段: {}", docs.size(),
                    docs.isEmpty() ? "无" : docs.get(0).getText().substring(0, Math.min(60, docs.get(0).getText().length())));
            Assertions.assertFalse(docs.isEmpty(), "向量库应能检索到刚导入的内容");
        } finally {
            // 6. 删除：同时清理 OSS、向量库、数据库
            if (id != null) {
                int del = knowledgeBaseService.deleteKnowledgeBaseByIds(new Long[]{id});
                log.info("删除知识库返回: {}", del);
                Assertions.assertNull(knowledgeBaseService.selectKnowledgeBaseById(id), "删除后数据库中不应再查到");
                List<Document> afterDelete = vectorStore.similaritySearch(SearchRequest.builder()
                        .query("护理服务宗旨是什么")
                        .topK(3)
                        .similarityThreshold(0.3)
                        .build());
                log.info("删除后向量检索剩余 {} 条（历史数据可能仍存在）", afterDelete.size());
            }
        }
    }
}
