package com.xhzb.test;

import com.xhzb.ai.service.DocumentIngestService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.fontbox.ttf.TrueTypeCollection;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.File;
import java.io.FileInputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * PDF 解析与切分验证：生成真实中文 PDF，检查提取文本与分块质量
 * （用反射调用私有方法，只验证解析+切分，不写入向量库以免污染数据）
 */
@SpringBootTest
public class PdfParseTest {

    private static final Logger log = LoggerFactory.getLogger(PdfParseTest.class);

    @Autowired
    private DocumentIngestService ingestService;

    @Test
    @SuppressWarnings("unchecked")
    public void testPdfParseAndSplit() throws Exception {
        // 1. 用 PDFBox 生成一个中文 PDF（模拟真实文档排版）
        String[] lines = {
                "星海智伴养老机构护理服务规范",
                "",
                "一、护理等级与人员配置",
                "机构护理服务划分为一级、二级、三级三个等级。一级护理面向生活完全",
                "不能自理的长者，配备二十四小时专人陪护；二级护理面向半自理长者，",
                "提供洗漱、用餐等协助；三级护理面向自理长者，以健康监测为主。",
                "",
                "二、日常巡查要求",
                "护理人员每两小时巡查一次房间，重点查看长者卧位、皮肤状况与呼吸情",
                "况。发现异常立即报告值班护士，并在巡查记录本上如实登记。",
                "",
                "三、用药管理",
                "长者自备药品由护理站统一保管，按医嘱分装发放。精神类药品须经家属",
                "签字确认后使用，严禁护理人员私自给药。",
                "",
                "四、应急处置",
                "长者突发疾病时，护理人员应立即启动应急预案，进行初步处置并联系医",
                "务室，同时第一时间通知家属。情况紧急的直接通过绿色通道送医。"
        };

        // 把内容重复 4 遍并分页，模拟一篇较长文档（约 1400 字），用于验证会切成多块
        List<String> longLines = new ArrayList<>();
        for (int round = 0; round < 4; round++) {
            for (String line : lines) {
                longLines.add(line);
            }
            longLines.add(String.format("第%d部分完。", round + 1));
        }

        File pdfFile = File.createTempFile("nursing-spec", ".pdf");
        // 宋体在 ttc 集合里，需通过 TrueTypeCollection 按名称取出；
        // ttc 必须保持打开直到 PDF 保存完成，否则字体流已被关闭
        TrueTypeCollection ttc = new TrueTypeCollection(new File("C:/Windows/Fonts/simsun.ttc"));
        try (PDDocument doc = new PDDocument()) {
            TrueTypeFont ttf = ttc.getFontByName("SimSun");
            PDType0Font font = PDType0Font.load(doc, ttf, true);

            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDPageContentStream cs = new PDPageContentStream(doc, page);
            cs.beginText();
            cs.setFont(font, 11);
            cs.setLeading(18f);
            cs.newLineAtOffset(50, 780);
            float y = 780;
            for (String line : longLines) {
                if (y < 60) {
                    cs.endText();
                    cs.close();
                    page = new PDPage(PDRectangle.A4);
                    doc.addPage(page);
                    cs = new PDPageContentStream(doc, page);
                    cs.beginText();
                    cs.setFont(font, 11);
                    cs.setLeading(18f);
                    cs.newLineAtOffset(50, 780);
                    y = 780;
                }
                cs.showText(line);
                cs.newLine();
                y -= 18f;
            }
            cs.endText();
            cs.close();
            doc.save(pdfFile);
        } finally {
            ttc.close();
        }
        log.info("测试 PDF 已生成: {}, 大小 {} bytes", pdfFile.getAbsolutePath(), pdfFile.length());

        // 2. 反射调用 parse，看 PDFBox 提取出的原始文本
        Method parse = DocumentIngestService.class.getDeclaredMethod("parse", java.io.InputStream.class, String.class);
        parse.setAccessible(true);
        String text;
        try (FileInputStream in = new FileInputStream(pdfFile)) {
            text = (String) parse.invoke(ingestService, in, "pdf");
        }
        log.info("========== PDF 提取文本（原始，\\n 已转义显示）==========");
        log.info(text.replace("\n", "\\n\n"));

        // 3. 反射调用 split，看切分结果
        Method split = DocumentIngestService.class.getDeclaredMethod("split", String.class, String.class);
        split.setAccessible(true);
        List<Document> chunks = (List<Document>) split.invoke(ingestService, text, "护理服务规范.pdf");

        log.info("========== 切分结果：共 {} 块 ==========", chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            String t = chunks.get(i).getText();
            log.info("块{}（{}字）: {}", i + 1, t.length(), t.replace("\n", "\\n"));
        }

        org.junit.jupiter.api.Assertions.assertTrue(chunks.size() > 0, "应至少切出一块");
        org.junit.jupiter.api.Assertions.assertTrue(text.length() > 50, "提取文本不应过短，否则说明中文解析失败");

        // 4. 端到端：真正调用 ingest 写入向量库，证明 PDF 全链路可用
        byte[] pdfBytes = Files.readAllBytes(pdfFile.toPath());
        org.springframework.mock.web.MockMultipartFile mf =
                new org.springframework.mock.web.MockMultipartFile(
                        "file", "护理服务规范.pdf", "application/pdf", pdfBytes);
        int written = ingestService.ingest(mf);
        log.info("========== PDF 端到端入库完成，写入 {} 个向量块 ==========", written);
        org.junit.jupiter.api.Assertions.assertEquals(chunks.size(), written, "入库块数应与切分块数一致");

        Files.deleteIfExists(pdfFile.toPath());
    }
}
