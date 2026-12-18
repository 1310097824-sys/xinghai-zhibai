package com.xhzb.test;

import com.xhzb.ai.service.DocumentIngestService;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;

/**
 * 知识库导入测试：模拟上传 txt 文件，验证解析→切分→入库全链路
 */
@SpringBootTest
public class KnowledgeImportTest {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeImportTest.class);

    @Autowired
    private DocumentIngestService ingestService;

    @Test
    public void testImportTxt() {
        String content = """
                星海智伴养老机构入住须知

                一、入住条件
                入住长者需年满60周岁，身体健康状况稳定，无传染性疾病及严重精神疾病。入住前需提供近期体检报告。

                二、护理服务内容
                机构提供三级护理服务：一级护理针对生活完全不能自理的长者，包含24小时专人陪护、喂药、翻身清洁；二级护理针对半自理长者，协助洗漱、用餐；三级护理针对自理长者，提供日常巡查与健康监测。

                三、收费标准
                标准间每月3800元，包含床位费、基础护理费和三餐；单人间每月5800元，含专属护理。特殊护理项目另行计费，详情请咨询前台。

                四、探访时间
                每日上午9:00至下午8:00为探访时间，探访者需在前台登记。节假日探访时间不变。
                """;

        MockMultipartFile file = new MockMultipartFile(
                "file", "入住须知.txt", "text/plain", content.getBytes(StandardCharsets.UTF_8));

        int chunks = ingestService.ingest(file);
        log.info("导入完成，写入 {} 个文档块", chunks);
        org.junit.jupiter.api.Assertions.assertTrue(chunks > 0, "应至少写入一个文档块");
    }

    /**
     * 验证 Markdown 标题会被合并为章节前缀，而不是单独成块
     */
    @Test
    public void testImportMarkdownWithHeading() {
        String content = """
                # 收费标准

                标准双人间每月3800元，含三餐。

                # 探访时间

                每日上午9点至晚上8点开放。
                """;

        MockMultipartFile file = new MockMultipartFile(
                "file", "test.md", "text/markdown", content.getBytes(StandardCharsets.UTF_8));

        int chunks = ingestService.ingest(file);
        log.info("Markdown 导入完成，写入 {} 个文档块（标题应合并进正文，共 2 块）", chunks);
        org.junit.jupiter.api.Assertions.assertEquals(2, chunks, "两个标题各带一段正文，应为 2 块");
    }

    /**
     * 验证超过 25 块时能分批写入（千问 embedding 单批上限 25）
     */
    @Test
    public void testImportLargeFileBatch() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 30; i++) {
            sb.append("第").append(i).append("条规定：养老机构护理人员在值期间应当每两小时巡查一次房间，")
              .append("重点查看失能长者的卧位、皮肤状况与呼吸情况，并做好巡查记录。\n\n");
        }

        MockMultipartFile file = new MockMultipartFile(
                "file", "大文件测试.txt", "text/plain", sb.toString().getBytes(StandardCharsets.UTF_8));

        int chunks = ingestService.ingest(file);
        log.info("大文件导入完成，写入 {} 个文档块（应分批提交）", chunks);
        org.junit.jupiter.api.Assertions.assertEquals(30, chunks, "30 段应切分为 30 块");
    }
}
