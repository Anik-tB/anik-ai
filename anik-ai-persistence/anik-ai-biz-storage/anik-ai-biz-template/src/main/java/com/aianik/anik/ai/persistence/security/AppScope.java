package com.aianik.anik.ai.persistence.security;

import com.aianik.anik.ai.persistence.agent.mapper.AgentMapper;
import com.aianik.anik.ai.persistence.agent.po.AgentPO;
import com.aianik.anik.ai.persistence.agent.mapper.AgentSkillMapper;
import com.aianik.anik.ai.persistence.agent.po.AgentSkillPO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * An agent node may only read what the agents of its own app use.
 */
@Component
@RequiredArgsConstructor
public class AppScope {

    private final AgentMapper agentMapper;
    private final AgentSkillMapper agentSkillMapper;

    public boolean hasAgent(String appId, Long agentId) {
        return appId != null && agentId != null && agentMapper.selectCount(agents(appId).eq(AgentPO::getId, agentId)) > 0;
    }

    public boolean hasKnowledge(String appId, Long ragId) {
        return appId != null && ragId != null && agentMapper.selectCount(agents(appId).eq(AgentPO::getRagId, ragId)) > 0;
    }

    public boolean hasSkill(String appId, Long skillId) {
        if (appId == null || skillId == null) {
            return false;
        }
        List<Long> agentIds = agentSkillMapper.selectList(
                        new LambdaQueryWrapper<AgentSkillPO>().eq(AgentSkillPO::getSkillId, skillId))
                .stream().map(AgentSkillPO::getAgentId).toList();
        return !agentIds.isEmpty() && agentMapper.selectCount(agents(appId).in(AgentPO::getId, agentIds)) > 0;
    }

    private static LambdaQueryWrapper<AgentPO> agents(String appId) {
        return new LambdaQueryWrapper<AgentPO>().eq(AgentPO::getAppId, appId);
    }
}
