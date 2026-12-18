package com.xhzb.nursing.controller;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import jakarta.servlet.http.HttpServletResponse;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.xhzb.common.annotation.Log;
import com.xhzb.common.core.controller.BaseController;
import com.xhzb.common.core.domain.AjaxResult;
import com.xhzb.common.enums.BusinessType;
import com.xhzb.nursing.domain.KnowledgeBase;
import com.xhzb.nursing.service.IKnowledgeBaseService;
import com.xhzb.common.utils.poi.ExcelUtil;
import com.xhzb.common.core.page.TableDataInfo;
import com.xhzb.oss.client.OSSAliyunFileStorageService;

/**
 * 知识库Controller
 *
 * @author ruoyi
 * @date 2026-12-02
 */
@RestController
@RequestMapping("/nursing/knowledgeBase")
@Tag(name = "知识库相关接口")
public class KnowledgeBaseController extends BaseController
{
    /** 上传文件大小上限 10MB */
    private static final long MAX_FILE_SIZE = 10 * 1024 * 1024;

    @Autowired
    private IKnowledgeBaseService knowledgeBaseService;

    @Autowired
    private OSSAliyunFileStorageService fileStorageService;

    /**
     * 上传知识库文档到 OSS
     */
    @Operation(summary = "上传知识库文档")
    @PostMapping("/upload")
    public AjaxResult upload(@RequestParam("file") MultipartFile file) throws IOException
    {
        if (file == null || file.isEmpty() || file.getSize() == 0)
        {
            return error("文件非法");
        }
        if (file.getSize() > MAX_FILE_SIZE)
        {
            return error("文件大小不能超过 10MB");
        }

        String originalFilename = file.getOriginalFilename();
        // 获取文件扩展名
        String extension = FileUtil.extName(originalFilename);
        if (StrUtil.isBlank(extension) || !"pdf".equalsIgnoreCase(extension))
        {
            return error("目前仅支持上传 PDF 文档");
        }
        // 生成唯一文件名，并按 xhzb/knowledge/年/月/日 分目录存放，
        // 与通用上传（xhzb/upload/…）、头像（xhzb/avatar/…）保持一致，避免文件堆在 bucket 根目录
        String datePath = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        String fileName = "xhzb/knowledge/" + datePath + "/" + IdUtil.fastSimpleUUID() + "." + extension;
        // 上传文件到 OSS
        String url = fileStorageService.store(fileName, file.getInputStream());
        if (StrUtil.isBlank(url))
        {
            return error("文件上传失败，请稍后重试");
        }

        AjaxResult ajaxResult = AjaxResult.success();
        ajaxResult.put("fileName", url);
        ajaxResult.put("url", url);
        ajaxResult.put("originalFilename", originalFilename);
        return ajaxResult;
    }

    /**
     * 查询知识库列表
     */
    @Operation(summary = "查询知识库列表")
    @PreAuthorize("@ss.hasPermi('nursing:knowledgeBase:list')")
    @GetMapping("/list")
    public TableDataInfo list(KnowledgeBase knowledgeBase)
    {
        startPage();
        List<KnowledgeBase> list = knowledgeBaseService.selectKnowledgeBaseList(knowledgeBase);
        return getDataTable(list);
    }

    /**
     * 导出知识库列表
     */
    @Operation(summary = "导出知识库列表")
    @PreAuthorize("@ss.hasPermi('nursing:knowledgeBase:export')")
    @Log(title = "知识库", businessType = BusinessType.EXPORT)
    @PostMapping("/export")
    public void export(HttpServletResponse response, KnowledgeBase knowledgeBase)
    {
        List<KnowledgeBase> list = knowledgeBaseService.selectKnowledgeBaseList(knowledgeBase);
        ExcelUtil<KnowledgeBase> util = new ExcelUtil<KnowledgeBase>(KnowledgeBase.class);
        util.exportExcel(response, list, "知识库数据");
    }

    /**
     * 获取知识库详细信息
     */
    @Operation(summary = "获取知识库详细信息")
    @PreAuthorize("@ss.hasPermi('nursing:knowledgeBase:query')")
    @GetMapping(value = "/{id}")
    public AjaxResult getInfo(@Schema(name = "知识库ID", requiredMode = Schema.RequiredMode.REQUIRED)
            @PathVariable("id") Long id)
    {
        return success(knowledgeBaseService.selectKnowledgeBaseById(id));
    }

    /**
     * 新增知识库
     *
     * 保存文档信息的同时，把文档内容向量化写入向量库
     */
    @Operation(summary = "新增知识库")
    @PreAuthorize("@ss.hasPermi('nursing:knowledgeBase:add')")
    @Log(title = "知识库", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@RequestBody KnowledgeBase knowledgeBase)
    {
        return toAjax(knowledgeBaseService.insertKnowledgeBase(knowledgeBase));
    }

    /**
     * 修改知识库
     */
    @Operation(summary = "修改知识库")
    @PreAuthorize("@ss.hasPermi('nursing:knowledgeBase:edit')")
    @Log(title = "知识库", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@RequestBody KnowledgeBase knowledgeBase)
    {
        return toAjax(knowledgeBaseService.updateKnowledgeBase(knowledgeBase));
    }

    /**
     * 删除知识库
     *
     * 同时删除 OSS 文件、向量库数据、数据库记录
     */
    @Operation(summary = "删除知识库")
    @PreAuthorize("@ss.hasPermi('nursing:knowledgeBase:remove')")
    @Log(title = "知识库", businessType = BusinessType.DELETE)
    @DeleteMapping("/{ids}")
    public AjaxResult remove(@Schema(name = "知识库ID", requiredMode = Schema.RequiredMode.REQUIRED) @PathVariable Long[] ids)
    {
        return toAjax(knowledgeBaseService.deleteKnowledgeBaseByIds(ids));
    }
}
