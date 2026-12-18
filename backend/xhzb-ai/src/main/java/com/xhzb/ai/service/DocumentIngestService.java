package com.xhzb.ai.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 知识库文档导入服务
 *
 * 流程：上传文件 → 按格式解析出纯文本 → 切分成合适大小的文档块 → 向量化存入 Redis VectorStore
 * 支持格式：txt / md / docx / pdf
 */
@Service
public class DocumentIngestService {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestService.class);

    /** 每个文档块的最大字符数（中文按字符算，500 字约 300~500 token） */
    private static final int CHUNK_SIZE = 500;
    /**
     * 单次向量化请求的最大条数。
     * 千问 embedding 接口限制 batch size ≤ 25，超出会报 400 InvalidParameter。
     */
    private static final int EMBED_BATCH_SIZE = 20;

    private final VectorStore vectorStore;

    public DocumentIngestService(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    /**
     * 导入文件到知识库
     *
     * @param file 上传的文件
     * @return 写入的文档块数量
     */
    public int ingest(MultipartFile file) {
        String filename = file.getOriginalFilename() == null ? "unknown" : file.getOriginalFilename();
        String ext = getExtension(filename);
        log.info("开始导入知识库文件: {}, 类型: {}, 大小: {} bytes", filename, ext, file.getSize());

        String text;
        try (InputStream in = file.getInputStream()) {
            text = parse(in, ext);
        } catch (Exception e) {
            log.error("解析文件失败: {}", filename, e);
            throw new IllegalArgumentException("文件解析失败: " + e.getMessage(), e);
        }

        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("文件中没有可导入的文本内容");
        }

        List<Document> chunks = split(text, filename);
        if (chunks.isEmpty()) {
            throw new IllegalArgumentException("文件切分后没有有效内容");
        }

        // 同一文件重新导入时先清掉旧的向量块，避免向量库里堆积同一段落的多个历史副本
        // （副本会挤占检索名额，导致其他章节召不回来）
        purgeBySource(filename);

        // 分批向量化入库：千问 embedding 单次最多 25 条，这里按 20 条一批提交
        for (int i = 0; i < chunks.size(); i += EMBED_BATCH_SIZE) {
            int end = Math.min(i + EMBED_BATCH_SIZE, chunks.size());
            vectorStore.add(chunks.subList(i, end));
            log.info("文件 [{}] 写入进度: {}/{} 块", filename, end, chunks.size());
        }
        log.info("文件 [{}] 导入完成，共写入 {} 个文档块", filename, chunks.size());
        return chunks.size();
    }

    /**
     * 删除向量库中同一来源的旧文档块（重新导入时保持幂等）
     * 失败不影响导入，只是可能残留历史副本（检索层仍会去重）。
     */
    private void purgeBySource(String filename) {
        try {
            vectorStore.delete(new FilterExpressionBuilder().eq("source", filename).build());
            log.info("已清理来源为 [{}] 的历史向量块", filename);
        } catch (Exception e) {
            log.warn("清理 [{}] 历史向量块失败（不影响本次导入）: {}", filename, e.getMessage());
        }
    }

    /**
     * 按扩展名解析文本
     */
    private String parse(InputStream in, String ext) throws Exception {
        return switch (ext) {
            case "txt", "md", "markdown" -> new String(in.readAllBytes(), StandardCharsets.UTF_8);
            case "docx" -> parseDocx(in);
            case "pdf" -> parsePdf(in);
            default -> throw new IllegalArgumentException(
                    "不支持的文件格式: " + ext + "，仅支持 txt / md / docx / pdf");
        };
    }

    /**
     * 解析 docx（Word 2007+）
     */
    private String parseDocx(InputStream in) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(in)) {
            StringBuilder sb = new StringBuilder();
            for (XWPFParagraph p : doc.getParagraphs()) {
                String t = p.getText();
                if (t != null && !t.isBlank()) {
                    sb.append(t.trim()).append('\n');
                }
            }
            return sb.toString();
        }
    }

    /**
     * 解析 pdf
     *
     * PDFBox 3.x 已移除 PDDocument.load(InputStream)，统一改用 Loader.loadPDF(byte[])
     */
    private String parsePdf(InputStream in) throws Exception {
        try (PDDocument doc = Loader.loadPDF(in.readAllBytes())) {
            PDFTextStripper stripper = new PDFTextStripper();
            return stripper.getText(doc);
        }
    }

    /**
     * 文本切分：先按空行分段，超长段落再按字符数滑窗切分
     */
    private List<Document> split(String text, String filename) {
        List<String> paragraphs = new ArrayList<>();
        for (String p : text.split("\\n\\s*\\n")) {
            String trimmed = p.trim();
            if (!trimmed.isEmpty()) {
                paragraphs.add(trimmed);
            }
        }

        List<String> chunks = new ArrayList<>();
        // 当前所属章节标题：Markdown 的 # 标题不单独成块，而是作为前缀附加到正文，
        // 这样切出来的每个知识块都自带章节上下文，检索命中率更高。
        String currentHeading = "";
        for (String p : paragraphs) {
            if (p.startsWith("#")) {
                currentHeading = p.replaceAll("^#+\\s*", "").trim();
                continue;
            }
            String block = currentHeading.isEmpty() ? p : "【" + currentHeading + "】" + p;
            if (block.length() <= CHUNK_SIZE) {
                chunks.add(block);
            } else {
                // 超长内容按句子边界切分，避免把句子截断（PDF 提取的文本没有空行，
                // 整篇会成为一段，必须靠句子边界来保证每个知识块语义完整）
                chunks.addAll(splitBySentence(block));
            }
        }

        String sourceId = UUID.randomUUID().toString().substring(0, 8);
        List<Document> docs = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("source", filename);
            metadata.put("source_id", sourceId);
            metadata.put("chunk_index", i);
            docs.add(new Document(chunks.get(i), metadata));
        }
        return docs;
    }

    /**
     * 按句子边界切分超长文本
     *
     * 以中文句末标点（。！？；）为界切句，再把句子累积到接近 CHUNK_SIZE 时成块，
     * 保证不会把一句话从中间截断。
     */
    private List<String> splitBySentence(String text) {
        List<String> result = new ArrayList<>();
        // 按句末标点切句，保留标点
        String[] sentences = text.split("(?<=[。！？；!?;])");
        StringBuilder cur = new StringBuilder();
        for (String s : sentences) {
            if (s.isEmpty()) {
                continue;
            }
            // 单句本身超长（如无标点的长表格文本）：单独硬切，避免死循环
            if (s.length() > CHUNK_SIZE) {
                if (cur.length() > 0) {
                    result.add(cur.toString().trim());
                    cur.setLength(0);
                }
                for (int i = 0; i < s.length(); i += CHUNK_SIZE) {
                    result.add(s.substring(i, Math.min(i + CHUNK_SIZE, s.length())).trim());
                }
                continue;
            }
            if (cur.length() > 0 && cur.length() + s.length() > CHUNK_SIZE) {
                result.add(cur.toString().trim());
                cur.setLength(0);
            }
            cur.append(s);
        }
        if (cur.length() > 0) {
            String last = cur.toString().trim();
            if (!last.isEmpty()) {
                result.add(last);
            }
        }
        return result;
    }

    /**
     * 取文件扩展名（小写）
     */
    private String getExtension(String filename) {
        int i = filename.lastIndexOf('.');
        if (i < 0 || i == filename.length() - 1) {
            return "";
        }
        return filename.substring(i + 1).toLowerCase(Locale.ROOT);
    }
}
