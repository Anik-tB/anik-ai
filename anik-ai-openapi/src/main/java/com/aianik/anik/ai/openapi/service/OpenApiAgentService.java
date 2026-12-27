package com.aianik.anik.ai.openapi.service;

import com.aianik.anik.ai.openapi.security.OpenApiSessionUtils;
import com.aianik.anik.ai.common.enums.agent.AgentStatusEnum;
import com.aianik.anik.ai.common.execption.AnikAiException;
import com.aianik.anik.ai.common.openapi.dto.OpenApiAgentVO;
import com.aianik.anik.ai.persistence.agent.mapper.AgentMapper;
import com.aianik.anik.ai.persistence.agent.po.AgentPO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * OpenAPI Agent query service
 *
 * @author opensnail
 * @date 2026-04-24
 */
@Service
@RequiredArgsConstructor
public class OpenApiAgentService {

    private final AgentMapper agentMapper;

    public List<OpenApiAgentVO> listAgents() {
        List<AgentPO> agents = agentMapper.selectList(
                new LambdaQueryWrapper<AgentPO>()
                        .eq(AgentPO::getStatus, AgentStatusEnum.ACTIVE.getStatus())
                        .eq(AgentPO::getAppId, OpenApiSessionUtils.current().getAppId())
                        .orderByDesc(AgentPO::getUpdateDt));

        return agents.stream().map(this::toVO).collect(Collectors.toList());
    }

    public OpenApiAgentVO getAgent(Long agentId) {
        return toVO(requireOwn(agentId));
    }

    /** An app can only use its own agents. */
    public AgentPO requireOwn(Long agentId) {
        AgentPO agent = agentId == null ? null : agentMapper.selectById(agentId);
        if (agent == null || !AgentStatusEnum.ACTIVE.getStatus().equals(agent.getStatus())
                || !OpenApiSessionUtils.current().getAppId().equals(agent.getAppId())) {
            throw new AnikAiException("Agent does not exist: " + agentId);
        }
        return agent;
    }

    private OpenApiAgentVO toVO(AgentPO po) {
        return OpenApiAgentVO.builder()
                .id(po.getId())
                .name(po.getName())
                .description(po.getDescription())
                .avatar(po.getAvatar())
                .greeting(po.getGreeting())
                .status(po.getStatus())
                .build();
    }
}
