package com.aianik.anik.ai.openapi.client.core;

import com.aianik.anik.ai.common.execption.AnikAiException;
import com.aianik.anik.ai.common.openapi.dto.OpenApiChatSyncResponse;
import com.aianik.anik.ai.common.openapi.dto.OpenApiChatRequest;
import com.aianik.anik.ai.common.openapi.dto.OpenApiConversationVO;
import com.aianik.anik.ai.common.openapi.dto.OpenApiCreateConversationRequest;
import com.aianik.anik.ai.common.openapi.dto.OpenApiMessageVO;
import com.aianik.anik.ai.common.openapi.dto.OpenApiUserRegisterRequest;
import com.aianik.anik.ai.common.openapi.dto.OpenApiUserQueryRequest;
import com.aianik.anik.ai.common.openapi.dto.OpenApiUserVO;
import com.aianik.anik.ai.common.openapi.dto.OpenApiAgentVO;
import com.aianik.anik.ai.common.openapi.dto.OpenApiAgentIdentityRequest;
import com.aianik.anik.ai.common.openapi.dto.OpenApiConversationIdentityRequest;
import com.aianik.anik.ai.common.openapi.dto.OpenApiConversationQueryRequest;
import com.aianik.anik.ai.openapi.client.core.api.OpenApiAgentClient;
import com.aianik.anik.ai.openapi.client.core.api.OpenApiChatClient;
import com.aianik.anik.ai.openapi.client.core.api.OpenApiConversationClient;
import com.aianik.anik.ai.openapi.client.core.api.OpenApiUserClient;
import com.aianik.anik.ai.openapi.client.core.listener.SseEventListener;
import com.aianik.anik.ai.common.model.PageResult;
import com.aianik.anik.ai.common.model.Result;

import java.util.List;

/**
 * Anik AI OpenAPI Fluent Builder facade
 * <p>
 * Usage example:
 * <pre>
 * // streaming conversation
 * AnikAiOpenApi.chat(agentId)
 *     .conversationId("conv-123")
 *     .content("Hello")
 *     .listener(myListener)
 *     .stream();
 *
 * // synchronous conversation
 * ChatSyncResponse resp = AnikAiOpenApi.chat(agentId)
 *     .conversationId("conv-123")
 *     .content("Hello")
 *     .execute();
 * </pre>
 *
 * @author opensnail
 * @date 2026-04-24
 */
public class AnikAiOpenApi {

    private static OpenApiChatClient chatClient;
    private static OpenApiConversationClient conversationClient;
    private static OpenApiAgentClient agentClient;
    private static OpenApiUserClient userClient;

    public static void init(OpenApiChatClient chat, OpenApiConversationClient conv,
                            OpenApiAgentClient agent, OpenApiUserClient user) {
        chatClient = chat;
        conversationClient = conv;
        agentClient = agent;
        userClient = user;
    }

    // ==================== Chat ====================

    public static ChatBuilder chat(Long agentId) {
        return new ChatBuilder(agentId);
    }

    public static class ChatBuilder {
        private final Long agentId;
        private String openId;
        private String conversationId;
        private String content;
        private List<Long> disabledMcpServerIds;
        private List<Long> disabledSkillIds;
        private SseEventListener listener;

        ChatBuilder(Long agentId) {
            this.agentId = agentId;
        }

        public ChatBuilder conversationId(String conversationId) {
            this.conversationId = conversationId;
            return this;
        }

        public ChatBuilder openId(String openId) {
            this.openId = openId;
            return this;
        }

        public ChatBuilder content(String content) {
            this.content = content;
            return this;
        }

        public ChatBuilder disabledMcpServerIds(List<Long> ids) {
            this.disabledMcpServerIds = ids;
            return this;
        }

        public ChatBuilder disabledSkillIds(List<Long> ids) {
            this.disabledSkillIds = ids;
            return this;
        }

        public ChatBuilder listener(SseEventListener listener) {
            this.listener = listener;
            return this;
        }

        public void stream() {
            checkClient();
            chatClient.chatStream(buildRequest(), listener);
        }

        public OpenApiChatSyncResponse execute() {
            checkClient();
            Result<OpenApiChatSyncResponse> result = chatClient.chatSync(buildRequest());
            if (result.getStatus() != 1) {
                throw new AnikAiException("Chat failed: " + result.getMessage());
            }
            return result.getData();
        }

        private OpenApiChatRequest buildRequest() {
            if (openId == null || openId.isBlank()) {
                throw new IllegalStateException("openId is required for OpenAPI chat");
            }
            OpenApiChatRequest req = new OpenApiChatRequest();
            req.setAgentId(agentId);
            req.setOpenId(openId);
            req.setConversationId(conversationId);
            req.setContent(content);
            req.setDisabledMcpServerIds(disabledMcpServerIds);
            req.setDisabledSkillIds(disabledSkillIds);
            return req;
        }

        private void checkClient() {
            if (chatClient == null) {
                throw new IllegalStateException("AnikAiOpenApi not initialized. Use @EnableAnikAiOpenApi or call AnikAiOpenApi.init()");
            }
        }
    }

    // ==================== Conversations ====================

    public static ConversationBuilder conversations(Long agentId) {
        return new ConversationBuilder(agentId);
    }

    public static class ConversationBuilder {
        private final Long agentId;
        private String openId;
        private String conversationId;

        ConversationBuilder(Long agentId) {
            this.agentId = agentId;
        }

        public ConversationBuilder conversationId(String conversationId) {
            this.conversationId = conversationId;
            return this;
        }

        public ConversationBuilder openId(String openId) {
            this.openId = openId;
            return this;
        }

        public PageResult<List<OpenApiConversationVO>> list() {
            return list(1, 20);
        }

        public PageResult<List<OpenApiConversationVO>> list(int page, int size) {
            checkClient();
            requireOpenId();
            OpenApiConversationQueryRequest request = new OpenApiConversationQueryRequest();
            request.setAgentId(agentId);
            request.setOpenId(openId);
            request.setPage(page);
            request.setSize(size);
            return conversationClient.listConversations(request);
        }

        public Result<OpenApiConversationVO> create(String title) {
            checkClient();
            requireOpenId();
            OpenApiCreateConversationRequest request = new OpenApiCreateConversationRequest();
            request.setAgentId(agentId);
            request.setOpenId(openId);
            request.setTitle(title);
            return conversationClient.createConversation(request);
        }

        public Result<Void> delete() {
            checkClient();
            requireOpenId();
            OpenApiConversationIdentityRequest request = new OpenApiConversationIdentityRequest();
            request.setAgentId(agentId);
            request.setConversationId(conversationId);
            request.setOpenId(openId);
            return conversationClient.deleteConversation(request);
        }

        public Result<List<OpenApiMessageVO>> messages() {
            checkClient();
            requireOpenId();
            OpenApiConversationIdentityRequest request = new OpenApiConversationIdentityRequest();
            request.setAgentId(agentId);
            request.setConversationId(conversationId);
            request.setOpenId(openId);
            return conversationClient.getMessages(request);
        }

        private void checkClient() {
            if (conversationClient == null) {
                throw new IllegalStateException("AnikAiOpenApi not initialized. Use @EnableAnikAiOpenApi or call AnikAiOpenApi.init()");
            }
        }

        private void requireOpenId() {
            if (openId == null || openId.isBlank()) {
                throw new IllegalStateException("openId is required for OpenAPI conversation operations");
            }
        }
    }

    // ==================== Agents ====================

    public static Result<List<OpenApiAgentVO>> listAgents() {
        if (agentClient == null) {
            throw new IllegalStateException("AnikAiOpenApi not initialized");
        }
        return agentClient.listAgents();
    }

    public static Result<OpenApiAgentVO> getAgent(Long agentId) {
        if (agentClient == null) {
            throw new IllegalStateException("AnikAiOpenApi not initialized");
        }
        OpenApiAgentIdentityRequest request = new OpenApiAgentIdentityRequest();
        request.setAgentId(agentId);
        return agentClient.getAgent(request);
    }

    // ==================== User ====================

    public static UserRegisterBuilder registerUser() {
        return new UserRegisterBuilder();
    }

    public static Result<OpenApiUserVO> getUser(String openId) {
        if (userClient == null) {
            throw new IllegalStateException("AnikAiOpenApi not initialized");
        }
        OpenApiUserQueryRequest request = new OpenApiUserQueryRequest();
        request.setOpenId(openId);
        return userClient.getUser(request);
    }

    public static class UserRegisterBuilder {
        private String externalId;
        private String nickname;

        public UserRegisterBuilder externalId(String externalId) {
            this.externalId = externalId;
            return this;
        }

        public UserRegisterBuilder nickname(String nickname) {
            this.nickname = nickname;
            return this;
        }

        public OpenApiUserVO execute() {
            if (userClient == null) {
                throw new IllegalStateException("AnikAiOpenApi not initialized");
            }
            OpenApiUserRegisterRequest request = new OpenApiUserRegisterRequest();
            request.setExternalId(externalId);
            request.setNickname(nickname);
            Result<OpenApiUserVO> result = userClient.register(request);
            if (result.getStatus() != 1) {
                throw new AnikAiException("User register failed: " + result.getMessage());
            }
            return result.getData();
        }
    }
}
