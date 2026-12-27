package com.aianik.anik.ai.feature.agent.chain;

import com.aianik.anik.ai.feature.agent.persist.ChatResultPersistService;
import com.aianik.anik.ai.common.dto.agent.ChatDispatchRequest;
import com.aianik.anik.ai.common.grpc.client.GrpcChannelUtil;
import com.aianik.anik.ai.common.grpc.constant.UriConstants;
import com.aianik.anik.ai.common.util.JsonUtil;
import com.aianik.anik.ai.persistence.agent.po.AgentPO;
import com.aianik.anik.ai.persistence.admin.po.UserPO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;

import java.util.Map;
import java.util.UUID;

/**
 * End point of the chain of responsibility: Assemble {@link com.aianik.anik.ai.common.dto.agent.ChatDispatchRequest} from {@link AgentChatContext} and call the remote Client via gRPC streaming.
 */
@Slf4j
@Component
@Order(80)
@RequiredArgsConstructor
public class LlmCallHandler implements AgentChatHandler {

    private static final int DEFAULT_SHORT_TERM_WINDOW = 20;

    private final ChatResultPersistService chatResultPersistService;
    private final com.aianik.anik.ai.persistence.app.mapper.AppMapper appMapper;

    @Value("${server.port:8080}")
    private int serverHttpPort;

    @Override
    public void handle(AgentChatContext ctx) {
        if (ctx.isTerminated()) {
            return;
        }

        if (ctx.getTargetClient() == null) {
            sendError(ctx.getEmitter(), "No available client instance found");
            ctx.setTerminated(true);
            return;
        }

        if (ctx.getModelConfig() == null) {
            sendError(ctx.getEmitter(), "Model configuration missing");
            ctx.setTerminated(true);
            return;
        }

        com.aianik.anik.ai.common.dto.agent.ChatDispatchRequest request = buildDispatchRequest(ctx);
        String dispatchBody = JsonUtil.toJsonString(request);

        int shortTermWindow = ctx.getAgent().getShortTermMemorySize() != null && ctx.getAgent().getShortTermMemorySize() > 0
                ? ctx.getAgent().getShortTermMemorySize()
                : DEFAULT_SHORT_TERM_WINDOW;

        log.info("Dispatching chat via chain: host={}:{}, conversationId={}, modelName={}",
                ctx.getTargetClient().getHostIp(),
                ctx.getTargetClient().getGrpcPort(),
                ctx.getConversationId(),
                ctx.getModelConfig().getModelKey());

        try {
            GrpcChannelUtil.sendServerStreaming(
                    ctx.getTargetClient().getChannel(),
                    UriConstants.CHAT_DISPATCH,
                    dispatchBody,
                    agentHeaders(ctx),
                    new ChatStreamObserver(ctx, chatResultPersistService, shortTermWindow));
            ctx.setStreamDispatchStarted(true);
        } catch (Exception e) {
            ctx.setStreamDispatchStarted(false);
            throw e;
        }
    }

    /** The agent node only accepts chats that carry its own app id and token. */
    private Map<String, String> agentHeaders(AgentChatContext ctx) {
        com.aianik.anik.ai.persistence.app.po.AppPO app = appMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.aianik.anik.ai.persistence.app.po.AppPO>()
                        .eq(com.aianik.anik.ai.persistence.app.po.AppPO::getAppId, ctx.getAgent().getAppId()));
        if (app == null) {
            throw new IllegalStateException("App does not exist: " + ctx.getAgent().getAppId());
        }
        return Map.of(
                com.aianik.anik.ai.common.grpc.constant.HeaderConstants.APP_ID, app.getAppId(),
                com.aianik.anik.ai.common.grpc.constant.HeaderConstants.TOKEN, app.getToken());
    }

    private ChatDispatchRequest buildDispatchRequest(AgentChatContext ctx) {
        AgentPO agent = ctx.getAgent();
        UserPO user = ctx.getUser();
        String traceId = ensureTraceId(ctx);
        String rootSpanId = ensureRootSpanId(ctx);

        ChatDispatchRequest.AgentConfig agentConfig = ChatDispatchRequest.AgentConfig.builder()
                .agentId(agent.getId())
                .name(agent.getName())
                .instruction(agent.getInstruction())
                .mcpEnabled(agent.getMcpEnabled())
                .skillEnabled(agent.getSkillEnabled())
                .ragEnabled(agent.getRagEnabled())
                .memoryEnabled(agent.getMemoryEnabled())
                .embeddingModelId(ctx.getModelId())
                .ragId(agent.getRagId())
                .build();

        ChatDispatchRequest.UserInfo userInfo = ChatDispatchRequest.UserInfo.builder()
                .userId(user.getId())
                .userName(user.getUsername() != null ? user.getUsername() : "")
                .openId(ctx.getOpenId())
                .build();

        return ChatDispatchRequest.builder()
                .requestId(UUID.randomUUID().toString())
                .traceId(traceId)
                .rootSpanId(rootSpanId)
                .agentConfig(agentConfig)
                .userInfo(userInfo)
                .conversationId(ctx.getConversationId())
                .userMessage(ctx.getContent())
                .modelConfig(ctx.getModelConfig())
                .mcpServers(ctx.getMcpServerDescriptors())
                .skills(ctx.getSkillDescriptors())
                .historyMessages(ctx.getHistoryMessages())
                .memoryContext(ctx.getMemoryContext())
                .systemPrompt(ctx.getSystemPrompt())
                .serverHttpPort(serverHttpPort)
                .build();
    }

    private String ensureTraceId(AgentChatContext ctx) {
        String traceId = ctx.getTraceId();
        if (traceId == null || traceId.isBlank()) {
            traceId = UUID.randomUUID().toString();
            ctx.setTraceId(traceId);
            log.warn("TraceId missing before dispatch, generated fallback traceId={}", traceId);
        }
        return traceId;
    }

    private String ensureRootSpanId(AgentChatContext ctx) {
        String rootSpanId = ctx.getRootSpanId();
        if (rootSpanId == null || rootSpanId.isBlank()) {
            rootSpanId = UUID.randomUUID().toString();
            ctx.setRootSpanId(rootSpanId);
            if (ctx.getRootSpanStartTimeMs() == null) {
                ctx.setRootSpanStartTimeMs(System.currentTimeMillis());
            }
            log.warn("RootSpanId missing before dispatch, generated fallback rootSpanId={}", rootSpanId);
        }
        return rootSpanId;
    }

    private static void sendError(ResponseBodyEmitter emitter, String message) {
        try {
            emitter.send("[ERROR] " + message);
            emitter.complete();
        } catch (Exception e) {
            log.warn("Failed to send error to emitter", e);
        }
    }
}
