package com.xhzb.ai.dify.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xhzb.ai.dify.config.DifyProperties;
import com.xhzb.ai.dify.domain.dto.DifyChatDto;
import com.xhzb.ai.dify.domain.vo.DifyConversationVo;
import com.xhzb.ai.dify.domain.vo.DifyMessageVo;
import com.xhzb.ai.dify.domain.vo.DifyPageVo;
import com.xhzb.ai.dify.service.IDifyChatService;
import com.xhzb.common.exception.ServiceException;
import com.xhzb.common.utils.SecurityUtils;
import com.xhzb.common.utils.StringUtils;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dify 智能体对话服务实现
 *
 * 统一使用 JDK HttpClient 调用 Dify OpenAPI：
 * - 普通接口（会话列表、历史消息、删除会话）一次性读取 JSON
 * - 对话接口（chat-messages）以 InputStream 方式逐行读取 SSE 并实时 flush 给前端
 *
 * @author xhzb
 */
@Slf4j
@Service
public class DifyChatServiceImpl implements IDifyChatService {

    /** SSE 数据行前缀 */
    private static final String SSE_DATA_PREFIX = "data:";

    /** 日志里单条报文最大打印长度，避免刷屏 */
    private static final int LOG_MAX_LENGTH = 1500;

    private final DifyProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;

    public DifyChatServiceImpl(DifyProperties properties) {
        this.properties = properties;
        // 固定使用 HTTP/1.1：Dify 前置服务对明文 h2c 升级支持不完善，避免流式响应被切分异常
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeout()))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        log.info("[Dify] 客户端初始化完成, baseUrl={}, apiKey={}", properties.getBaseUrl(), maskKey(properties.getApiKey()));
    }

    // ==================== 1. 发送对话消息 ====================

    @Override
    public void streamChat(DifyChatDto dto, HttpServletResponse response) throws IOException {
        if (dto == null || StringUtils.isEmpty(dto.getQuery()) || dto.getQuery().trim().isEmpty()) {
            throw new ServiceException("提问内容不能为空");
        }
        final String user = resolveUser(dto.getUser());
        final String conversationId = normalizeConversationId(dto.getConversationId());
        final String url = joinUrl("/chat-messages");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("inputs", dto.getInputs() == null ? Collections.emptyMap() : dto.getInputs());
        body.put("query", dto.getQuery());
        // 需求约定：对话接口 response_mode 必须为 streaming，Dify 才会以 SSE 形式返回
        body.put("response_mode", "streaming");
        // 新会话传空字符串，由 Dify 生成会话ID并在流式响应中回传
        body.put("conversation_id", conversationId);
        body.put("user", user);
        final String requestBody = objectMapper.writeValueAsString(body);

        log.info("[Dify] 发送对话消息 -> url={}, user={}, conversationId={}, query={}",
                url, user, conversationId.isEmpty() ? "(新会话)" : conversationId, dto.getQuery());
        log.debug("[Dify] 发送对话消息请求体: {}", requestBody);

        // 先切换为 SSE 响应，后续所有异常都以 SSE error 事件告知前端
        prepareSseResponse(response);
        PrintWriter writer = response.getWriter();

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                    .build();
        } catch (Exception e) {
            log.error("[Dify] 构造流式请求失败, url={}", url, e);
            writeSseError(writer, "构造 Dify 请求失败：" + e.getMessage());
            return;
        }

        final long startTime = System.currentTimeMillis();
        try {
            HttpResponse<InputStream> httpResponse = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = httpResponse.statusCode();
            log.info("[Dify] 对话接口响应状态码: {}", status);

            if (status != HttpServletResponse.SC_OK) {
                String errorBody = readQuietly(httpResponse.body());
                log.error("[Dify] 发送对话消息失败, httpStatus={}, body={}", status, errorBody);
                writeSseError(writer, "Dify 接口调用失败(HTTP " + status + ")：" + extractDifyMessage(errorBody));
                return;
            }

            forwardSse(httpResponse.body(), writer);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("[Dify] 流式对话线程被中断", e);
            writeSseError(writer, "对话已被中断，请重试");
        } catch (IOException e) {
            // 前端主动断开或 Dify 连接中断，属于常见情况，记录 warn 即可
            log.warn("[Dify] 流式对话 IO 异常（前端可能已断开连接）: {}", e.getMessage());
        } finally {
            try {
                writer.flush();
            } catch (Exception ignore) {
                // 连接已关闭，忽略
            }
            log.info("[Dify] 流式对话结束, 耗时={}ms", System.currentTimeMillis() - startTime);
        }
    }

    /**
     * 逐行转发 Dify 的 SSE 数据，每行立即 flush，保证前端持续输出
     */
    private void forwardSse(InputStream inputStream, PrintWriter writer) throws IOException {
        int lineCount = 0;
        int answerCount = 0;
        String conversationId = null;
        String messageId = null;

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineCount++;
                // 原样转发（含空行），保持 SSE 的 "event/data + 空行" 结构
                writer.write(line);
                writer.write('\n');
                writer.flush();

                if (!line.startsWith(SSE_DATA_PREFIX)) {
                    // event: xxx 这类行只需记录日志
                    if (log.isDebugEnabled() && !line.isEmpty()) {
                        log.debug("[Dify] SSE 行: {}", line);
                    }
                    continue;
                }

                String payload = line.substring(SSE_DATA_PREFIX.length()).trim();
                if (payload.isEmpty() || "[DONE]".equals(payload)) {
                    continue;
                }
                JsonNode node = parseJsonQuietly(payload);
                if (node == null) {
                    log.debug("[Dify] 非 JSON 的 SSE 数据: {}", truncate(payload));
                    continue;
                }

                String event = node.path("event").asText("");
                if (conversationId == null && node.hasNonNull("conversation_id")) {
                    conversationId = node.path("conversation_id").asText("");
                    messageId = node.path("message_id").asText("");
                    log.info("[Dify] 会话已建立, conversationId={}, messageId={}", conversationId, messageId);
                }

                switch (event) {
                    case "agent_message":
                    case "message":
                        answerCount++;
                        if (log.isDebugEnabled()) {
                            log.debug("[Dify] 增量答案({}): {}", answerCount, node.path("answer").asText(""));
                        }
                        break;
                    case "message_end":
                        log.info("[Dify] 消息输出完成, conversationId={}, messageId={}, 增量片段数={}",
                                conversationId, node.path("message_id").asText(messageId), answerCount);
                        break;
                    case "error":
                        log.error("[Dify] 流式对话返回错误事件: {}", node.path("message").asText(payload));
                        break;
                    case "agent_thought":
                        log.debug("[Dify] 智能体思考中, position={}", node.path("position").asInt());
                        break;
                    default:
                        if (log.isDebugEnabled()) {
                            log.debug("[Dify] 其他事件 event={}, data={}", event, truncate(payload));
                        }
                        break;
                }
            }
            // SSE 以空行结束，补一个换行让前端解析器正常收尾
            writer.write('\n');
            writer.flush();
        }
        log.info("[Dify] 流式数据转发结束, conversationId={}, 共 {} 行, 答案片段 {} 个", conversationId, lineCount, answerCount);
    }

    // ==================== 2. 获取会话列表 ====================

    @Override
    public DifyPageVo<DifyConversationVo> listConversations(String user, String lastId, Integer limit) {
        final String realUser = resolveUser(user);
        final int size = normalizeLimit(limit);

        StringBuilder url = new StringBuilder(joinUrl("/conversations"))
                .append("?user=").append(encode(realUser))
                .append("&limit=").append(size);
        if (StringUtils.isNotEmpty(lastId)) {
            url.append("&last_id=").append(encode(lastId));
        }

        log.info("[Dify] 获取会话列表 -> url={}", url);
        JsonNode root = getJson(url.toString(), "会话列表");

        List<DifyConversationVo> list = new ArrayList<>();
        for (JsonNode item : root.path("data")) {
            DifyConversationVo vo = new DifyConversationVo();
            vo.setId(item.path("id").asText());
            vo.setName(item.path("name").asText());
            vo.setStatus(item.path("status").asText());
            vo.setIntroduction(item.path("introduction").asText());
            vo.setCreatedAt(item.path("created_at").asLong());
            vo.setUpdatedAt(item.path("updated_at").asLong());
            list.add(vo);
        }

        DifyPageVo<DifyConversationVo> page = new DifyPageVo<>();
        page.setLimit(root.path("limit").asLong(size));
        page.setHasMore(root.path("has_more").asBoolean(false));
        page.setData(list);
        log.info("[Dify] 获取会话列表成功, 返回 {} 条, hasMore={}", list.size(), page.getHasMore());
        return page;
    }

    // ==================== 3. 获取会话历史消息 ====================

    @Override
    public DifyPageVo<DifyMessageVo> listMessages(String conversationId, String user, String firstId, Integer limit) {
        if (StringUtils.isEmpty(conversationId)) {
            throw new ServiceException("会话ID不能为空");
        }
        final String realUser = resolveUser(user);
        final int size = normalizeLimit(limit);

        StringBuilder url = new StringBuilder(joinUrl("/messages"))
                .append("?conversation_id=").append(encode(conversationId))
                .append("&user=").append(encode(realUser))
                .append("&limit=").append(size);
        if (StringUtils.isNotEmpty(firstId)) {
            url.append("&first_id=").append(encode(firstId));
        }

        log.info("[Dify] 获取会话历史消息 -> url={}", url);
        JsonNode root = getJson(url.toString(), "会话历史消息");

        List<DifyMessageVo> list = new ArrayList<>();
        for (JsonNode item : root.path("data")) {
            DifyMessageVo vo = new DifyMessageVo();
            vo.setId(item.path("id").asText());
            vo.setConversationId(item.path("conversation_id").asText());
            vo.setQuery(item.path("query").asText());
            vo.setAnswer(item.path("answer").asText());
            vo.setStatus(item.path("status").asText());
            vo.setError(item.path("error").asText());
            vo.setCreatedAt(item.path("created_at").asLong());
            list.add(vo);
        }

        DifyPageVo<DifyMessageVo> page = new DifyPageVo<>();
        page.setLimit(root.path("limit").asLong(size));
        page.setHasMore(root.path("has_more").asBoolean(false));
        page.setData(list);
        log.info("[Dify] 获取会话历史消息成功, conversationId={}, 返回 {} 条", conversationId, list.size());
        return page;
    }

    // ==================== 4. 删除会话 ====================

    @Override
    public void deleteConversation(String conversationId, String user) {
        if (StringUtils.isEmpty(conversationId)) {
            throw new ServiceException("会话ID不能为空");
        }
        final String realUser = resolveUser(user);
        final String url = joinUrl("/conversations/" + conversationId);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("user", realUser);
        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new ServiceException("构造删除会话请求失败：" + e.getMessage());
        }

        log.info("[Dify] 删除会话 -> url={}, user={}", url, realUser);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer " + properties.getApiKey())
                .header("Content-Type", "application/json")
                .timeout(Duration.ofMillis(properties.getRequestTimeout()))
                .method("DELETE", HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            log.info("[Dify] 删除会话响应状态码: {}, body={}", status, truncate(response.body()));
            if (status != HttpServletResponse.SC_OK && status != HttpServletResponse.SC_NO_CONTENT) {
                throw new ServiceException("删除会话失败：" + extractDifyMessage(response.body()));
            }
            log.info("[Dify] 删除会话成功, conversationId={}", conversationId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceException("删除会话被中断");
        } catch (IOException e) {
            log.error("[Dify] 删除会话异常, conversationId={}", conversationId, e);
            throw new ServiceException("删除会话异常：" + e.getMessage());
        }
    }

    // ==================== 内部通用方法 ====================

    /**
     * 发送 GET 请求并解析 JSON，非 200 统一抛业务异常
     */
    private JsonNode getJson(String url, String action) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer " + properties.getApiKey())
                .header("Accept", "application/json")
                .timeout(Duration.ofMillis(properties.getRequestTimeout()))
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            log.debug("[Dify] {} 响应状态码={}, body={}", action, status, truncate(response.body()));
            if (status != HttpServletResponse.SC_OK) {
                log.error("[Dify] {} 调用失败, httpStatus={}, body={}", action, status, truncate(response.body()));
                throw new ServiceException("Dify " + action + "接口调用失败：" + extractDifyMessage(response.body()));
            }
            JsonNode root = parseJsonQuietly(response.body());
            if (root == null) {
                log.error("[Dify] {} 返回内容无法解析: {}", action, truncate(response.body()));
                throw new ServiceException("Dify " + action + "接口返回数据解析失败");
            }
            return root;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceException("Dify " + action + "接口调用被中断");
        } catch (IOException e) {
            log.error("[Dify] {} 接口 IO 异常, url={}", action, url, e);
            throw new ServiceException("Dify " + action + "接口调用异常：" + e.getMessage());
        }
    }

    /**
     * 设置 SSE 响应头，关闭各类缓冲，保证实时输出
     */
    private void prepareSseResponse(HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("text/event-stream");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setHeader("Connection", "keep-alive");
        // 关闭 Nginx 等反向代理的响应缓冲
        response.setHeader("X-Accel-Buffering", "no");
    }

    /**
     * 以 SSE 事件的形式向前端推送错误信息，前端可统一在解析逻辑中处理
     */
    private void writeSseError(PrintWriter writer, String message) {
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("event", "error");
            data.put("message", message);
            data.put("conversation_id", "");
            String line = SSE_DATA_PREFIX + " " + objectMapper.writeValueAsString(data);
            log.warn("[Dify] 向前端推送错误事件: {}", message);
            writer.write(line);
            writer.write("\n\n");
            writer.flush();
        } catch (Exception e) {
            log.error("[Dify] 推送错误事件失败: {}", message, e);
        }
    }

    /**
     * 解析 Dify 终端用户标识：优先取前端传入，其次按登录用户生成，最后使用游客标识
     */
    private String resolveUser(String user) {
        if (StringUtils.isNotEmpty(user)) {
            return user;
        }
        Long userId = null;
        try {
            userId = SecurityUtils.getUserId();
        } catch (Exception e) {
            // /ai/dify/** 已放行，未登录时获取用户会抛异常，这里降级为游客
            log.debug("[Dify] 获取当前登录用户失败，使用游客标识: {}", e.getMessage());
        }
        String prefix = StringUtils.isEmpty(properties.getUserPrefix()) ? "xhzb" : properties.getUserPrefix();
        if (userId == null || userId <= 0) {
            return prefix + "_guest";
        }
        return prefix + "_" + userId;
    }

    /**
     * 会话ID归一化：null / "null" / 空串 都视为新会话
     */
    private String normalizeConversationId(String conversationId) {
        if (StringUtils.isEmpty(conversationId) || "null".equalsIgnoreCase(conversationId)
                || "undefined".equalsIgnoreCase(conversationId)) {
            return "";
        }
        return conversationId.trim();
    }

    private int normalizeLimit(Integer limit) {
        int defaultLimit = properties.getDefaultLimit() <= 0 ? 20 : properties.getDefaultLimit();
        if (limit == null || limit <= 0) {
            return defaultLimit;
        }
        return Math.min(limit, 100);
    }

    private String joinUrl(String path) {
        String base = properties.getBaseUrl();
        if (StringUtils.isEmpty(base)) {
            throw new ServiceException("未配置 Dify 服务地址(dify.base-url)");
        }
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + (path.startsWith("/") ? path : "/" + path);
    }

    private String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private JsonNode parseJsonQuietly(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 读取输入流内容（用于错误报文），异常时返回空串
     */
    private String readQuietly(InputStream inputStream) {
        if (inputStream == null) {
            return "";
        }
        try (InputStream in = inputStream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int len;
            while ((len = in.read(buffer)) != -1) {
                out.write(buffer, 0, len);
                if (out.size() > 8192) {
                    break;
                }
            }
            return out.toString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("[Dify] 读取错误报文失败: {}", e.getMessage());
            return "";
        }
    }

    /**
     * 从 Dify 错误报文里提取 message 字段，提取不到则返回原始报文
     */
    private String extractDifyMessage(String body) {
        if (StringUtils.isEmpty(body)) {
            return "未知错误";
        }
        JsonNode node = parseJsonQuietly(body);
        if (node != null && node.hasNonNull("message")) {
            return node.path("message").asText();
        }
        return truncate(body);
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= LOG_MAX_LENGTH ? text : text.substring(0, LOG_MAX_LENGTH) + "...(已截断)";
    }

    private String maskKey(String apiKey) {
        if (StringUtils.isEmpty(apiKey)) {
            return "(未配置)";
        }
        if (apiKey.length() <= 10) {
            return apiKey.charAt(0) + "****";
        }
        return apiKey.substring(0, 8) + "****" + apiKey.substring(apiKey.length() - 4);
    }
}
