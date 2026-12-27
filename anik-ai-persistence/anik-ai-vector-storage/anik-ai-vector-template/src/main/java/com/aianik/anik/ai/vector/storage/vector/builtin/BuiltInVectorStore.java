package com.aianik.anik.ai.vector.storage.vector.builtin;

import com.aianik.anik.ai.common.model.ModelCallException;
import com.aianik.anik.ai.common.model.embedding.AnikEmbeddingResponse;
import com.aianik.anik.ai.common.model.embedding.EmbeddingVector;
import com.aianik.anik.ai.common.util.JsonUtil;
import com.aianik.anik.ai.model.model.embedding.AnikEmbeddingModel;
import com.aianik.anik.ai.vector.storage.enums.VectorStoreType;
import com.aianik.anik.ai.vector.storage.exception.VectorStoreException;
import com.aianik.anik.ai.vector.storage.vector.api.AnikAiVectorStore;
import com.aianik.anik.ai.vector.storage.vector.api.VectorAddRequest;
import com.aianik.anik.ai.vector.storage.vector.api.VectorDocument;
import com.aianik.anik.ai.vector.storage.vector.api.VectorSearchRequest;
import com.aianik.anik.ai.vector.storage.vector.api.VectorSearchResult;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.type.TypeReference;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps vectors in the database of the server itself, so that knowledge bases work without
 * PostgreSQL, Milvus or Elasticsearch. Every search compares the question with all vectors of the
 * knowledge base in memory: exact, and quick up to roughly a hundred thousand chunks.
 */
public class BuiltInVectorStore implements AnikAiVectorStore {

    private static final int BATCH = 10;

    private final JdbcTemplate jdbc;
    private final Map<String, Index> cache;
    private final AnikEmbeddingModel model;
    private final Integer dimensions;

    public BuiltInVectorStore(JdbcTemplate jdbc, Map<String, Index> cache, AnikEmbeddingModel model, Integer dimensions) {
        this.jdbc = jdbc;
        this.cache = cache;
        this.model = model;
        this.dimensions = dimensions;
    }

    /** The vectors of one index, one after the other in a single array. */
    public record Index(long rows, long lastId, int dimension, long[] ids, float[] vectors) {
    }

    @Override
    public String getType() {
        return VectorStoreType.BUILT_IN.getType();
    }

    @Override
    public void add(VectorAddRequest request) {
        if (request == null || request.getDocuments() == null || request.getDocuments().isEmpty()) {
            return;
        }
        requireName(request.getIndexName());
        List<VectorDocument> documents = request.getDocuments();
        for (int from = 0; from < documents.size(); from += BATCH) {
            List<VectorDocument> batch = documents.subList(from, Math.min(from + BATCH, documents.size()));
            List<float[]> vectors = embed(batch.stream().map(d -> d.getContent() == null ? "" : d.getContent()).toList());
            List<Object[]> rows = new ArrayList<>(batch.size());
            for (int i = 0; i < batch.size(); i++) {
                VectorDocument document = batch.get(i);
                rows.add(new Object[]{request.getIndexName(), document.getId(), document.getContent(),
                        JsonUtil.toJsonString(document.getMetadata() == null ? Map.of() : document.getMetadata()),
                        vectors.get(i).length, encode(vectors.get(i))});
            }
            jdbc.batchUpdate("DELETE FROM anik_ai_vector WHERE index_name = ? AND doc_id = ?",
                    batch.stream().map(d -> new Object[]{request.getIndexName(), d.getId()}).toList());
            jdbc.batchUpdate("INSERT INTO anik_ai_vector (index_name, doc_id, content, metadata, dimension, embedding) "
                    + "VALUES (?, ?, ?, ?, ?, ?)", rows);
        }
    }

    @Override
    public void delete(String indexName, List<String> ids) {
        requireName(indexName);
        if (ids != null && !ids.isEmpty()) {
            jdbc.batchUpdate("DELETE FROM anik_ai_vector WHERE index_name = ? AND doc_id = ?",
                    ids.stream().map(id -> new Object[]{indexName, id}).toList());
        }
    }

    @Override
    public void deleteByIndexName(String indexName) {
        requireName(indexName);
        jdbc.update("DELETE FROM anik_ai_vector WHERE index_name = ?", indexName);
        cache.remove(indexName);
    }

    @Override
    public List<VectorSearchResult> search(VectorSearchRequest request) {
        if (request == null) {
            return Collections.emptyList();
        }
        requireName(request.getIndexName());
        if (request.getFilterExpression() != null && !request.getFilterExpression().isBlank()) {
            throw new VectorStoreException("The built-in vector store has no filter expressions");
        }
        Index index = load(request.getIndexName());
        if (index.ids().length == 0 || request.getTopK() <= 0) {
            return Collections.emptyList();
        }
        float[] question;
        if (request.getQueryVector() != null) {
            question = normalize(request.getQueryVector());
        } else if (request.getQueryText() != null && !request.getQueryText().isBlank()) {
            question = embed(List.of(request.getQueryText())).get(0);
        } else {
            return Collections.emptyList();
        }
        if (question.length != index.dimension()) {
            throw new VectorStoreException("The knowledge base was built with " + index.dimension()
                    + " dimensions, the model now returns " + question.length + ". Process the documents again.");
        }
        return read(best(index, question, request.getTopK()));
    }

    @Override
    public boolean test() {
        jdbc.queryForObject("SELECT COUNT(*) FROM anik_ai_vector", Long.class);
        return true;
    }

    private record Hit(long id, float score) {
    }

    private static List<Hit> best(Index index, float[] question, int topK) {
        PriorityQueue<Hit> worstFirst = new PriorityQueue<>(Comparator.comparingDouble(Hit::score));
        int d = index.dimension();
        for (int row = 0; row < index.ids().length; row++) {
            float score = 0;
            int offset = row * d;
            for (int i = 0; i < d; i++) {
                score += index.vectors()[offset + i] * question[i];
            }
            if (worstFirst.size() < topK) {
                worstFirst.add(new Hit(index.ids()[row], score));
            } else if (score > worstFirst.peek().score()) {
                worstFirst.poll();
                worstFirst.add(new Hit(index.ids()[row], score));
            }
        }
        List<Hit> hits = new ArrayList<>(worstFirst);
        hits.sort(Comparator.comparingDouble(Hit::score).reversed());
        return hits;
    }

    private List<VectorSearchResult> read(List<Hit> hits) {
        Map<Long, VectorSearchResult> found = new HashMap<>();
        String marks = String.join(",", Collections.nCopies(hits.size(), "?"));
        jdbc.query("SELECT id, doc_id, content, metadata FROM anik_ai_vector WHERE id IN (" + marks + ")", rs -> {
            Map<String, Object> metadata = JsonUtil.parseObject(rs.getString("metadata"), new TypeReference<>() {
            });
            found.put(rs.getLong("id"), VectorSearchResult.builder()
                    .id(rs.getString("doc_id"))
                    .content(rs.getString("content"))
                    .metadata(metadata == null ? new HashMap<>() : new HashMap<>(metadata))
                    .build());
        }, hits.stream().map(Hit::id).toArray());
        List<VectorSearchResult> results = new ArrayList<>(hits.size());
        for (Hit hit : hits) {
            VectorSearchResult result = found.get(hit.id());
            if (result != null) {
                result.setScore(hit.score());
                results.add(result);
            }
        }
        return results;
    }

    /** Reads the vectors once and again only after a change, also when another server changed them. */
    private Index load(String indexName) {
        long[] state = jdbc.queryForObject(
                "SELECT COUNT(*), COALESCE(MAX(id), 0), COALESCE(MAX(dimension), 0) FROM anik_ai_vector WHERE index_name = ?",
                (rs, n) -> new long[]{rs.getLong(1), rs.getLong(2), rs.getLong(3)}, indexName);
        Index cached = cache.get(indexName);
        if (cached != null && cached.rows() == state[0] && cached.lastId() == state[1]) {
            return cached;
        }
        int dimension = (int) state[2];
        List<Long> ids = new ArrayList<>();
        List<float[]> vectors = new ArrayList<>();
        jdbc.query("SELECT id, embedding FROM anik_ai_vector WHERE index_name = ? AND dimension = ? AND id <= ?", rs -> {
            ids.add(rs.getLong(1));
            vectors.add(decode(rs.getBytes(2)));
        }, indexName, dimension, state[1]);
        float[] all = new float[Math.multiplyExact(ids.size(), dimension)];
        for (int i = 0; i < vectors.size(); i++) {
            System.arraycopy(vectors.get(i), 0, all, i * dimension, dimension);
        }
        Index index = new Index(state[0], state[1], dimension, ids.stream().mapToLong(Long::longValue).toArray(), all);
        cache.put(indexName, index);
        return index;
    }

    private List<float[]> embed(List<String> texts) {
        try {
            AnikEmbeddingResponse response = model.embedBatch(
                    new AnikEmbeddingModel.EmbeddingBatchModelDTO(texts, dimensions));
            List<EmbeddingVector> vectors = response.getVectors();
            if (vectors == null || vectors.size() != texts.size()) {
                throw new VectorStoreException("The embedding model did not answer for every text");
            }
            return vectors.stream().map(v -> normalize(v.getVector())).toList();
        } catch (ModelCallException e) {
            throw new VectorStoreException("Embedding failed: " + e.getMessage(), e);
        }
    }

    static float[] normalize(float[] vector) {
        double sum = 0;
        for (float v : vector) {
            sum += (double) v * v;
        }
        float length = (float) Math.sqrt(sum);
        float[] out = new float[vector.length];
        for (int i = 0; i < out.length && length > 0; i++) {
            out[i] = vector[i] / length;
        }
        return out;
    }

    static byte[] encode(float[] vector) {
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * Float.BYTES);
        buffer.asFloatBuffer().put(vector);
        return buffer.array();
    }

    static float[] decode(byte[] bytes) {
        float[] vector = new float[bytes.length / Float.BYTES];
        ByteBuffer.wrap(bytes).asFloatBuffer().get(vector);
        return vector;
    }

    private static void requireName(String indexName) {
        if (indexName == null || indexName.isBlank()) {
            throw new VectorStoreException("indexName cannot be empty");
        }
    }

    /** One cache for all knowledge bases. */
    public static Map<String, Index> newCache() {
        return new ConcurrentHashMap<>();
    }
}
