package com.xhzb.ai.tool;

import com.xhzb.nursing.domain.NursingProject;
import com.xhzb.nursing.service.INursingProjectService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 小智可调用的护理业务工具集
 *
 * 通过 Spring AI 的 @Tool 注解暴露给大模型，模型在需要时会自动调用。
 */
@Component
public class NursingProjectTools {

    private final INursingProjectService nursingProjectService;

    public NursingProjectTools(INursingProjectService nursingProjectService) {
        this.nursingProjectService = nursingProjectService;
    }

    /**
     * 查询所有护理项目（工具方法）
     * 当用户询问"有哪些护理项目"、"查询所有护理项目"、"护理项目列表"等问题时，
     * 小智会自动调用此工具获取实时数据。
     */
    @Tool(name = "queryAllNursingProjects",
          description = "查询星海智伴机构所有的护理项目。返回每个项目的名称、价格、单位、状态和护理要求。当用户询问护理项目有哪些、查询所有护理项目、护理项目列表、有哪些护理服务等问题时调用此工具。")
    public String queryAllNursingProjects() {
        List<NursingProject> projects = nursingProjectService.selectNursingProjectList(new NursingProject());
        if (projects == null || projects.isEmpty()) {
            return "当前机构暂无护理项目数据。";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("星海智伴机构共有 ").append(projects.size()).append(" 个护理项目：\n");
        for (int i = 0; i < projects.size(); i++) {
            NursingProject p = projects.get(i);
            sb.append(i + 1).append(". ").append(p.getName());
            BigDecimal price = p.getPrice();
            if (price != null) {
                sb.append("，价格 ").append(price.toPlainString()).append(" 元");
            }
            if (p.getUnit() != null && !p.getUnit().isBlank()) {
                sb.append("/").append(p.getUnit());
            }
            if (p.getStatus() != null) {
                sb.append("，状态 ").append("1".equals(p.getStatus().toString()) ? "启用" : "停用");
            }
            if (p.getNursingRequirement() != null && !p.getNursingRequirement().isBlank()) {
                sb.append("，护理要求：").append(p.getNursingRequirement());
            }
            sb.append("\n");
        }
        return sb.toString();
    }
}
