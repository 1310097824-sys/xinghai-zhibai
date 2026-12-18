package com.xhzb.ai.controller;

import com.xhzb.ai.service.DocumentIngestService;
import com.xhzb.common.core.domain.AjaxResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.Map;

/**
 * RAG 知识库管理接口
 */
@RestController
@RequestMapping("/ai/knowledge")
public class KnowledgeController {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeController.class);

    /** 限制单个文件大小 20MB */
    private static final long MAX_FILE_SIZE = 20 * 1024 * 1024;

    private final DocumentIngestService ingestService;

    public KnowledgeController(DocumentIngestService ingestService) {
        this.ingestService = ingestService;
    }

    /**
     * 上传文件导入知识库：POST /ai/knowledge/import
     */
    @PostMapping("/import")
    public AjaxResult importFile(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return AjaxResult.error("请选择要导入的文件");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            return AjaxResult.error("文件大小不能超过 20MB");
        }

        String filename = file.getOriginalFilename();
        try {
            int chunks = ingestService.ingest(file);
            log.info("知识库导入成功: {}, {} 个文档块", filename, chunks);
            Map<String, Object> data = new HashMap<>();
            data.put("filename", filename);
            data.put("chunks", chunks);
            return AjaxResult.success("导入成功，已写入 " + chunks + " 个知识片段", data);
        } catch (IllegalArgumentException e) {
            return AjaxResult.error(e.getMessage());
        } catch (Exception e) {
            log.error("知识库导入失败: {}", filename, e);
            return AjaxResult.error("导入失败: " + e.getMessage());
        }
    }
}
