package com.xhzb.ai.dify.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Dify 智能体对接配置
 *
 * 对应 application.yml 中的 dify 节点：
 * dify:
 *   base-url: http://127.0.0.1/v1
 *   api-key: app-xxxx
 *
 * @author xhzb
 */
@Data
@Component
@ConfigurationProperties(prefix = "dify")
public class DifyProperties {

    /** Dify 服务地址（带 /v1 后缀） */
    private String baseUrl = "http://127.0.0.1/v1";

    /** Dify 应用（Agent）密钥 */
    private String apiKey;

    /** 建立连接超时时间（毫秒） */
    private int connectTimeout = 10000;

    /** 普通接口（会话列表/历史消息/删除）的响应超时时间（毫秒） */
    private int requestTimeout = 30000;

    /** 未登录用户默认的 Dify 终端用户标识前缀 */
    private String userPrefix = "xhzb";

    /** 会话列表默认条数 */
    private int defaultLimit = 20;
}
