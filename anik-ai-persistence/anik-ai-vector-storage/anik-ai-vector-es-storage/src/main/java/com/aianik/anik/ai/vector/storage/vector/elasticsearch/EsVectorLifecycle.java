package com.aianik.anik.ai.vector.storage.vector.elasticsearch;

import com.aianik.anik.ai.common.Lifecycle;
import com.aianik.anik.ai.common.util.JsonUtil;
import com.aianik.anik.ai.vector.storage.enums.VectorStoreType;
import com.aianik.anik.ai.vector.storage.vector.VectorStoreFactory;
import org.springframework.stereotype.Component;

/**
 * <p>
 *
 * </p>
 *
 * @author opensnail
 * @date 2026-04-02
 */
@Component
public class EsVectorLifecycle implements Lifecycle {

    @Override
    public void start() {
        VectorStoreFactory.REGISTER.put(VectorStoreType.ELASTICSEARCH, configDTO ->
                new ElasticsearchAnikAiVectorStore(
                        configDTO.getEmbeddingModel(),
                        configDTO.getDimensions(),
                        JsonUtil.parseObject(configDTO.getConfig(), ElasticsearchVectorSettings.class)
                ));
    }

    @Override
    public void close() {

    }
}
