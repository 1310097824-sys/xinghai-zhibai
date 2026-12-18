package com.xhzb.test;

import com.xhzb.ai.service.RagService;
import com.xhzb.nursing.domain.NursingProject;
import com.xhzb.nursing.service.INursingProjectService;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

/**
 * 小智问答质量探针：打印护理项目真实数据 + 逐题检索与回答，用于定位/回归回答不准确的场景。
 * 仅诊断用，不做断言。
 */
@SpringBootTest
public class XiaozhiProbeTest {

    private static final Logger log = LoggerFactory.getLogger(XiaozhiProbeTest.class);

    @Autowired
    private RagService ragService;

    @Autowired
    @Qualifier("ragChatClient")
    private ChatClient ragChatClient;

    @Autowired
    @Qualifier("deepSeekChatClient")
    private ChatClient deepSeekChatClient;

    @Autowired
    private INursingProjectService nursingProjectService;

    @Test
    public void printProjects() {
        List<NursingProject> list = nursingProjectService.selectNursingProjectList(new NursingProject());
        log.info("==== 数据库护理项目 {} 条 ====", list.size());
        for (NursingProject p : list) {
            log.info("{}. {} | {}元/{} | 状态{}", p.getId(), p.getName(), p.getPrice(), p.getUnit(), p.getStatus());
        }
    }

    @Test
    public void probeQuestions() {
        String[] questions = {
                "我爷爷生活完全不能自理，住标准双人间，冬天一个月一共要交多少钱？",
                "一个月最少要花多少钱？",
                "护理费和护理项目的价格有什么区别？",
                "你们机构有几个医生？叫什么名字？",
        };
        for (String q : questions) {
            List<Document> docs = ragService.search(q);
            log.info("\n================= Q: {} =================", q);
            log.info("召回 {} 条:", docs.size());
            for (Document d : docs) {
                String text = d.getText();
                log.info("  [{}] {}", d.getMetadata().get("distance"),
                        text.length() > 60 ? text.substring(0, 60) + "..." : text);
            }
            try {
                String answer = ragChatClient.prompt()
                        .system(ragService.buildSystemPrompt(q))
                        .user(q)
                        .call()
                        .content();
                log.info("A: {}", answer);
            } catch (Exception e) {
                log.error("调用失败: {}", e.getMessage());
            }
        }
    }

    /**
     * 冒烟：显式 .system(...) 覆盖 defaultSystem 不报错（/ai/chat 注入摘要时用到）
     */
    @Test
    public void systemOverrideSmoke() {
        String answer = deepSeekChatClient.prompt()
                .system("你是一个只回答“收到”两个字的助手。")
                .user("在吗")
                .call()
                .content();
        log.info("显式 system 覆盖 defaultSystem 测试，返回: {}", answer);
    }
}
