package com.aianik.anik.ai.starter;

import com.aianik.anik.ai.common.model.embedding.AnikEmbeddingResponse;
import com.aianik.anik.ai.common.model.embedding.EmbeddingVector;
import com.aianik.anik.ai.model.model.embedding.AnikEmbeddingModel;
import com.aianik.anik.ai.vector.storage.exception.VectorStoreException;
import com.aianik.anik.ai.vector.storage.vector.api.VectorAddRequest;
import com.aianik.anik.ai.vector.storage.vector.api.VectorDocument;
import com.aianik.anik.ai.vector.storage.vector.api.VectorSearchRequest;
import com.aianik.anik.ai.vector.storage.vector.api.VectorSearchResult;
import com.aianik.anik.ai.vector.storage.vector.builtin.BuiltInVectorStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs on H2, or on MySQL when TEST_DB_URL is set (user root, password in TEST_DB_PASSWORD).
 */
class DatabaseTest {

    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void database() {
        String mysql = System.getenv("TEST_DB_URL");
        dataSource = mysql != null
                ? new DriverManagerDataSource(mysql, "root", System.getenv("TEST_DB_PASSWORD"))
                : new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                        + ";MODE=MySQL;DATABASE_TO_UPPER=FALSE;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(dataSource);
        new DatabaseSetup(dataSource).initializeDatabase();
        jdbc.update("DELETE FROM anik_ai_vector");
        jdbc.update("DELETE FROM anik_ai_user");
    }

    @Test
    void setupKeepsDataAndUpgradesOldDatabases() {
        jdbc.update("INSERT INTO anik_ai_user (role, username, password) VALUES (2, 'admin', 'x')");
        jdbc.execute("DROP TABLE anik_ai_vector");
        jdbc.execute("ALTER TABLE anik_ai_user MODIFY password VARCHAR(64) NOT NULL");
        new DatabaseSetup(dataSource).initializeDatabase();
        new DatabaseSetup(dataSource).initializeDatabase();
        jdbc.update("UPDATE anik_ai_user SET password = ?", "y".repeat(200));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM anik_ai_user", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM anik_ai_vector", Integer.class));
    }

    /** Turns "1 0 0" into the vector (1, 0, 0). */
    private static AnikEmbeddingModel model() {
        return (AnikEmbeddingModel) Proxy.newProxyInstance(AnikEmbeddingModel.class.getClassLoader(),
                new Class<?>[]{AnikEmbeddingModel.class}, (proxy, method, args) -> {
                    List<EmbeddingVector> vectors = new ArrayList<>();
                    for (String text : ((AnikEmbeddingModel.EmbeddingBatchModelDTO) args[0]).texts()) {
                        String[] parts = text.split(" ");
                        float[] vector = new float[parts.length];
                        for (int i = 0; i < parts.length; i++) {
                            vector[i] = Float.parseFloat(parts[i]);
                        }
                        vectors.add(new EmbeddingVector(vectors.size(), text, vector));
                    }
                    return AnikEmbeddingResponse.builder().vectors(vectors).build();
                });
    }

    private static VectorDocument document(String id, String vector) {
        return new VectorDocument(id, vector, null, Map.of("chunkId", id));
    }

    private static List<String> ids(BuiltInVectorStore store, String index, String question, int top) {
        return store.search(VectorSearchRequest.builder().indexName(index).queryText(question).topK(top).build())
                .stream().map(VectorSearchResult::getId).toList();
    }

    @Test
    void vectorStoreFindsTheNearestAndSeesChanges() {
        BuiltInVectorStore store = new BuiltInVectorStore(jdbc, BuiltInVectorStore.newCache(), model(), 3);
        assertTrue(ids(store, "rag_1", "1 0 0", 3).isEmpty());
        store.add(new VectorAddRequest("rag_1", List.of(
                document("1", "10 0 0"), document("2", "1 1 0"), document("3", "0 0 1"))));
        store.add(new VectorAddRequest("rag_2", List.of(document("9", "1 0 0"))));
        List<VectorSearchResult> found = store.search(
                VectorSearchRequest.builder().indexName("rag_1").queryText("2 0 0").topK(2).build());
        assertEquals(List.of("1", "2"), found.stream().map(VectorSearchResult::getId).toList());
        assertEquals(1f, found.get(0).getScore(), 1e-5);
        assertEquals("1", String.valueOf(found.get(0).getMetadata().get("chunkId")));

        // the same document again replaces the old one, also for another server with an own cache
        BuiltInVectorStore other = new BuiltInVectorStore(jdbc, BuiltInVectorStore.newCache(), model(), 3);
        assertEquals("3", ids(other, "rag_1", "0 0 1", 1).get(0));
        store.add(new VectorAddRequest("rag_1", List.of(document("3", "1 0 0"), document("1", "0 0 1"))));
        assertEquals(List.of("3"), ids(other, "rag_1", "1 0 0", 1));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM anik_ai_vector WHERE index_name = 'rag_1'", Integer.class));

        store.delete("rag_1", List.of("3"));
        assertEquals(List.of("2"), ids(other, "rag_1", "1 0 0", 1));
        assertThrows(VectorStoreException.class, () -> ids(store, "rag_1", "1 0", 1));
        store.deleteByIndexName("rag_1");
        assertTrue(ids(other, "rag_1", "1 0 0", 1).isEmpty());
        assertEquals(List.of("9"), ids(store, "rag_2", "1 0 0", 1));
    }
}
