// SPDX-FileCopyrightText: Copyright ThingsBoard, Inc.
// SPDX-License-Identifier: BUSL-1.1
package org.thingsboard.server.openapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.thingsboard.server.common.data.queue.ProcessingStrategyType;
import org.thingsboard.server.common.data.queue.SubmitStrategyType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Checks docs/openapi/queue-api.yaml, the OpenAPI specification of QueueController, against the code.
 */
class QueueApiSpecTest {

    private static final String SPEC = "docs/openapi/queue-api.yaml";
    private static final String SYSTEM_OR_TENANT = "Available for users with 'SYS_ADMIN' or 'TENANT_ADMIN' authority.";
    private static final String SYSTEM = "Available for users with 'SYS_ADMIN' authority.";

    private static JsonNode spec;

    @BeforeAll
    static void loadSpec() throws IOException {
        spec = new ObjectMapper(new YAMLFactory()).readTree(findSpec().toFile());
    }

    @Test
    void isOpenApi31() {
        assertThat(spec.path("openapi").asText()).startsWith("3.1");
    }

    @Test
    void coversExactlyTheQueueControllerOperations() {
        assertThat(operations()).containsExactlyInAnyOrder(
                "GET /api/queues",
                "POST /api/queues",
                "GET /api/queues/{}",
                "DELETE /api/queues/{}",
                "GET /api/queues/name/{}");
    }

    @Test
    void allReferencesResolve() {
        assertReferencesResolve(spec);
    }

    @Test
    void summariesAndDescriptionsComeFromTheApiOperationAnnotations() {
        assertThat(operation("GET", "/api/queues").path("summary").asText()).isEqualTo("Get Queues (getTenantQueuesByServiceType)");
        assertThat(operation("GET", "/api/queues/{}").path("summary").asText()).isEqualTo("Get Queue (getQueueById)");
        assertThat(operation("GET", "/api/queues/name/{}").path("summary").asText()).isEqualTo("Get Queue (getQueueByName)");
        assertThat(operation("POST", "/api/queues").path("summary").asText()).isEqualTo("Create Or Update Queue (saveQueue)");
        assertThat(operation("DELETE", "/api/queues/{}").path("summary").asText()).isEqualTo("Delete Queue (deleteQueue)");

        assertThat(text(operation("GET", "/api/queues").path("description"))).isEqualTo(normalize(
                "Returns a page of queues registered in the platform. You can specify parameters to filter the results. " +
                "The result is wrapped with PageData object that allows you to iterate over result set using pagination. " +
                "See response schema for more details. " + SYSTEM_OR_TENANT));
        assertThat(text(operation("GET", "/api/queues/{}").path("description"))).isEqualTo(normalize(
                "Fetch the Queue object based on the provided Queue Id. " + SYSTEM_OR_TENANT));
        assertThat(text(operation("GET", "/api/queues/name/{}").path("description"))).isEqualTo(normalize(
                "Fetch the Queue object based on the provided Queue name. " + SYSTEM_OR_TENANT));
        assertThat(text(operation("POST", "/api/queues").path("description"))).isEqualTo(normalize(
                "Create or update the Queue. When creating queue, platform generates Queue Id as " +
                "[time-based UUID](https://en.wikipedia.org/wiki/Universally_unique_identifier#Version_1_(date-time_and_MAC_address)). " +
                "Specify existing Queue id to update the queue. Referencing non-existing Queue Id will cause 'Not Found' error. " +
                "Queue name is unique in the scope of sysadmin. " +
                "Remove 'id', 'tenantId' from the request body example (below) to create new Queue entity. " + SYSTEM));
        assertThat(text(operation("DELETE", "/api/queues/{}").path("description"))).isEqualTo(normalize(
                "Deletes the Queue. " + SYSTEM));
    }

    @Test
    void getQueuesHasTheServiceTypeAndPageParameters() {
        JsonNode op = operation("GET", "/api/queues");
        assertThat(parameterNames(op)).containsExactlyInAnyOrder("serviceType", "pageSize", "page", "textSearch", "sortProperty", "sortOrder");

        JsonNode serviceType = parameter(op, "serviceType", "query");
        assertThat(serviceType.path("required").asBoolean()).isTrue();
        assertThat(enumOf(serviceType.path("schema"))).containsExactlyInAnyOrder("TB-RULE-ENGINE", "TB-CORE", "TB-TRANSPORT", "JS-EXECUTOR");
        assertThat(text(serviceType.path("description"))).isEqualTo("Service type (implemented only for the TB-RULE-ENGINE)");

        for (String name : List.of("pageSize", "page")) {
            JsonNode p = parameter(op, name, "query");
            assertThat(p.path("required").asBoolean()).as(name + " is required").isTrue();
            assertThat(types(p.path("schema"))).as(name).contains("integer");
        }
        assertThat(text(parameter(op, "pageSize", "query").path("description"))).isEqualTo("Maximum amount of entities in a one page");
        assertThat(text(parameter(op, "page", "query").path("description"))).isEqualTo("Sequence number of page starting from 0");

        for (String name : List.of("textSearch", "sortProperty", "sortOrder")) {
            assertThat(parameter(op, name, "query").path("required").asBoolean(false)).as(name + " is optional").isFalse();
        }
        assertThat(text(parameter(op, "textSearch", "query").path("description")))
                .isEqualTo("The case insensitive 'substring' filter based on the queue name.");
        assertThat(enumOf(parameter(op, "sortProperty", "query").path("schema"))).containsExactlyInAnyOrder("createdTime", "name", "topic");
        assertThat(enumOf(parameter(op, "sortOrder", "query").path("schema"))).containsExactlyInAnyOrder("ASC", "DESC");
    }

    @Test
    void getQueuesReturnsAPageOfQueues() {
        JsonNode page = responseSchema(operation("GET", "/api/queues"), "200");
        Map<String, JsonNode> props = properties(page);
        assertThat(props).containsKeys("data", "totalPages", "totalElements", "hasNext");
        assertThat(types(props.get("data"))).contains("array");
        assertThat(types(props.get("totalPages"))).contains("integer");
        assertThat(types(props.get("totalElements"))).contains("integer");
        assertThat(types(props.get("hasNext"))).contains("boolean");
        assertQueueSchema(resolve(props.get("data")).path("items"));
    }

    @Test
    void getQueueByIdAndByNameReturnAQueue() {
        JsonNode byId = operation("GET", "/api/queues/{}");
        JsonNode queueId = pathParameter(byId);
        assertThat(text(queueId.path("description")))
                .isEqualTo("A string value representing the queue id. For example, '784f394c-42b6-435a-983c-b7beff2784f9'");
        assertQueueSchema(responseSchema(byId, "200"));

        JsonNode byName = operation("GET", "/api/queues/name/{}");
        // The source describes the queue name parameter as an id; the specification keeps the text of the code.
        assertThat(text(pathParameter(byName).path("description"))).isEqualTo("A string value representing the queue id. For example, 'Main'");
        assertQueueSchema(responseSchema(byName, "200"));
    }

    @Test
    void saveQueueTakesAQueueAndTheServiceType() {
        JsonNode op = operation("POST", "/api/queues");
        JsonNode serviceType = parameter(op, "serviceType", "query");
        assertThat(serviceType.path("required").asBoolean()).isTrue();
        assertThat(enumOf(serviceType.path("schema"))).containsExactlyInAnyOrder("TB-RULE-ENGINE", "TB-CORE", "TB-TRANSPORT", "JS-EXECUTOR");

        JsonNode body = resolve(op.path("requestBody"));
        assertThat(body.path("required").asBoolean()).isTrue();
        assertThat(text(body.path("description"))).isEqualTo("A JSON value representing the queue.");
        assertQueueSchema(jsonSchema(body.path("content")));
        assertQueueSchema(responseSchema(op, "200"));
    }

    @Test
    void deleteQueueTakesTheQueueIdAndReturnsNoBody() {
        JsonNode op = operation("DELETE", "/api/queues/{}");
        assertThat(pathParameter(op).path("required").asBoolean()).isTrue();
        JsonNode ok = resolve(op.path("responses").path("200"));
        assertThat(ok.isMissingNode()).as("200 response").isFalse();
        assertThat(ok.path("content").isMissingNode() || ok.path("content").isEmpty()).as("void handler has no body").isTrue();
    }

    private static void assertQueueSchema(JsonNode schemaRef) {
        Map<String, JsonNode> props = properties(schemaRef);
        assertThat(props).containsKeys("id", "createdTime", "tenantId", "name", "topic", "pollInterval", "partitions",
                "consumerPerPartition", "packProcessingTimeout", "submitStrategy", "processingStrategy", "additionalInfo");
        // @JsonIgnore getters of Queue and its base classes
        assertThat(props).doesNotContainKeys("customProperties", "duplicateMsgToAllPartitions", "entityType", "uuidId", "additionalInfoBytes");
        assertThat(types(props.get("name"))).contains("string");
        assertThat(types(props.get("topic"))).contains("string");
        assertThat(types(props.get("pollInterval"))).contains("integer");
        assertThat(types(props.get("partitions"))).contains("integer");
        assertThat(types(props.get("consumerPerPartition"))).contains("boolean");
        assertThat(types(props.get("packProcessingTimeout"))).contains("integer");
        assertThat(types(props.get("createdTime"))).contains("integer");
        assertThat(properties(props.get("id"))).containsKey("id");
        assertThat(properties(props.get("tenantId"))).containsKey("id");

        Map<String, JsonNode> submit = properties(props.get("submitStrategy"));
        assertThat(submit).containsOnlyKeys("type", "batchSize");
        assertThat(enumOf(submit.get("type"))).containsExactlyInAnyOrderElementsOf(names(SubmitStrategyType.values()));
        assertThat(types(submit.get("batchSize"))).contains("integer");

        Map<String, JsonNode> processing = properties(props.get("processingStrategy"));
        assertThat(processing).containsOnlyKeys("type", "retries", "failurePercentage", "pauseBetweenRetries", "maxPauseBetweenRetries");
        assertThat(enumOf(processing.get("type"))).containsExactlyInAnyOrderElementsOf(names(ProcessingStrategyType.values()));
        assertThat(types(processing.get("retries"))).contains("integer");
        assertThat(types(processing.get("failurePercentage"))).contains("number");
        assertThat(types(processing.get("pauseBetweenRetries"))).contains("integer");
        assertThat(types(processing.get("maxPauseBetweenRetries"))).contains("integer");
    }

    // ---- OpenAPI document helpers ----

    private static final Set<String> HTTP_METHODS = Set.of("get", "put", "post", "delete", "patch", "head", "options", "trace");

    private static Path findSpec() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve(SPEC);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return fail("The specification file " + SPEC + " was not found in the project root");
    }

    /** "METHOD /path" of every operation, with each path variable written as {}. */
    private static Set<String> operations() {
        Set<String> result = new TreeSet<>();
        spec.path("paths").properties().forEach(path -> path.getValue().properties().forEach(op -> {
            if (HTTP_METHODS.contains(op.getKey())) {
                result.add(op.getKey().toUpperCase() + " " + normalizePath(path.getKey()));
            }
        }));
        return result;
    }

    private static String normalizePath(String path) {
        return path.replaceAll("\\{[^}]*}", "{}");
    }

    private static JsonNode pathItem(String path) {
        for (Map.Entry<String, JsonNode> entry : spec.path("paths").properties()) {
            if (normalizePath(entry.getKey()).equals(path)) {
                return resolve(entry.getValue());
            }
        }
        return fail("No path " + path + " in the specification");
    }

    private static JsonNode operation(String method, String path) {
        JsonNode op = pathItem(path).path(method.toLowerCase());
        assertThat(op.isObject()).as(method + " " + path + " is in the specification").isTrue();
        return op;
    }

    /** The parameters of the operation and of its path item, with $ref resolved. */
    private static List<JsonNode> parameters(JsonNode op) {
        List<JsonNode> result = new ArrayList<>();
        op.path("parameters").forEach(p -> result.add(resolve(p)));
        spec.path("paths").forEach(item -> item.properties().forEach(e -> {
            if (e.getValue() == op) {
                resolve(item).path("parameters").forEach(p -> {
                    JsonNode resolved = resolve(p);
                    boolean overridden = result.stream().anyMatch(r -> r.path("name").equals(resolved.path("name"))
                            && r.path("in").equals(resolved.path("in")));
                    if (!overridden) {
                        result.add(resolved);
                    }
                });
            }
        }));
        return result;
    }

    private static Set<String> parameterNames(JsonNode op) {
        Set<String> names = new HashSet<>();
        parameters(op).forEach(p -> names.add(p.path("name").asText()));
        return names;
    }

    private static JsonNode parameter(JsonNode op, String name, String in) {
        return parameters(op).stream()
                .filter(p -> name.equals(p.path("name").asText()) && in.equals(p.path("in").asText()))
                .findFirst()
                .orElseGet(() -> fail("No " + in + " parameter " + name + " in " + op.path("operationId").asText()));
    }

    /** The only path parameter of the operation, whatever its name. */
    private static JsonNode pathParameter(JsonNode op) {
        List<JsonNode> path = parameters(op).stream().filter(p -> "path".equals(p.path("in").asText())).toList();
        assertThat(path).hasSize(1);
        return path.get(0);
    }

    private static JsonNode responseSchema(JsonNode op, String status) {
        JsonNode response = resolve(op.path("responses").path(status));
        assertThat(response.isObject()).as(status + " response of " + op.path("operationId").asText()).isTrue();
        return jsonSchema(response.path("content"));
    }

    /** The schema of the application/json media type, or of the only media type. */
    private static JsonNode jsonSchema(JsonNode content) {
        JsonNode media = content.path("application/json");
        if (media.isMissingNode() && content.size() == 1) {
            media = content.elements().next();
        }
        assertThat(media.path("schema").isObject()).as("JSON schema in " + content).isTrue();
        return media.path("schema");
    }

    private static JsonNode resolve(JsonNode node) {
        int depth = 0;
        while (node != null && node.has("$ref")) {
            String ref = node.get("$ref").asText();
            assertThat(ref).as("local reference").startsWith("#/");
            node = spec.at(ref.substring(1));
            assertThat(node.isMissingNode()).as("target of " + ref).isFalse();
            assertThat(++depth).as("reference chain of " + ref).isLessThan(20);
        }
        return unwrapNullable(node);
    }

    /** An OpenAPI 3.1 nullable wrapper, oneOf or anyOf of one schema and {type: 'null'}, is that schema. */
    private static JsonNode unwrapNullable(JsonNode node) {
        for (String composition : List.of("oneOf", "anyOf")) {
            JsonNode parts = node.path(composition);
            if (parts.isArray() && parts.size() == 2) {
                for (int i = 0; i < 2; i++) {
                    if ("null".equals(parts.get(1 - i).path("type").asText()) && !parts.get(i).path("type").asText().equals("null")) {
                        return resolve(parts.get(i));
                    }
                }
            }
        }
        return node;
    }

    /** The properties of a schema, merged over allOf, with each property schema resolved. */
    private static Map<String, JsonNode> properties(JsonNode schema) {
        Map<String, JsonNode> result = new LinkedHashMap<>();
        JsonNode resolved = resolve(schema);
        resolved.path("allOf").forEach(part -> result.putAll(properties(part)));
        resolved.path("properties").properties().forEach(e -> result.put(e.getKey(), resolve(e.getValue())));
        return result;
    }

    /** The types of a schema: OpenAPI 3.1 allows a list, such as [string, "null"]. */
    private static Set<String> types(JsonNode schema) {
        JsonNode resolved = resolve(schema);
        Set<String> result = new HashSet<>();
        JsonNode type = resolved.path("type");
        if (type.isArray()) {
            type.forEach(t -> result.add(t.asText()));
        } else if (type.isTextual()) {
            result.add(type.asText());
        }
        resolved.path("allOf").forEach(part -> result.addAll(types(part)));
        if (result.isEmpty() && resolved.path("const").isTextual()) {
            result.add("string");
        }
        return result;
    }

    private static List<String> enumOf(JsonNode schema) {
        JsonNode resolved = resolve(schema);
        List<String> result = new ArrayList<>();
        resolved.path("enum").forEach(v -> {
            if (!v.isNull()) {
                result.add(v.asText());
            }
        });
        if (result.isEmpty()) {
            resolved.path("allOf").forEach(part -> result.addAll(enumOf(part)));
        }
        return result;
    }

    private static void assertReferencesResolve(JsonNode node) {
        if (node.isObject()) {
            if (node.has("$ref")) {
                resolve(node);
            }
            node.forEach(QueueApiSpecTest::assertReferencesResolve);
        } else if (node.isArray()) {
            node.forEach(QueueApiSpecTest::assertReferencesResolve);
        }
    }

    private static String text(JsonNode node) {
        return normalize(node.asText());
    }

    /** Line breaks and runs of spaces depend on the YAML style, so the texts are compared without them. */
    private static String normalize(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

    private static List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }

}
