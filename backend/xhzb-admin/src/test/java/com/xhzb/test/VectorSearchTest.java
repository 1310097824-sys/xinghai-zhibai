package com.xhzb.test;

import com.xhzb.ai.service.RagService;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Map;

/**
 * 向量检索参数测试：对比不同 topK 与相似度阈值下的召回效果
 *
 * 运行方式：
 *   1) IDEA 里右键本类 → Run 'VectorSearchTest'
 *   2) 或命令行：mvn -pl xhzb-admin test -Dtest=VectorSearchTest
 *
 * 说明：RedisVectorStore 返回的相似度存在 metadata 里，
 *      本测试会把分数、来源文件、内容片段一并打印出来。
 */
@SpringBootTest
public class VectorSearchTest {

    private static final Logger log = LoggerFactory.getLogger(VectorSearchTest.class);

    @Autowired
    private RagService ragService;

    /** 测试问题，可按需修改 */
    private static final String QUERY = "一级护理包含哪些服务？";

    /**
     * 一、不同 topK 对比（阈值固定 0，即不过滤）
     */
    @Test
    public void testDifferentTopK() {
        log.info("========== 测试问题：{} ==========", QUERY);
        log.info("========== 一、不同 topK（threshold=0.0）==========");
        for (int topK : new int[]{1, 3, 5, 10}) {
            printResult(topK, 0.0);
        }
    }

    /**
     * 二、不同相似度阈值对比（topK 固定 5）
     */
    @Test
    public void testDifferentThreshold() {
        log.info("========== 测试问题：{} ==========", QUERY);
        log.info("========== 二、不同相似度阈值（topK=5）==========");
        for (double threshold : new double[]{0.0, 0.3, 0.5, 0.7, 0.85}) {
            printResult(5, threshold);
        }
    }

    /**
     * 三、多问题横向对比：看不同问法的召回差异
     */
    @Test
    public void testMultipleQueries() {
        String[] queries = {
                "一级护理包含哪些服务？",
                "单人间多少钱一个月？",
                "家属可以留宿吗？",
                "入住需要什么条件？",
                "今天天气怎么样？"   // 知识库里没有的，用来看阈值过滤效果
        };
        log.info("========== 三、多问题对比（topK=5, threshold=0.5）==========");
        for (String q : queries) {
            List<Document> docs = ragService.search(q, 5, 0.5);
            log.info("【{}】命中 {} 条", q, docs.size());
            for (int i = 0; i < docs.size(); i++) {
                Document d = docs.get(i);
                log.info("    {}. score={} source={}",
                        i + 1, scoreOf(d), d.getMetadata().get("source"));
            }
        }
    }

    /**
     * 执行检索并打印明细
     */
    private void printResult(int topK, double threshold) {
        List<Document> docs = ragService.search(QUERY, topK, threshold);
        log.info("--- topK={}, threshold={} → 命中 {} 条 ---", topK, threshold, docs.size());
        for (int i = 0; i < docs.size(); i++) {
            Document d = docs.get(i);
            String text = d.getText().replaceAll("\\s+", " ");
            if (text.length() > 70) {
                text = text.substring(0, 70) + "...";
            }
            log.info("  {}. score={} source={} | {}",
                    i + 1, scoreOf(d), d.getMetadata().get("source"), text);
        }
    }

    /**
     * 取相似度分数：不同 VectorStore 实现放在 metadata 的键可能不同
     */
    private Object scoreOf(Document d) {
        Map<String, Object> meta = d.getMetadata();
        if (meta.containsKey("distance")) {
            return meta.get("distance");
        }
        if (meta.containsKey("score")) {
            return meta.get("score");
        }
        if (meta.containsKey("similarity")) {
            return meta.get("similarity");
        }
        return meta.keySet();
    }
}
