package com.aianik.anik.ai.features.rag.search.pipeline.handler;

import cn.hutool.core.util.StrUtil;
import com.aianik.anik.ai.common.util.JsonUtil;
import com.aianik.anik.ai.features.rag.search.pipeline.RagSearchContext;
import com.aianik.anik.ai.features.rag.search.pipeline.RagSearchHandler;
import com.aianik.anik.ai.persistence.rag.dataobject.RagConfigDO;
import com.aianik.anik.ai.persistence.rag.mapper.RagMapper;
import com.aianik.anik.ai.persistence.rag.po.RagPO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@Order(10)
@RequiredArgsConstructor
public class ConfigResolveHandler implements RagSearchHandler {

    private static final int DEFAULT_RESULTS = 5;

    private final RagMapper knowledgeMapper;

    @Override
    public void handle(RagSearchContext ctx) {
        RagPO knowledge = knowledgeMapper.selectById(ctx.getRagId());
        if (knowledge == null) {
            log.error("Knowledge not found: {}", ctx.getRagId());
            ctx.setTerminated(true);
            return;
        }
        ctx.setKnowledge(knowledge);

        RagConfigDO configDO = ctx.getExternalConfigDO();
        if (configDO == null) {
            configDO = StrUtil.isNotBlank(knowledge.getConfig())
                    ? JsonUtil.parseObject(knowledge.getConfig(), RagConfigDO.class)
                    : new RagConfigDO();
            if (configDO == null) {
                configDO = new RagConfigDO();
            }
        }

        ctx.setSearchParams(withDefaults(configDO.getSearchParams()));
        ctx.setModelParams(configDO.getModelParams() != null
                ? configDO.getModelParams() : new RagConfigDO.ModelParams());
        ctx.setQuery(ctx.getOriginalQuery());
    }

    /** A knowledge base nobody has changed the search settings of has none yet. */
    static RagConfigDO.SearchParams withDefaults(RagConfigDO.SearchParams params) {
        RagConfigDO.SearchParams p = params != null ? params : new RagConfigDO.SearchParams();
        if (p.getResultCount() == null || p.getResultCount() < 1) {
            p.setResultCount(DEFAULT_RESULTS);
        }
        if (p.getEnterRerankCount() == null || p.getEnterRerankCount() < 1) {
            p.setEnterRerankCount(DEFAULT_RESULTS * 2);
        }
        return p;
    }
}
