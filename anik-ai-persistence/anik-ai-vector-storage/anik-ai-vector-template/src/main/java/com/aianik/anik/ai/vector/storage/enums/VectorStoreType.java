package com.aianik.anik.ai.vector.storage.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum VectorStoreType {

    PG_VECTOR("PG_VECTOR"),
    MILVUS("MILVUS"),
    ELASTICSEARCH("ELASTICSEARCH"),
    MONGO("MONGO"),
    BUILT_IN("BUILT_IN");

    private final String type;
}
