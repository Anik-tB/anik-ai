package com.aianik.anik.ai.agent.core.resolver;

import com.aianik.anik.ai.agent.common.config.AnikAiAgentProperties;
import com.aianik.anik.ai.agent.common.rpc.RpcClient;
import com.aianik.anik.ai.common.dto.agent.ChatDispatchRequest;
import com.aianik.anik.ai.agent.core.tool.HttpTool;
import com.aianik.anik.ai.agent.core.tool.ReadSkillTool;
import com.aianik.anik.ai.agent.core.tool.ShellTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Client-side Skill tool parser
 * <p>
 * Register 3 tools (consistent with the server side):
 * <ul>
 *   <li>{@code read_skill} — Get the complete content + file of the skill through gRPC callback Server</li>
 *   <li>{@code shell} — Execute shell commands in the skill's temporary directory</li>
 *   <li>{@code http_request} — Makes an HTTP request</li>
 * </ul>
 *
 * @author opensnail
 */
@Slf4j
public class ClientSkillToolResolver {

    private static final int DEFAULT_SHELL_MAX_OUTPUT_LINES = 500;

    private final RpcClient rpcClient;
    private final String skillTempDir;
    private final AnikAiAgentProperties.ToolConfig tools;

    public ClientSkillToolResolver(RpcClient rpcClient, String skillTempDir,
                                   AnikAiAgentProperties.ToolConfig tools) {
        this.rpcClient = rpcClient;
        this.skillTempDir = skillTempDir;
        this.tools = tools;
    }

    /**
     * Building a tool callback from a list of Skill descriptors
     */
    public List<ToolCallback> resolve(ChatDispatchRequest request) {
        List<ChatDispatchRequest.SkillDescriptor> skills = request.getSkills();
        if (skills == null || skills.isEmpty()) {
            return List.of();
        }

        List<ToolCallback> callbacks = new ArrayList<>();
        try {
            String skillPrompt = SkillPromptConstants.SYSTEM_PROMPT_TEMPLATE
                    .replace("{skills_list}", buildSkillsList(skills));
            if (!tools.isShellEnabled()) {
                skillPrompt += "\nThe `shell` tool is switched off on this node. Do not try to run scripts; "
                        + "say so when a skill needs one.\n";
            }
            request.setSystemPrompt((request.getSystemPrompt() == null ? "" : request.getSystemPrompt()) + skillPrompt);

            callbacks.addAll(Arrays.asList(ToolCallbacks.from(
                    new ReadSkillTool(skills, rpcClient, skillTempDir),
                    new HttpTool(tools.getHttpTimeout(), tools.getHttpAllowedHosts()))));
            if (tools.isShellEnabled()) {
                callbacks.addAll(Arrays.asList(ToolCallbacks.from(
                        new ShellTool(skillTempDir, tools.getShellTimeout(), DEFAULT_SHELL_MAX_OUTPUT_LINES))));
            }
            log.info("Skill tools ready: {} skills, shell {}", skills.size(), tools.isShellEnabled() ? "on" : "off");
        } catch (Exception e) {
            log.warn("Failed to resolve skill tools", e);
        }

        return callbacks;
    }

    /**
     * Build a lightweight Skill list (only name + description + filePath), without complete skillContent
     */
    public String buildSkillsList(List<ChatDispatchRequest.SkillDescriptor> skills) {
        StringBuilder sb = new StringBuilder();
        for (ChatDispatchRequest.SkillDescriptor skill : skills) {
            sb.append("- **").append(skill.getName()).append("**");
            if (skill.getDescription() != null) {
                sb.append(": ").append(skill.getDescription());
            }
            sb.append(" → Supporting file directory: `").append(getSkillTempDir(skill)).append("`");
            sb.append("\n");
        }
        return sb.toString();
    }

    public Path getSkillTempDir(ChatDispatchRequest.SkillDescriptor po) {
        return ReadSkillTool.skillDir(skillTempDir, po.getId(), po.getVersion());
    }
}
