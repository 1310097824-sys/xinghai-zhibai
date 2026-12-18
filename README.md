# 星海智伴 · 养老服务平台

基于 Spring Boot 3 + Vue 3 的前后端分离养老机构管理系统，覆盖老人档案、护理业务、床位与设备、知识库问答（RAG）和 AI 智能助手等场景。项目由 RuoYi-Vue 框架二次开发而来，业务模块位于 `xhzb-*` 系列模块中。

---

## 一、项目简介

星海智伴面向养老机构的日常运营，提供从入住评估、护理计划制定、护理任务执行到健康监测、告警处置的一体化管理能力。系统同时集成大语言模型：

- **小智**：基于 DeepSeek + RAG 的养老业务问答助手，可依据机构服务手册回答收费、护理等级、入住流程等问题；
- **Dify 智能体**：通过 Dify Agent 提供流式对话、会话列表与历史消息管理；
- **知识库**：支持 PDF / Word / Markdown / TXT 导入，切块后写入 Redis Stack 向量库，供检索增强使用。

---

## 二、功能模块

| 模块 | 说明 |
| --- | --- |
| 老人档案 | 老人基本信息、健康评估、入住登记与合同管理 |
| 护理业务 | 护理项目、护理等级、护理计划、护理任务、查房记录 |
| 房间与床位 | 楼层、房型、房间、床位管理与可视化 |
| 智能设备 | 设备台账、智能床、告警规则与告警数据 |
| 预约管理 | 入住预约、参观登记等流程 |
| 知识库管理 | 文档上传（OSS）、PDF 解析、切块、向量入库与检索；支持同源重导去重 |
| AI 小智 | 基于 DeepSeek 的流式对话、会话历史持久化（MySQL）、长对话自动摘要压缩、工具调用（查询护理项目） |
| Dify 智能体 | SSE 流式对话、会话列表、历史消息查询与删除 |
| 系统管理 | 用户、角色、菜单、部门、岗位、字典、参数、通知公告、日志 |
| 系统监控 | 服务监控、缓存监控、在线用户、登录日志、操作日志、定时任务 |
| 开发工具 | 代码生成、表单构建、Swagger 接口文档 |

---

## 三、技术栈

| 层级 | 技术 |
| --- | --- |
| 前端 | Vue 3.4、Vite 5、Element Plus 2.4、Pinia 2、Vue Router 4、axios、ECharts |
| 后端 | Java 17、Spring Boot 3.5.0、Spring Security、JWT、Spring WebFlux（SSE） |
| 持久层 | MyBatis-Plus 3.5.7、PageHelper、MySQL 8 |
| 缓存 / 向量库 | Redis（业务缓存）、Redis Stack（向量检索，索引 `spring-ai-index`，前缀 `doc:`） |
| AI 框架 | Spring AI 1.1.2 |
| 模型服务 | DeepSeek（对话）、DashScope / 千问 OpenAI 兼容接口（Embedding，模型 `qwen3.7-text-embedding-flash`）、Dify Agent |
| 文件存储 | 阿里云 OSS |
| 文档解析 | Apache PDFBox 3.0.5、Apache POI |
| 其他 | Quartz 定时任务、springdoc OpenAPI、Lombok、Maven 多模块 |

---

## 四、项目结构

```text
xinghai-code/
├── README.md
├── backend/                          # 后端 Maven 多模块工程
│   ├── pom.xml
│   ├── sql/
│   │   ├── xhzb.sql                  # 数据库结构与初始数据
│   │   └── upgrade_dify_menu.sql     # Dify 菜单升级脚本
│   ├── xhzb-admin/                   # 启动模块、Controller、配置
│   ├── xhzb-framework/               # 框架核心配置
│   ├── xhzb-system/                  # 系统管理业务
│   ├── xhzb-common/                  # 通用工具与注解
│   ├── xhzb-nursing-platform/        # 护理业务与知识库
│   ├── xhzb-oss/                     # 阿里云 OSS 存储
│   ├── xhzb-ai/                      # AI 对话、RAG、Dify 接入
│   ├── xhzb-quartz/                  # 定时任务
│   └── xhzb-generator/               # 代码生成
└── frontend/                         # Vue 3 前端
    ├── src/
    │   ├── api/                      # 接口封装
    │   ├── views/                    # 页面（nursing / system / monitor / tool）
    │   ├── router/、store/、utils/   # 路由、状态管理、工具
    ├── .env*                         # 环境配置（页面标题、API 前缀）
    └── vite.config.js                # 开发端口 9001，代理 /dev-api → localhost:8080
```

---

## 五、环境要求

| 依赖 | 版本 | 说明 |
| --- | --- | --- |
| JDK | 17 | 后端编译与运行 |
| Maven | 3.8+ | 也可以使用 IDEA 内置 Maven |
| Node.js | 18+ | 前端开发（项目使用 Vite 5） |
| MySQL | 8.0 | 业务数据库 |
| Redis | 6+ | 业务缓存 |
| Redis Stack | 6.2+（带 Vector Search 模块） | 向量检索，**必须与业务 Redis 使用不同实例/端口**，向量索引名 `spring-ai-index` |

---

## 六、快速开始

### 1. 初始化数据库

```bash
# 导入建库与初始数据脚本
mysql -u root -p < backend/sql/xhzb.sql

# 如需使用 Dify 智能体页面，再执行菜单升级脚本
mysql -u root -p xhzb < backend/sql/upgrade_dify_menu.sql
```

> 初始管理员账号来自 `sys_user` 表。仓库不内置明文密码，请按实际数据库中的账号登录，或通过管理员重置密码。

### 2. 配置环境变量

所有敏感配置均从环境变量读取，仓库中**不包含任何真实密钥**。启动前请设置：

| 变量 | 说明 | 示例 |
| --- | --- | --- |
| `DB_HOST` / `DB_PORT` | MySQL 地址 / 端口，默认 `localhost:3306` | `127.0.0.1` / `3306` |
| `DB_NAME` | 数据库名，默认 `xhzb` | `xhzb` |
| `DB_USER` / `DB_PASSWORD` | 数据库账号 / 密码 | 按本地环境填写 |
| `REDIS_HOST` / `REDIS_PORT` | 业务 Redis 地址 / 端口 | `127.0.0.1` / `6379` |
| `REDIS_PASSWORD` | 业务 Redis 密码 | 按本地环境填写 |
| `VECTOR_REDIS_HOST` / `VECTOR_REDIS_PORT` | Redis Stack 向量库地址 / 端口 | `127.0.0.1` / `6379` |
| `DASHSCOPE_API_KEY` | 千问Embedding 接口密钥 | 在千问平台申请 |
| `DEEPSEEK_API_KEY` | DeepSeek 对话接口密钥 | 在 DeepSeek 平台申请 |
| `DIFY_API_KEY` | Dify Agent 应用密钥 | 在 Dify 平台申请 |
| `DIFY_BASE_URL` | Dify 服务地址（需带 `/v1`） | `http://127.0.0.1/v1` |
| `OSS_ACCESS_KEY_ID` / `OSS_ACCESS_KEY_SECRET` | 阿里云 OSS 密钥（未配置时上传功能不可用，但系统可正常启动） | 按阿里云 RAM 填写 |
| `JWT_SECRET` | JWT 签名密钥，生产环境必须设置为随机长字符串 | 自定义 |

> 当前激活的配置为 `dev`（见 `application.yml` 的 `spring.profiles.active`）。如需切换环境，可修改该配置或通过 `-Dspring.profiles.active=prod` 指定。

### 3. 启动后端

```bash
cd backend
mvn -DskipTests install          # 安装全部子模块到本地仓库
mvn -pl xhzb-admin -am spring-boot:run
```

也可打包后运行：

```bash
mvn -DskipTests package -pl xhzb-admin -am
java -jar xhzb-admin/target/xhzb-admin.jar
```

后端默认端口 `8080`，接口文档：`http://localhost:8080/swagger-ui.html`。

### 4. 启动前端

```bash
cd frontend
npm install
npm run dev
```

浏览器访问 `http://localhost:9001`。开发环境 API 前缀为 `/dev-api`，已代理到 `http://localhost:8080`。

生产构建：

```bash
npm run build:prod
```

---

## 七、AI 与知识库说明

- **知识库导入**：知识库页面上传 PDF（限 10MB）后，系统从 OSS 下载、按页解析、切块并写入 Redis Stack 向量库；文档块信息保存到 `knowledge_base.remark`，删除时同步清理向量。
- **Embedding 分批**：千问 Embedding 接口单次最多 25 条，代码中按 20 条一批写入，避免 HTTP 400。
- **RAG 问答**：`/ai/rag-chat` 先检索相似文档块，再拼接 system prompt 调用 DeepSeek；费用类问题会追加主题检索，保证收费项目召回完整。
- **会话记忆**：会话与消息存储在 MySQL（`ai_chat_conversation` / `ai_chat_message`）；超过 12 条消息时自动压缩早期对话为摘要（`ai_chat_summary`），降低长对话信息丢失。
- **工具调用**：询问护理项目时，小智通过 `queryAllNursingProjects` 工具读取数据库真实数据，避免编造。

主要接口：

| 接口 | 说明 |
| --- | --- |
| `POST /ai/chat` | 普通流式对话（DeepSeek） |
| `POST /ai/rag-chat` | 带知识库检索的流式对话 |
| `GET /ai/history` | 会话列表 |
| `GET /ai/history/{chatId}` | 会话消息详情 |
| `GET /ai/summary/{chatId}` | 会话摘要与压缩状态 |
| `POST /ai/knowledge/import` | 导入知识库文件（txt / md / docx / pdf） |
| `POST /ai/dify/chat` | Dify Agent SSE 对话 |
| `POST /nursing/knowledgeBase/upload` | 知识库 PDF 上传与向量入库 |

---

## 八、安全说明

1. 本仓库为公开仓库，请勿提交任何 API Key、数据库密码、OSS 密钥或 JWT 密钥；统一使用环境变量。
2. 历史 Gitee 仓库中的提交可能包含旧配置，本项目推送到 GitHub 时已使用干净的单次初始提交，不含历史敏感信息。
3. 若曾泄露过密钥，请及时在对应平台轮换。
4. OSS Bucket 当前为公共读，生产环境建议改为私有 Bucket + 签名 URL。

---

## 九、许可

项目基于 [RuoYi-Vue](https://gitee.com/y_project/RuoYi-Vue)（MIT License）二次开发，详见 `backend/LICENSE` 与 `frontend/LICENSE`。
