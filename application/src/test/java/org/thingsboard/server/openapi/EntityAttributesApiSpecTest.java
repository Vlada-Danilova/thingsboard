// SPDX-FileCopyrightText: Copyright ThingsBoard, Inc.
// SPDX-License-Identifier: BUSL-1.1
package org.thingsboard.server.openapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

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
 * Checks docs/openapi/entity-attributes-api.yaml, the OpenAPI specification of the entity attribute endpoints of
 * TelemetryController, against the code.
 */
class EntityAttributesApiSpecTest {

    private static final String SPEC = "docs/openapi/entity-attributes-api.yaml";

    private static final String GET_ATTRIBUTES = "/api/plugins/telemetry/{}/{}/values/attributes/{}";
    private static final String SAVE_ATTRIBUTES = "/api/plugins/telemetry/{}/{}/attributes/{}";
    private static final String DELETE_ATTRIBUTES = "/api/plugins/telemetry/{}/{}/{}";

    private static final String TENANT_OR_CUSTOMER = "\n\nAvailable for users with 'TENANT_ADMIN' or 'CUSTOMER_USER' authority.";
    private static final String INVALID_ENTITY = "Referencing a non-existing entity Id or invalid entity type will cause an error. ";
    private static final String ATTRIBUTE_DATA_EXAMPLE = "[\n  {\"key\": \"stringAttributeKey\", \"value\": \"value\", \"lastUpdateTs\": 1609459200000},\n  {\"key\": \"booleanAttributeKey\", \"value\": false, \"lastUpdateTs\": 1609459200001},\n  {\"key\": \"doubleAttributeKey\", \"value\": 42.2, \"lastUpdateTs\": 1609459200002},\n  {\"key\": \"longKeyExample\", \"value\": 73, \"lastUpdateTs\": 1609459200003},\n  {\"key\": \"jsonKeyExample\",\n    \"value\": {\n      \"someNumber\": 42,\n      \"someArray\": [1,2,3],\n      \"someNestedObject\": {\"key\": \"value\"}\n    },\n    \"lastUpdateTs\": 1609459200004\n  }\n]";
    private static final String KEYS_DESCRIPTION = "A string value representing the comma-separated list of attributes keys. For example, 'active,inactivityAlarmTime'. If attribute keys contain comma, duplicate 'key' parameter for each key, for example '?key=my,key&key=my,second,key";
    private static final String KEY_DESCRIPTION = "Repeatable key query parameter (alternative to comma-separated 'keys')";
    private static final List<String> ALL_SCOPES = List.of("SERVER_SCOPE", "SHARED_SCOPE", "CLIENT_SCOPE");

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
    void coversExactlyTheThreeAttributeOperations() {
        assertThat(operations()).containsExactlyInAnyOrder(
                "GET " + GET_ATTRIBUTES,
                "POST " + SAVE_ATTRIBUTES,
                "DELETE " + DELETE_ATTRIBUTES);
    }

    @Test
    void allReferencesResolve() {
        assertReferencesResolve(spec);
    }

    @Test
    void infoIsTheOneThatTheApplicationPublishes() {
        // SwaggerConfiguration.thingsboardApi() with the swagger.* defaults of thingsboard.yml; swagger.version is empty,
        // so the version is app.version (the project version 4.4.1-SNAPSHOT) without the -SNAPSHOT suffix.
        JsonNode info = spec.path("info");
        assertThat(text(info.path("title"))).isEqualTo("ThingsBoard REST API");
        assertThat(text(info.path("description"))).isEqualTo("ThingsBoard IoT platform REST API documentation.");
        assertThat(text(info.path("version"))).isEqualTo("4.4.1");
        assertThat(text(info.path("contact").path("name"))).isEqualTo("ThingsBoard, Inc.");
        assertThat(text(info.path("contact").path("url"))).isEqualTo("https://thingsboard.io");
        assertThat(text(info.path("contact").path("email"))).isEqualTo("info@thingsboard.io");
        assertThat(text(info.path("license").path("name"))).isEqualTo("Apache License Version 2.0");
        assertThat(text(info.path("license").path("url"))).isEqualTo("https://github.com/thingsboard/thingsboard/blob/master/LICENSE");
    }

    @Test
    void summariesAndDescriptionsComeFromTheApiOperationAnnotations() {
        assertThat(operation("GET", GET_ATTRIBUTES).path("summary").asText()).isEqualTo("Get attributes by scope (getAttributesByScope)");
        assertThat(operation("POST", SAVE_ATTRIBUTES).path("summary").asText()).isEqualTo("Save entity attributes (saveEntityAttributesV2)");
        assertThat(operation("DELETE", DELETE_ATTRIBUTES).path("summary").asText()).isEqualTo("Delete entity attributes (deleteEntityAttributes)");

        assertThat(text(operation("GET", GET_ATTRIBUTES).path("description"))).isEqualTo(normalize(
                "Returns all attributes of a specified scope that belong to specified entity." +
                " List of possible attribute scopes depends on the entity type: \n\n * SERVER_SCOPE - supported for all entity types;\n * SHARED_SCOPE - supported for devices;\n * CLIENT_SCOPE - supported for devices. \n\n" +
                "Use optional 'keys' parameter to return specific attributes." +
                "\n Example of the result: \n\n```json\n" + ATTRIBUTE_DATA_EXAMPLE + "\n```" +
                "\n\n " + INVALID_ENTITY + TENANT_OR_CUSTOMER));
        assertThat(text(operation("POST", SAVE_ATTRIBUTES).path("description"))).isEqualTo(normalize(
                "Creates or updates the entity attributes based on Entity Id and the specified attribute scope. " +
                " List of possible attribute scopes depends on the entity type: \n\n * SERVER_SCOPE - supported for all entity types;\n * SHARED_SCOPE - supported for devices.\n\n" +
                "The request payload is a JSON object with key-value format of attributes to create or update. For example:\n\n```json\n{\n \"stringKey\":\"value1\", \n \"booleanKey\":true, \n \"doubleKey\":42.0, \n \"longKey\":73, \n \"jsonKey\": {\n    \"someNumber\": 42,\n    \"someArray\": [1,2,3],\n    \"someNestedObject\": {\"key\": \"value\"}\n }\n}\n```\n" +
                INVALID_ENTITY + TENANT_OR_CUSTOMER));
        assertThat(text(operation("DELETE", DELETE_ATTRIBUTES).path("description"))).isEqualTo(normalize(
                "Delete entity attributes using provided Entity Id, scope and a list of keys. " +
                "This operation is idempotent: keys that do not exist are silently ignored and the response is still 200 OK. " +
                INVALID_ENTITY + TENANT_OR_CUSTOMER));
    }

    @Test
    void getAttributesByScopeHasTheEntityScopeAndKeyParameters() {
        JsonNode op = operation("GET", GET_ATTRIBUTES);
        assertThat(parameterNames(op)).containsExactlyInAnyOrder("entityType", "entityId", "scope", "keys", "key");
        assertEntityParameters(op);
        assertScope(op, ALL_SCOPES);
        assertKeyParameters(op);
    }

    @Test
    void saveEntityAttributesAcceptsOnlyTheServerAndSharedScopes() {
        JsonNode op = operation("POST", SAVE_ATTRIBUTES);
        assertThat(parameterNames(op)).containsExactlyInAnyOrder("entityType", "entityId", "scope");
        assertEntityParameters(op);
        assertScope(op, List.of("SERVER_SCOPE", "SHARED_SCOPE"));
    }

    @Test
    void deleteEntityAttributesHasTheEntityScopeAndKeyParameters() {
        JsonNode op = operation("DELETE", DELETE_ATTRIBUTES);
        assertThat(parameterNames(op)).containsExactlyInAnyOrder("entityType", "entityId", "scope", "keys", "key");
        assertEntityParameters(op);
        assertScope(op, ALL_SCOPES);
        assertKeyParameters(op);
    }

    @Test
    void saveEntityAttributesTakesTheJsonObjectAsAPlainTextBody() {
        JsonNode body = resolve(operation("POST", SAVE_ATTRIBUTES).path("requestBody"));
        assertThat(body.path("required").asBoolean()).isTrue();
        assertThat(text(body.path("description")))
                .isEqualTo("A string value representing the json object. For example, '{\"key\":\"value\"}'. See API call description for more details.");
        // The @RequestBody annotation of the handler declares the content as text/plain with a string schema.
        JsonNode media = body.path("content").path("text/plain");
        assertThat(media.isObject()).as("text/plain request body").isTrue();
        assertThat(types(media.path("schema"))).contains("string");
    }

    @Test
    void getAttributesByScopeReturnsAListOfAttributeData() {
        JsonNode op = operation("GET", GET_ATTRIBUTES);
        JsonNode list = resolve(responseSchema(op, "200"));
        assertThat(types(list)).contains("array");
        Map<String, JsonNode> item = properties(list.path("items"));
        assertThat(item).containsOnlyKeys("lastUpdateTs", "key", "value");
        assertThat(types(item.get("lastUpdateTs"))).contains("integer");
        assertThat(types(item.get("key"))).contains("string");
        // A failed read ends in AccessValidator.handleError(e, response, HttpStatus.INTERNAL_SERVER_ERROR).
        assertThat(op.path("responses").has("500")).as("500 of getAttributesByScope").isTrue();
    }

    @Test
    void saveEntityAttributesDocumentsTheResponsesOfItsAnnotation() {
        JsonNode op = operation("POST", SAVE_ATTRIBUTES);
        assertResponse(op, "200", "Attribute from the request was created or updated. " +
                "Platform creates an audit log event about entity attributes updates with action type 'ATTRIBUTES_UPDATED', " +
                "and also sends event msg to the rule engine with msg type 'ATTRIBUTES_UPDATED'.");
        assertThat(hasNoBody(op, "200")).as("the 200 response has no body").isTrue();
        assertResponse(op, "400", "Invalid structure of the request or invalid attributes scope provided.");
        assertResponse(op, "401", "User is not authorized to save entity attributes for selected entity. " +
                "Most likely, User belongs to different Customer or Tenant.");
        assertResponse(op, "500", "The exception was thrown during processing the request. " +
                "Platform creates an audit log event about entity attributes updates with action type 'ATTRIBUTES_UPDATED' that includes an error stacktrace.");
    }

    @Test
    void deleteEntityAttributesDocumentsTheResponsesOfItsAnnotation() {
        JsonNode op = operation("DELETE", DELETE_ATTRIBUTES);
        assertResponse(op, "200", "Entity attributes were removed for the selected keys in the request (keys that did not exist are silently ignored). " +
                "Platform creates an audit log event about entity attributes removal with action type 'ATTRIBUTES_DELETED'.");
        assertThat(hasNoBody(op, "200")).as("the 200 response has no body").isTrue();
        assertResponse(op, "400", "Platform returns a bad request in case if keys or scope are not specified.");
        assertResponse(op, "401", "User is not authorized to delete entity attributes for selected entity. " +
                "Most likely, User belongs to different Customer or Tenant.");
        assertResponse(op, "500", "The exception was thrown during processing the request. " +
                "Platform creates an audit log event about entity attributes removal with action type 'ATTRIBUTES_DELETED' that includes an error stacktrace.");
    }

    private static void assertEntityParameters(JsonNode op) {
        JsonNode entityType = parameter(op, "entityType", "path");
        assertThat(entityType.path("required").asBoolean()).isTrue();
        assertThat(text(entityType.path("description"))).isEqualTo("A string value representing the entity type. For example, 'DEVICE'");
        assertThat(resolve(entityType.path("schema")).path("default").asText()).isEqualTo("DEVICE");

        JsonNode entityId = parameter(op, "entityId", "path");
        assertThat(entityId.path("required").asBoolean()).isTrue();
        assertThat(text(entityId.path("description")))
                .isEqualTo("A string value representing the entity id. For example, '784f394c-42b6-435a-983c-b7beff2784f9'");
    }

    private static void assertScope(JsonNode op, List<String> scopes) {
        JsonNode scope = parameter(op, "scope", "path");
        assertThat(scope.path("required").asBoolean()).isTrue();
        assertThat(text(scope.path("description"))).isEqualTo("A string value representing the attributes scope. For example, 'SERVER_SCOPE'.");
        assertThat(enumOf(scope.path("schema"))).containsExactlyInAnyOrderElementsOf(scopes);
    }

    private static void assertKeyParameters(JsonNode op) {
        JsonNode keys = parameter(op, "keys", "query");
        assertThat(keys.path("required").asBoolean(false)).as("keys is optional").isFalse();
        assertThat(types(keys.path("schema"))).contains("string");
        assertThat(text(keys.path("description"))).isEqualTo(normalize(KEYS_DESCRIPTION));

        JsonNode key = parameter(op, "key", "query");
        assertThat(key.path("required").asBoolean(false)).as("key is optional").isFalse();
        assertThat(types(key.path("schema"))).contains("array");
        assertThat(types(resolve(key.path("schema")).path("items"))).contains("string");
        assertThat(text(key.path("description"))).isEqualTo(KEY_DESCRIPTION);
    }

    private static void assertResponse(JsonNode op, String status, String description) {
        JsonNode response = resolve(op.path("responses").path(status));
        assertThat(response.isObject()).as(status + " response of " + op.path("operationId").asText()).isTrue();
        assertThat(text(response.path("description"))).as(status + " description").isEqualTo(normalize(description));
    }

    private static boolean hasNoBody(JsonNode op, String status) {
        JsonNode content = resolve(op.path("responses").path(status)).path("content");
        return content.isMissingNode() || content.isEmpty();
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
            node.forEach(EntityAttributesApiSpecTest::assertReferencesResolve);
        } else if (node.isArray()) {
            node.forEach(EntityAttributesApiSpecTest::assertReferencesResolve);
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
