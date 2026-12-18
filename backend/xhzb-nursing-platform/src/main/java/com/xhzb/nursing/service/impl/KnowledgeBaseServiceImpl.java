package com.xhzb.nursing.service.impl;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.xhzb.common.exception.ServiceException;
import com.xhzb.common.utils.DateUtils;
import com.xhzb.nursing.domain.KnowledgeBase;
import com.xhzb.nursing.mapper.KnowledgeBaseMapper;
import com.xhzb.nursing.service.IKnowledgeBaseService;
import com.xhzb.oss.client.OSSAliyunFileStorageService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.ExtractedTextFormatter;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.InputStreamResource;
import org.springframework.stereotype.Service;

/**
 * 知识库Service业务层处理
 *
 * 核心逻辑：新增时把 OSS 上的 PDF 下载下来 → 按页读取 → 按 token 切分成块 → 向量化写入 Redis，
 * 并把所有文档块 ID 以 JSON 存到 remark 字段，便于删除时精确清理向量数据。
 *
 * @author ruoyi
 * @date 2026-12-02
 */
@Slf4j
@Service
public class KnowledgeBaseServiceImpl extends ServiceImpl<KnowledgeBaseMapper, KnowledgeBase> implements IKnowledgeBaseService
{
    /**
     * 单次向量化请求的最大条数。
     * 千问 embedding 接口限制 batch size ≤ 25，超长文档必须分批写入，否则报 400 InvalidParameter。
     */
    private static final int EMBED_BATCH_SIZE = 20;

    @Autowired
    private KnowledgeBaseMapper knowledgeBaseMapper;

    @Autowired
    private OSSAliyunFileStorageService fileStorageService;

    @Autowired
    private VectorStore vectorStore;

    /**
     * 查询知识库
     *
     * @param id 知识库主键
     * @return 知识库
     */
    @Override
    public KnowledgeBase selectKnowledgeBaseById(Long id)
    {
        return knowledgeBaseMapper.selectKnowledgeBaseById(id);
    }

    /**
     * 查询知识库列表
     *
     * @param knowledgeBase 知识库
     * @return 知识库
     */
    @Override
    public List<KnowledgeBase> selectKnowledgeBaseList(KnowledgeBase knowledgeBase)
    {
        return knowledgeBaseMapper.selectKnowledgeBaseList(knowledgeBase);
    }

    /**
     * 新增知识库
     *
     * @param knowledgeBase 知识库
     * @return 结果
     */
    @Override
    public int insertKnowledgeBase(KnowledgeBase knowledgeBase)
    {
        String documentUrl = knowledgeBase.getDocumentUrl();
        if (StrUtil.isBlank(documentUrl))
        {
            throw new ServiceException("请先上传知识库文档");
        }

        // 1. 拆分文档：从 OSS 下载 → 按页读取 → 按 token 切块
        List<Document> documents = splitDocument(documentUrl);
        if (CollUtil.isEmpty(documents))
        {
            throw new ServiceException("文档内容为空，没有解析出任何文本，请检查是否为扫描件或加密PDF");
        }

        // 2. 写入向量库（分批，避免超过 embedding 接口的 batch 上限）
        List<String> addedIds = new ArrayList<>();
        try
        {
            for (int i = 0; i < documents.size(); i += EMBED_BATCH_SIZE)
            {
                List<Document> batch = documents.subList(i, Math.min(i + EMBED_BATCH_SIZE, documents.size()));
                vectorStore.add(batch);
                batch.forEach(doc -> addedIds.add(doc.getId()));
                log.info("知识库向量写入进度: {}/{}", addedIds.size(), documents.size());
            }
        }
        catch (Exception e)
        {
            // 向量写入失败时回滚已写入的向量，避免脏数据
            log.error("知识库向量化失败，回滚已写入的 {} 个向量块", addedIds.size(), e);
            try
            {
                if (CollUtil.isNotEmpty(addedIds))
                {
                    vectorStore.delete(addedIds);
                }
            }
            catch (Exception ex)
            {
                log.error("回滚向量数据失败", ex);
            }
            throw new ServiceException("文档向量化失败：" + e.getMessage());
        }

        // 3. 保存文档块 ID 与业务数据
        List<String> docIdList = documents.stream().map(Document::getId).toList();
        knowledgeBase.setRemark(JSONUtil.toJsonStr(docIdList));
        if (knowledgeBase.getCreateTime() == null)
        {
            knowledgeBase.setCreateTime(DateUtils.getNowDate());
        }
        try
        {
            if (save(knowledgeBase))
            {
                return 1;
            }
        }
        catch (Exception e)
        {
            log.error("知识库保存数据库失败", e);
            throw new ServiceException("保存知识库失败：" + e.getMessage());
        }

        // 数据库没保存成功，清理刚写入的向量，避免产生无法追溯的脏向量
        try
        {
            vectorStore.delete(addedIds);
        }
        catch (Exception e)
        {
            log.error("清理向量数据失败", e);
        }
        return 0;
    }

    /**
     * 下载并拆分文档
     *
     * @param documentUrl OSS 文档地址
     * @return 切分后的文档块
     */
    private List<Document> splitDocument(String documentUrl)
    {
        try (InputStream inputStream = fileStorageService.download(documentUrl))
        {
            InputStreamResource inputStreamResource = new InputStreamResource(inputStream);

            // 读取文件：按页解析，不做页边距裁剪，保留全部文本
            PagePdfDocumentReader reader = new PagePdfDocumentReader(inputStreamResource,
                    PdfDocumentReaderConfig.builder()
                            .withPageTopMargin(0)
                            .withPageExtractedTextFormatter(ExtractedTextFormatter.builder()
                                    .withNumberOfTopTextLinesToDelete(0)
                                    .build())
                            .withPagesPerDocument(1)
                            .build());

            List<Document> documentList = reader.read();

            // 分割文件：按 token 切块
            TokenTextSplitter tokenTextSplitter = TokenTextSplitter.builder()
                    .withChunkSize(500)             // 目标块大小（token 数）
                    .withMinChunkSizeChars(200)     // 最小块的字符数
                    .withMinChunkLengthToEmbed(10)  // 小于该长度的块直接丢弃
                    .withMaxNumChunks(10000)        // 文档最大块数
                    .withKeepSeparator(false)       // 不保留分隔符
                    .build();

            return tokenTextSplitter.apply(documentList);
        }
        catch (IOException e)
        {
            log.error("知识库文档读取失败: {}", documentUrl, e);
            throw new ServiceException("文档读取失败：" + e.getMessage());
        }
    }

    /**
     * 修改知识库
     *
     * 只更新业务字段，不重新向量化；如需更新文档内容请删除后重新添加。
     *
     * @param knowledgeBase 知识库
     * @return 结果
     */
    @Override
    public int updateKnowledgeBase(KnowledgeBase knowledgeBase)
    {
        return updateById(knowledgeBase) ? 1 : 0;
    }

    /**
     * 批量删除知识库
     *
     * 删除三个地方：OSS 文件、向量库数据、数据库记录
     *
     * @param ids 需要删除的知识库主键
     * @return 结果
     */
    @Override
    public int deleteKnowledgeBaseByIds(Long[] ids)
    {
        // 查询所有知识库
        List<KnowledgeBase> knowledgeBaseList = this.listByIds(Arrays.asList(ids));
        if (CollUtil.isEmpty(knowledgeBaseList))
        {
            return 0;
        }

        for (KnowledgeBase knowledgeBase : knowledgeBaseList)
        {
            // 删除 OSS 的数据
            String documentUrl = knowledgeBase.getDocumentUrl();
            if (StrUtil.isNotBlank(documentUrl))
            {
                try
                {
                    fileStorageService.delete(documentUrl);
                }
                catch (Exception e)
                {
                    // OSS 删除失败不阻断流程，避免数据库残留脏数据
                    log.error("删除OSS文件失败: {}", documentUrl, e);
                }
            }

            // 删除向量库的数据
            String idsJSON = knowledgeBase.getRemark();
            if (StrUtil.isNotBlank(idsJSON))
            {
                try
                {
                    List<String> idList = JSONUtil.toList(idsJSON, String.class);
                    if (CollUtil.isNotEmpty(idList))
                    {
                        vectorStore.delete(idList);
                    }
                }
                catch (Exception e)
                {
                    log.error("删除向量数据失败，id={}，remark={}", knowledgeBase.getId(), idsJSON, e);
                }
            }
        }

        // 删除数据库的数据
        boolean result = this.removeByIds(Arrays.asList(ids));
        return result ? 1 : 0;
    }

    /**
     * 删除知识库信息
     *
     * @param id 知识库主键
     * @return 结果
     */
    @Override
    public int deleteKnowledgeBaseById(Long id)
    {
        return deleteKnowledgeBaseByIds(new Long[]{ id });
    }
}
