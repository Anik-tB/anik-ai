package com.aianik.anik.ai.vector.storage.vector.builtin;

import com.aianik.anik.ai.common.Lifecycle;
import com.aianik.anik.ai.vector.storage.enums.VectorStoreType;
import com.aianik.anik.ai.vector.storage.vector.VectorStoreFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@RequiredArgsConstructor
public class BuiltInVectorLifecycle implements Lifecycle {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void start() {
        Map<String, BuiltInVectorStore.Index> cache = BuiltInVectorStore.newCache();
        VectorStoreFactory.REGISTER.put(VectorStoreType.BUILT_IN, config -> new BuiltInVectorStore(
                jdbcTemplate, cache, config.getEmbeddingModel(), config.getDimensions()));
    }

    @Override
    public void close() {
    }
}
