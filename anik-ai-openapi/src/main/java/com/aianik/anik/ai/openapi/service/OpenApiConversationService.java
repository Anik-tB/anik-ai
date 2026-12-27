package com.aianik.anik.ai.openapi.service;

import com.aianik.anik.ai.memory.store.ShortTermMemoryStore;
import com.aianik.anik.ai.admin.vo.PageResult;
import com.aianik.anik.ai.common.openapi.dto.OpenApiConversationIdentityRequest;
import com.aianik.anik.ai.common.openapi.dto.OpenApiConversationQueryRequest;
import com.aianik.anik.ai.common.openapi.dto.OpenApiCreateConversationRequest;
import com.aianik.anik.ai.openapi.dto.OpenApiConversationVO;
import com.aianik.anik.ai.openapi.dto.OpenApiMessageVO;
import com.aianik.anik.ai.openapi.security.OpenApiSessionUtils;
import com.aianik.anik.ai.persistence.admin.po.UserPO;
import com.aianik.anik.ai.persistence.agent.mapper.AgentConversationMapper;
import com.aianik.anik.ai.persistence.agent.mapper.AgentConversationRecordMapper;
import com.aianik.anik.ai.persistence.agent.po.AgentConversationPO;
import com.aianik.anik.ai.persistence.agent.po.AgentConversationRecordPO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * OpenAPI session management service
 *
 * @author opensnail
 * @date 2026-04-24
 */
@Service
@RequiredArgsConstructor
public class OpenApiConversationService {

    private final AgentConversationMapper conversationMapper;
    private final AgentConversationRecordMapper conversationRecordMapper;
    private final OpenApiUserResolver openApiUserResolver;
    private final OpenApiAgentService openApiAgentService;
    private final ShortTermMemoryStore shortTermMemoryStore;

    public PageResult<List<OpenApiConversationVO>> listConversations(OpenApiConversationQueryRequest request) {
        Long userId = resolveUserId(request.getOpenId());

        Page<AgentConversationPO> pageParam = new Page<>(request.getPage(), request.getSize());
        Page<AgentConversationPO> result = conversationMapper.selectPage(pageParam,
                new LambdaQueryWrapper<AgentConversationPO>()
                        .eq(AgentConversationPO::getAgentId, request.getAgentId())
                        .eq(AgentConversationPO::getUserId, userId)
                        .orderByDesc(AgentConversationPO::getUpdateDt));
        return new PageResult<>(result, result.getRecords().stream().map(this::toVO).collect(Collectors.toList()));
    }

    public OpenApiConversationVO createConversation(OpenApiCreateConversationRequest request) {
        openApiAgentService.requireOwn(request.getAgentId());
        Long userId = resolveUserId(request.getOpenId());

        AgentConversationPO po = AgentConversationPO.builder()
                .agentId(request.getAgentId())
                .userId(userId)
                .conversationId(UUID.randomUUID().toString())
                .title(request.getTitle())
                .createDt(LocalDateTime.now())
                .updateDt(LocalDateTime.now())
                .build();
        conversationMapper.insert(po);
        return toVO(po);
    }

    public void deleteConversation(OpenApiConversationIdentityRequest request) {
        Long userId = resolveUserId(request.getOpenId());

        int deleted = conversationMapper.delete(
                new LambdaQueryWrapper<AgentConversationPO>()
                        .eq(AgentConversationPO::getAgentId, request.getAgentId())
                        .eq(AgentConversationPO::getConversationId, request.getConversationId())
                        .eq(AgentConversationPO::getUserId, userId));

        if (deleted > 0) {
            shortTermMemoryStore.evict(request.getConversationId());
        }
        conversationRecordMapper.delete(
                new LambdaQueryWrapper<AgentConversationRecordPO>()
                        .eq(AgentConversationRecordPO::getAgentId, request.getAgentId())
                        .eq(AgentConversationRecordPO::getConversationId, request.getConversationId())
                        .eq(AgentConversationRecordPO::getUserId, userId));
    }

    public List<OpenApiMessageVO> getMessages(OpenApiConversationIdentityRequest request) {
        Long userId = resolveUserId(request.getOpenId());

        List<AgentConversationRecordPO> records = conversationRecordMapper.selectList(
                new LambdaQueryWrapper<AgentConversationRecordPO>()
                        .eq(AgentConversationRecordPO::getAgentId, request.getAgentId())
                        .eq(AgentConversationRecordPO::getConversationId, request.getConversationId())
                        .eq(AgentConversationRecordPO::getUserId, userId)
                        .orderByAsc(AgentConversationRecordPO::getCreateDt));

        return records.stream().map(r -> OpenApiMessageVO.builder()
                .role(r.getRole())
                .content(r.getContent())
                .status(r.getStatus())
                .createDt(r.getCreateDt())
                .build()).collect(Collectors.toList());
    }

    private OpenApiConversationVO toVO(AgentConversationPO po) {
        return OpenApiConversationVO.builder()
                .conversationId(po.getConversationId())
                .agentId(po.getAgentId())
                .title(po.getTitle())
                .createDt(po.getCreateDt())
                .updateDt(po.getUpdateDt())
                .build();
    }

    private Long resolveUserId(String openId) {
        String appId = OpenApiSessionUtils.current().getAppId();
        UserPO user = openApiUserResolver.resolvePlatformUser(appId, openId);
        return user.getId();
    }
}
