package com.xhzb.ai.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * RAG 检索增强服务
 *
 * 职责：根据用户问题从 Redis 向量库检索相关文档，拼接成上下文字符串，
 *      供大模型在生成答案时参考（先检索，再生成）。
 *
 * 检索质量优化（2026-12-02）：
 * 1. 候选池扩大：先取 topK×4 条原始候选，再精排去重，避免 topK 名额被重复副本占满；
 * 2. 去重：向量库里存在同一段落的多次导入副本（历史重复导入），
 *    不处理会让一条内容占满 5 个名额，其他章节（如"护理费加收""取暖费"）根本进不来；
 * 3. 过滤碎片：跳过纯章节标题（如"三、收费标准"）这类没有信息量的块；
 * 4. 费用类问题多路召回：追加一次"收费标准"主题检索并合并，保证床位费/护理费/押金/取暖费都能被看到。
 */
@Service
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);

    /** 默认检索条数（去重后保留的条数） */
    public static final int DEFAULT_TOP_K = 6;
    /** 默认相似度阈值：0.0 表示不设下限（RedisVectorStore 用余弦相似度，越大越相似） */
    public static final double DEFAULT_SIMILARITY_THRESHOLD = 0.0;

    /** 候选池放大倍数：先粗排召回更多，再去重精排 */
    private static final int CANDIDATE_MULTIPLIER = 4;
    /** 小于该长度的块视为碎片（多为旧导入留下的裸标题） */
    private static final int MIN_CHUNK_CHARS = 12;
    /** 近似重复判定：字符二元组重叠率阈值 */
    private static final double NEAR_DUPLICATE_RATIO = 0.8;

    /** 费用类问题关键词 */
    private static final String[] PRICE_KEYWORDS = {
            "多少钱", "费用", "收费", "价格", "价钱", "押金", "贵", "预算", "花费", "月费", "缴费", "退费"
    };
    /** 费用类问题的补充检索语句（覆盖收费章节的全部费用项） */
    private static final String PRICE_EXPANDED_QUERY =
            "星海智伴养老机构收费标准 床位费 护理费 押金 取暖费 其他费用 每月合计";

    private final VectorStore vectorStore;

    public RagService(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    /**
     * 使用默认参数检索
     */
    public List<Document> search(String query) {
        return search(query, DEFAULT_TOP_K, DEFAULT_SIMILARITY_THRESHOLD);
    }

    /**
     * 按指定 topK 与相似度阈值检索（内部会去重、过滤碎片、按需多路召回）
     *
     * @param query               用户问题
     * @param topK                返回条数
     * @param similarityThreshold 相似度阈值（0~1），低于该值的文档会被过滤；0 表示不过滤
     */
    public List<Document> search(String query, int topK, double similarityThreshold) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        int candidates = Math.max(topK, topK * CANDIDATE_MULTIPLIER);

        List<Document> merged = new ArrayList<>(searchRaw(query, candidates, similarityThreshold));
        boolean priceQuestion = isPriceQuestion(query);
        if (priceQuestion) {
            // 费用类问题补充一次主题检索，避免"只回答床位费、漏掉护理费和取暖费"
            merged.addAll(searchRaw(PRICE_EXPANDED_QUERY, candidates, similarityThreshold));
        }

        List<Document> picked = dedupe(merged, topK);
        log.debug("RAG 检索 [{}] topK={} 候选={} 去重后={} 费用类={}",
                query, topK, merged.size(), picked.size(), priceQuestion);
        return picked;
    }

    /**
     * 把检索到的文档拼接成上下文文本（默认参数）
     */
    public String buildContext(String query) {
        return buildContext(query, DEFAULT_TOP_K, DEFAULT_SIMILARITY_THRESHOLD);
    }

    /**
     * 把检索到的文档拼接成上下文文本（自定义参数）
     */
    public String buildContext(String query, int topK, double similarityThreshold) {
        List<Document> docs = search(query, topK, similarityThreshold);
        if (docs.isEmpty()) {
            return "";
        }
        return docs.stream()
                .map(d -> "- " + d.getText().trim())
                .collect(Collectors.joining("\n"));
    }

    /**
     * 构建 RAG 系统提示词：小智人设 + 回答约束 + 检索到的参考知识
     *
     * @param query 用户问题
     * @return 系统提示词
     */
    public String buildSystemPrompt(String query) {
        String context = buildContext(query);
        StringBuilder prompt = new StringBuilder();
        prompt.append("您是一家名为“星海智伴”的职业养老机构的客户聊天助手，你的名字叫小智。")
                .append("请以友好、乐于助人和愉快的方式解答用户的各种问题。")
                .append("当用户询问有哪些护理项目、护理服务、项目价格等问题时，可调用工具 queryAllNursingProjects 获取真实数据后回答。")
                .append("\n\n【回答要求】\n")
                .append("1. 必须以【参考资料】和工具返回的数据为准，不要编造资料中没有的事实、价格、时限或承诺；\n")
                .append("2. 涉及费用的问题，必须把资料中出现的所有相关费用项逐条列全（床位费、护理费、押金、取暖费、其他费用），")
                .append("必要时给出计算过程与合计金额，不能只回答其中一项；\n")
                .append("3. 参考资料可能包含多个章节，请综合多段内容作答，不要只看第一段；\n")
                .append("4. 如果资料确实没有相关内容，如实说明“资料中暂未提及”，并建议拨打咨询电话 0759-88886666 或到院咨询，")
                .append("不要猜测或用常识补数字；\n")
                .append("5. 回答用中文，条理清晰，必要时用列表或表格。");

        if (context.isEmpty()) {
            return prompt.toString();
        }
        prompt.append("\n\n以下是从知识库检索到的参考资料，请优先依据这些内容回答，")
                .append("并结合资料用自己的话组织语言：\n")
                .append(context);
        return prompt.toString();
    }

    // ------------------------------------------------------------------ 内部实现

    private List<Document> searchRaw(String query, int candidates, double similarityThreshold) {
        List<Document> docs = vectorStore.similaritySearch(
                SearchRequest.builder()
                        .query(query)
                        .topK(candidates)
                        .similarityThreshold(similarityThreshold)
                        .build());
        return docs == null ? List.of() : docs;
    }

    /**
     * 去重 + 过滤碎片，最多返回 topK 条
     *
     * 同一段落被重复导入时向量库里会有多份副本，相似度完全一致，
     * 若不去重会把 topK 名额全部占满（实测出现过 5 条里 4 条是同一段的情况）。
     */
    private List<Document> dedupe(List<Document> docs, int topK) {
        List<Document> result = new ArrayList<>();
        List<Set<String>> keptGrams = new ArrayList<>();
        for (Document d : docs) {
            String text = d.getText() == null ? "" : d.getText().trim();
            if (text.length() < MIN_CHUNK_CHARS) {
                continue; // 裸标题/碎片，没有回答价值
            }
            Set<String> grams = bigrams(normalize(text));
            boolean duplicate = false;
            for (int i = 0; i < keptGrams.size(); i++) {
                double ratio = overlapRatio(keptGrams.get(i), grams);
                if (ratio >= NEAR_DUPLICATE_RATIO) {
                    // 同一段落的副本：保留内容更长（信息更全）的那条
                    if (text.length() > result.get(i).getText().trim().length()) {
                        result.set(i, d);
                        keptGrams.set(i, grams);
                    }
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                result.add(d);
                keptGrams.add(grams);
                if (result.size() >= topK) {
                    break;
                }
            }
        }
        return result;
    }

    /** 判断是否是费用类问题 */
    private boolean isPriceQuestion(String query) {
        for (String kw : PRICE_KEYWORDS) {
            if (query.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    /** 去掉空白与标点，避免排版差异影响去重 */
    private String normalize(String text) {
        return text.replaceAll("[\\s\\p{P}]", "");
    }

    /** 字符二元组集合 */
    private Set<String> bigrams(String text) {
        Set<String> grams = new HashSet<>();
        for (int i = 0; i + 1 < text.length(); i++) {
            grams.add(text.substring(i, i + 2));
        }
        return grams;
    }

    /** 重叠率：交集大小 / 较短集合大小（对"短片段是长片段的一部分"很敏感） */
    private double overlapRatio(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        Set<String> small = a.size() <= b.size() ? a : b;
        Set<String> large = a.size() <= b.size() ? b : a;
        int hit = 0;
        for (String g : small) {
            if (large.contains(g)) {
                hit++;
            }
        }
        return (double) hit / small.size();
    }
}
