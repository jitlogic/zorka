package com.jitlogic.zico.store.elastic.client;

import static org.assertj.core.api.Assertions.assertThat;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Every {@link ElasticClient} method against {@link FakeElastic}: the fast equivalent of the container test. */
class ElasticClientFakeTest {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final String PREFIX = "t";
    static final FakeElastic FAKE = new FakeElastic();
    static final ElasticClient client = FAKE.client();

    @AfterAll
    static void noUnsupportedRequests() {
        FAKE.assertNoUnsupportedRequests();
    }

    static JsonNode json(String s) {
        return JSON.readTree(s);
    }

    @Test
    void infoReportsElasticsearch9() {
        assertThat(client.info().get("version").get("number").asString()).startsWith("9.");
    }

    @Test
    void closeLeavesTheCallerFactoryUsable() {
        var other = FAKE.client();
        other.close();

        assertThat(other.info().get("version")).isNotNull();
    }

    @Test
    void indexLifecycle() {
        var index = PREFIX + "-life";
        client.createIndex(index, json("{\"settings\":{\"number_of_shards\":1,\"number_of_replicas\":0},"
                + "\"mappings\":{\"properties\":{\"svc\":{\"type\":\"keyword\"},\"n\":{\"type\":\"long\"}}}}"));

        var result = client.bulk(List.of(
                BulkOp.index(index, json("{\"svc\":\"a\",\"n\":1}")),
                BulkOp.index(index, json("{\"svc\":\"a\",\"n\":2}")),
                BulkOp.index(index, json("{\"svc\":\"b\",\"n\":3}"))));
        assertThat(result.errors()).isFalse();
        assertThat(result.items()).hasSize(3).allSatisfy(i -> assertThat(i.status()).isEqualTo(201));

        client.refresh(PREFIX + "-li*");

        var res = client.search(
                PREFIX + "-li*",
                json("{\"size\":10,\"query\":{\"match_all\":{}},\"sort\":[{\"n\":\"asc\"}],"
                        + "\"aggs\":{\"by_svc\":{\"terms\":{\"field\":\"svc\"}}}}"));
        assertThat(res.get("hits").get("total").get("value").asInt()).isEqualTo(3);
        assertThat(res.get("hits").get("hits")).hasSize(3);
        assertThat(res.get("hits").get("hits").get(0).get("_source").get("n").asInt()).isEqualTo(1);
        var buckets = res.get("aggregations").get("by_svc").get("buckets");
        assertThat(buckets).hasSize(2);
        assertThat(buckets.get(0).get("key").asString()).isEqualTo("a");
        assertThat(buckets.get(0).get("doc_count").asInt()).isEqualTo(2);

        var infos = client.catIndices(PREFIX + "-li*");
        assertThat(infos).hasSize(1);
        assertThat(infos.get(0).name()).isEqualTo(index);
        assertThat(infos.get(0).status()).isEqualTo("open");
        assertThat(infos.get(0).docsCount()).isEqualTo(3);
        assertThat(infos.get(0).storeSizeBytes()).isPositive();

        var stats = client.stats(index);
        assertThat(stats.docsCount()).isEqualTo(3);
        assertThat(stats.primariesStoreBytes()).isPositive();
        assertThat(stats.totalStoreBytes()).isPositive();

        client.forceMerge(index, 1);

        client.deleteIndex(index);
        assertThat(client.catIndices(index)).isEmpty();
    }

    @Test
    void bulkReportsRejectedDocumentsPerItem() {
        var index = PREFIX + "-bad";
        client.createIndex(index, json("{\"settings\":{\"number_of_replicas\":0},"
                + "\"mappings\":{\"properties\":{\"n\":{\"type\":\"long\"}}}}"));
        var result = client.bulk(List.of(
                BulkOp.index(index, json("{\"n\":1}")), BulkOp.index(index, json("{\"n\":\"not a number\"}"))));
        assertThat(result.errors()).isTrue();
        assertThat(result.items().get(0).status()).isEqualTo(201);
        assertThat(result.items().get(1).status()).isEqualTo(400);
        assertThat(result.items().get(1).errorType()).isEqualTo("document_parsing_exception");
        assertThat(result.items().get(1).reason()).isNotBlank();
    }

    @Test
    void catIndicesWithoutMatchIsEmpty() {
        assertThat(client.catIndices("nomatch-" + PREFIX + "*")).isEmpty();
        assertThat(client.catIndices("nomatch-" + PREFIX)).isEmpty();
    }

    @Test
    void createIndexTwiceIsConflict() {
        var index = PREFIX + "-dup";
        client.createIndex(index, json("{}"));
        assertThatThrownBy(() -> client.createIndex(index, json("{}")))
                .isInstanceOfSatisfying(ElasticException.class, e -> {
                    assertThat(e.isConflict()).isTrue();
                    assertThat(e.status()).isEqualTo(400);
                    assertThat(e.errorType()).isEqualTo("resource_already_exists_exception");
                });
    }

    @Test
    void deleteOfUnknownIndexIsNotFound() {
        assertThatThrownBy(() -> client.deleteIndex(PREFIX + "-unknown"))
                .isInstanceOfSatisfying(ElasticException.class, e -> assertThat(e.isNotFound()).isTrue());
    }
}
