// SPDX-FileCopyrightText: Copyright ThingsBoard, Inc.
// SPDX-License-Identifier: BUSL-1.1
package org.thingsboard.server.openapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Checks docs/openapi/notification-target-api.yaml, the OpenAPI specification of three operations of
 * NotificationTargetController, against the code. The polymorphic NotificationTargetConfig and UsersFilter
 * must be described with a discriminator on the Jackson type property.
 */
class NotificationTargetApiSpecTest {

    private static final String SPEC = "docs/openapi/notification-target-api.yaml";
    private static final String SYSTEM_OR_TENANT = "Available for users with 'SYS_ADMIN' or 'TENANT_ADMIN' authority.";

    // The @JsonSubTypes names of NotificationTargetConfig and UsersFilter with the own properties of each subtype.
    private static final Map<String, List<String>> CONFIG_SUBTYPES = Map.of(
            "PLATFORM_USERS", List.of("usersFilter"),
            "SLACK", List.of("conversationType", "conversation"),
            "MICROSOFT_TEAMS", List.of("webhookUrl", "channelName", "useOldApi"));
    private static final Map<String, List<String>> USERS_FILTER_SUBTYPES = Map.of(
            "USER_LIST", List.of("usersIds"),
            "USER_GROUP_LIST", List.of("groupsIds"),
            "CUSTOMER_USERS", List.of("customerId"),
            "USER_ROLE", List.of("rolesIds"),
            "TENANT_ADMINISTRATORS", List.of("tenantsIds", "tenantProfilesIds"),
            "AFFECTED_TENANT_ADMINISTRATORS", List.of(),
            "SYSTEM_ADMINISTRATORS", List.of(),
            "ALL_USERS", List.of(),
            "ORIGINATOR_ENTITY_OWNER_USERS", List.of(),
            "AFFECTED_USER", List.of());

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
    void coversExactlyTheRequestedOperations() {
        assertThat(operations()).containsExactlyInAnyOrder(
                "POST /api/notification/target",
                "GET /api/notification/target/{}",
                "GET /api/notification/targets");
    }

    @Test
    void allReferencesResolve() {
        assertReferencesResolve(spec);
    }

    @Test
    void summariesAndDescriptionsComeFromTheApiOperationAnnotations() {
        assertThat(operation("POST", "/api/notification/target").path("summary").asText())
                .isEqualTo("Save notification target (saveNotificationTarget)");
        assertThat(operation("GET", "/api/notification/target/{}").path("summary").asText())
                .isEqualTo("Get notification target by id (getNotificationTargetById)");
        assertThat(operation("GET", "/api/notification/targets").path("summary").asText())
                .isEqualTo("Get notification targets (getNotificationTargets)");

        assertThat(text(operation("POST", "/api/notification/target").path("description"))).isEqualTo(normalize(
                "Creates or updates notification target.\n\n" +
                "Available `configuration` types are `PLATFORM_USERS` and `SLACK`.\n" +
                "For `PLATFORM_USERS` the `usersFilter` must be specified. " +
                "For tenant, there are following users filter types available: " +
                "`USER_LIST`, `CUSTOMER_USERS`, `USER_GROUP_LIST`, `TENANT_ADMINISTRATORS`, `USER_ROLE`, `ALL_USERS`, " +
                "`ORIGINATOR_ENTITY_OWNER_USERS`, `AFFECTED_USER`.\n" +
                "For sysadmin: `TENANT_ADMINISTRATORS`, `AFFECTED_TENANT_ADMINISTRATORS`, " +
                "`SYSTEM_ADMINISTRATORS`, `ALL_USERS`.\n\n" +
                "Here is an example of tenant-level notification target to send notification to customer's users:\n" +
                "```json\n" +
                "{\n" +
                "  \"name\": \"Users of Customer A\",\n" +
                "  \"configuration\": {\n" +
                "    \"type\": \"PLATFORM_USERS\",\n" +
                "    \"usersFilter\": {\n" +
                "      \"type\": \"CUSTOMER_USERS\",\n" +
                "      \"customerId\": \"32499a20-d785-11ed-a06c-21dd57dd88ca\"\n" +
                "    },\n" +
                "    \"description\": \"Users of Customer A\"\n" +
                "  }\n" +
                "}" +
                "\n```" +
                "\n\n" + SYSTEM_OR_TENANT));
        assertThat(text(operation("GET", "/api/notification/target/{}").path("description"))).isEqualTo(normalize(
                "Fetches notification target by id.\n\n" + SYSTEM_OR_TENANT));
        assertThat(text(operation("GET", "/api/notification/targets").path("description"))).isEqualTo(normalize(
                "Returns the page of notification targets owned by sysadmin or tenant.\n\n" +
                "You can specify parameters to filter the results. " +
                "The result is wrapped with PageData object that allows you to iterate over result set using pagination. " +
                "See response schema for more details. \n\n" + SYSTEM_OR_TENANT));
    }

    @Test
    void saveTakesAndReturnsANotificationTarget() {
        JsonNode op = operation("POST", "/api/notification/target");
        // The authenticated user is injected by Spring Security, it is not a request parameter.
        assertThat(parameters(op)).isEmpty();
        JsonNode body = resolve(op.path("requestBody"));
        assertThat(body.path("required").asBoolean()).isTrue();
        assertNotificationTargetSchema(jsonSchema(body.path("content")));
        assertNotificationTargetSchema(responseSchema(op, "200"));
    }

    @Test
    void getByIdTakesTheTargetUuid() {
        JsonNode op = operation("GET", "/api/notification/target/{}");
        assertThat(parameters(op)).hasSize(1);
        JsonNode id = pathParameter(op);
        assertThat(id.path("required").asBoolean()).isTrue();
        assertThat(types(id.path("schema"))).contains("string");
        assertNotificationTargetSchema(responseSchema(op, "200"));
    }

    @Test
    void getTargetsHasThePageParametersAndReturnsAPage() {
        JsonNode op = operation("GET", "/api/notification/targets");
        assertThat(parameterNames(op)).containsExactlyInAnyOrder("pageSize", "page", "textSearch", "sortProperty", "sortOrder");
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
        // The typo 'filed' is in the source; the specification keeps the text of the code.
        assertThat(text(parameter(op, "textSearch", "query").path("description")))
                .isEqualTo("Case-insensitive 'substring' filed based on the target's name");
        assertThat(text(parameter(op, "sortProperty", "query").path("description"))).isEqualTo("Property of entity to sort by");
        assertThat(text(parameter(op, "sortOrder", "query").path("description"))).isEqualTo("Sort order. ASC (ASCENDING) or DESC (DESCENDING)");

        Map<String, JsonNode> page = properties(responseSchema(op, "200"));
        assertThat(page).containsKeys("data", "totalPages", "totalElements", "hasNext");
        assertThat(types(page.get("data"))).contains("array");
        assertNotificationTargetSchema(resolve(page.get("data")).path("items"));
    }

    @Test
    void targetConfigurationIsPolymorphicOnType() {
        JsonNode configuration = properties(notificationTarget()).get("configuration");
        Map<String, JsonNode> subtypes = assertPolymorphic(configuration, CONFIG_SUBTYPES);
        assertThat(properties(subtypes.get("PLATFORM_USERS"))).containsKey("description");
        assertThat(properties(subtypes.get("SLACK"))).containsKey("description");
        assertThat(properties(subtypes.get("MICROSOFT_TEAMS"))).containsKey("description");
        assertThat(types(properties(subtypes.get("MICROSOFT_TEAMS")).get("webhookUrl"))).contains("string");
        assertThat(types(properties(subtypes.get("MICROSOFT_TEAMS")).get("useOldApi"))).contains("boolean");
        assertThat(enumOf(properties(subtypes.get("SLACK")).get("conversationType")))
                .containsExactlyInAnyOrder("DIRECT", "PUBLIC_CHANNEL", "PRIVATE_CHANNEL");
        assertThat(properties(properties(subtypes.get("SLACK")).get("conversation"))).containsKeys("type", "id", "name");
    }

    @Test
    void usersFilterOfPlatformUsersIsPolymorphicOnType() {
        JsonNode configuration = properties(notificationTarget()).get("configuration");
        JsonNode platformUsers = assertPolymorphic(configuration, CONFIG_SUBTYPES).get("PLATFORM_USERS");
        Map<String, JsonNode> filters = assertPolymorphic(properties(platformUsers).get("usersFilter"), USERS_FILTER_SUBTYPES);
        assertThat(types(properties(filters.get("CUSTOMER_USERS")).get("customerId"))).contains("string");
        for (String key : List.of("USER_LIST", "USER_GROUP_LIST", "USER_ROLE")) {
            JsonNode ids = properties(filters.get(key)).get(USERS_FILTER_SUBTYPES.get(key).get(0));
            assertThat(types(ids)).as(key).contains("array");
            assertThat(types(resolve(ids).path("items"))).as(key).contains("string");
        }
    }

    private static JsonNode notificationTarget() {
        return responseSchema(operation("GET", "/api/notification/target/{}"), "200");
    }

    private static void assertNotificationTargetSchema(JsonNode schema) {
        Map<String, JsonNode> props = properties(schema);
        assertThat(props).containsKeys("id", "createdTime", "tenantId", "name", "configuration", "externalId");
        // @JsonIgnore getters: HasEntityType.getEntityType() and IdBased.getUuidId()
        assertThat(props).doesNotContainKeys("entityType", "uuidId");
        assertThat(types(props.get("name"))).contains("string");
        assertThat(types(props.get("createdTime"))).contains("integer");
        assertThat(properties(props.get("id"))).containsKey("id");
        assertThat(properties(props.get("tenantId"))).containsKey("id");
    }

    /**
     * Checks a polymorphic schema: a discriminator on 'type' with exactly the Jackson subtype names, a oneOf
     * (or anyOf) with the same subtypes, and in each subtype its own properties and 'type' as a required string.
     * Returns the subtype schemas by name.
     */
    private static Map<String, JsonNode> assertPolymorphic(JsonNode schema, Map<String, List<String>> expected) {
        JsonNode base = resolve(schema);
        JsonNode discriminator = base.path("discriminator");
        assertThat(discriminator.isObject()).as("discriminator of " + base).isTrue();
        assertThat(discriminator.path("propertyName").asText()).isEqualTo("type");

        Map<String, JsonNode> subtypes = new LinkedHashMap<>();
        discriminator.path("mapping").properties().forEach(e -> {
            String target = e.getValue().asText();
            String pointer = target.startsWith("#") ? target : "#/components/schemas/" + target;
            subtypes.put(e.getKey(), resolve(JsonNodeFactory.instance.objectNode().put("$ref", pointer)));
        });
        assertThat(subtypes.keySet()).containsExactlyInAnyOrderElementsOf(expected.keySet());

        JsonNode alternatives = base.has("oneOf") ? base.path("oneOf") : base.path("anyOf");
        assertThat(alternatives.isArray()).as("oneOf of " + base).isTrue();
        Map<JsonNode, Boolean> listed = new IdentityHashMap<>();
        alternatives.forEach(a -> listed.put(resolve(a), true));
        Map<JsonNode, Boolean> mapped = new IdentityHashMap<>();
        subtypes.values().forEach(s -> mapped.put(s, true));
        assertThat(listed.keySet()).as("oneOf lists the mapped subtypes").hasSameSizeAs(mapped.keySet());
        mapped.keySet().forEach(s -> assertThat(listed).as("oneOf lists " + s).containsKey(s));

        expected.forEach((name, own) -> {
            JsonNode subtype = subtypes.get(name);
            Map<String, JsonNode> props = properties(subtype);
            own.forEach(property -> assertThat(props).as(name).containsKey(property));
            assertThat(props).as(name).containsKey("type");
            assertThat(types(props.get("type"))).as(name + ".type").contains("string");
            assertThat(required(subtype)).as(name + " requires type").contains("type");
        });
        return subtypes;
    }

    /** The required properties of a schema, merged over allOf. */
    private static Set<String> required(JsonNode schema) {
        JsonNode resolved = resolve(schema);
        Set<String> result = new HashSet<>();
        resolved.path("required").forEach(r -> result.add(r.asText()));
        resolved.path("allOf").forEach(part -> result.addAll(required(part)));
        return result;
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
            node.forEach(NotificationTargetApiSpecTest::assertReferencesResolve);
        } else if (node.isArray()) {
            node.forEach(NotificationTargetApiSpecTest::assertReferencesResolve);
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
