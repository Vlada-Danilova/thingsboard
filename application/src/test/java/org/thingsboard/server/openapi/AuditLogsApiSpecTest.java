// SPDX-FileCopyrightText: Copyright ThingsBoard, Inc.
// SPDX-License-Identifier: BUSL-1.1
package org.thingsboard.server.openapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.thingsboard.server.common.data.audit.ActionStatus;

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Checks docs/openapi/audit-logs-api.yaml, the OpenAPI specification of the /api/audit/logs endpoints, against the code.
 */
class AuditLogsApiSpecTest {

    private static final String SPEC = "docs/openapi/audit-logs-api.yaml";
    private static final String PAGE_DATA = "You can specify parameters to filter the results. " +
            "The result is wrapped with PageData object that allows you to iterate over result set using pagination. " +
            "See response schema for more details. ";
    private static final String TENANT_OR_CUSTOMER = "Available for users with 'TENANT_ADMIN' or 'CUSTOMER_USER' authority.";
    private static final String SYSTEM_OR_TENANT_OR_CUSTOMER = "Available for users with 'SYS_ADMIN' or 'TENANT_ADMIN' or 'CUSTOMER_USER' authority.";
    private static final String RBAC_CHECK = " Security check is performed to verify that the user has 'READ' permission for the audit logs.";

    private static final String ALL = "/api/audit/logs";
    private static final String BY_CUSTOMER = "/api/audit/logs/customer/{}";
    private static final String BY_USER = "/api/audit/logs/user/{}";
    private static final String BY_ENTITY = "/api/audit/logs/entity/{}/{}";
    private static final List<String> PATHS = List.of(ALL, BY_CUSTOMER, BY_USER, BY_ENTITY);

    private static final List<String> FILTER_PARAMETERS = List.of("pageSize", "page", "textSearch", "sortProperty", "sortOrder",
            "startTime", "endTime", "actionTypes");

    // ActionType does not compile without lombok and TbMsgType, so its constants are listed here in source order.
    private static final List<String> ACTION_TYPES = List.of("ADDED", "DELETED", "UPDATED", "ATTRIBUTES_UPDATED", "ATTRIBUTES_DELETED",
            "TIMESERIES_UPDATED", "TIMESERIES_DELETED", "RPC_CALL", "CREDENTIALS_UPDATED", "ASSIGNED_TO_CUSTOMER", "UNASSIGNED_FROM_CUSTOMER",
            "CHANGE_OWNER", "ACTIVATED", "SUSPENDED", "CREDENTIALS_READ", "ATTRIBUTES_READ", "RELATION_ADD_OR_UPDATE", "RELATION_DELETED",
            "RELATIONS_DELETED", "ALARM_ACK", "ALARM_CLEAR", "ALARM_DELETE", "ALARM_ASSIGNED", "ALARM_UNASSIGNED", "ADDED_TO_ENTITY_GROUP",
            "REMOVED_FROM_ENTITY_GROUP", "REST_API_RULE_ENGINE_CALL", "MADE_PUBLIC", "MADE_PRIVATE", "LOGIN", "LOGOUT", "LOCKOUT",
            "ASSIGNED_FROM_TENANT", "ASSIGNED_TO_TENANT", "PROVISION_SUCCESS", "PROVISION_FAILURE", "ASSIGNED_TO_EDGE", "UNASSIGNED_FROM_EDGE",
            "ADDED_COMMENT", "UPDATED_COMMENT", "DELETED_COMMENT", "SMS_SENT", "NON_PRODUCTION_CONFIRMED", "COMMUNITY_GRANT_OFFLINE_CHECKER_RUN",
            "COMMUNITY_GRANT_REQUEST_ACCESS", "COMMUNITY_GRANT_ENROLLMENT");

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
    void coversExactlyTheAuditLogOperations() {
        assertThat(operations()).containsExactlyInAnyOrder(
                "GET " + ALL,
                "GET " + BY_CUSTOMER,
                "GET " + BY_USER,
                "GET " + BY_ENTITY);
    }

    @Test
    void allReferencesResolve() {
        assertReferencesResolve(spec);
    }

    @Test
    void summariesAndDescriptionsComeFromTheApiOperationAnnotations() {
        assertThat(operation("GET", ALL).path("summary").asText()).isEqualTo("Get all audit logs (getAuditLogs)");
        assertThat(operation("GET", BY_CUSTOMER).path("summary").asText()).isEqualTo("Get audit logs by customer id (getAuditLogsByCustomerId)");
        assertThat(operation("GET", BY_USER).path("summary").asText()).isEqualTo("Get audit logs by user id (getAuditLogsByUserId)");
        assertThat(operation("GET", BY_ENTITY).path("summary").asText()).isEqualTo("Get audit logs by entity id (getAuditLogsByEntityId)");

        assertThat(text(operation("GET", ALL).path("description"))).isEqualTo(normalize(
                "Returns a page of audit logs related to all entities in the scope of the current user's Tenant. " +
                PAGE_DATA + SYSTEM_OR_TENANT_OR_CUSTOMER + RBAC_CHECK));
        assertThat(text(operation("GET", BY_CUSTOMER).path("description"))).isEqualTo(normalize(
                "Returns a page of audit logs related to the targeted customer entities (devices, assets, etc.), " +
                "and users actions (login, logout, etc.) that belong to this customer. " +
                PAGE_DATA + TENANT_OR_CUSTOMER + RBAC_CHECK));
        assertThat(text(operation("GET", BY_USER).path("description"))).isEqualTo(normalize(
                "Returns a page of audit logs related to the actions of targeted user. " +
                "For example, RPC call to a particular device, or alarm acknowledgment for a specific device, etc. " +
                PAGE_DATA + TENANT_OR_CUSTOMER + RBAC_CHECK));
        assertThat(text(operation("GET", BY_ENTITY).path("description"))).isEqualTo(normalize(
                "Returns a page of audit logs related to the actions on the targeted entity. " +
                "Basically, this API call is used to get the full lifecycle of some specific entity. " +
                "For example to see when a device was created, updated, assigned to some customer, or even deleted from the system. " +
                PAGE_DATA + SYSTEM_OR_TENANT_OR_CUSTOMER + RBAC_CHECK));
    }

    @Test
    void pathParametersMatchTheHandlers() {
        assertThat(pathParameters(operation("GET", ALL))).isEmpty();

        List<JsonNode> customer = pathParameters(operation("GET", BY_CUSTOMER));
        assertThat(customer).hasSize(1);
        assertThat(text(customer.get(0).path("description")))
                .isEqualTo("A string value representing the customer id. For example, '784f394c-42b6-435a-983c-b7beff2784f9'");

        List<JsonNode> user = pathParameters(operation("GET", BY_USER));
        assertThat(user).hasSize(1);
        assertThat(text(user.get(0).path("description")))
                .isEqualTo("A string value representing the user id. For example, '784f394c-42b6-435a-983c-b7beff2784f9'");

        // The path variables are matched by their position in the path: /api/audit/logs/entity/{entityType}/{entityId}.
        List<JsonNode> entity = pathParameters(operation("GET", BY_ENTITY));
        assertThat(entity).hasSize(2);
        JsonNode entityOp = operation("GET", BY_ENTITY);
        List<String> variables = pathVariables(BY_ENTITY);
        JsonNode entityType = parameter(entityOp, variables.get(0), "path");
        JsonNode entityId = parameter(entityOp, variables.get(1), "path");
        assertThat(text(entityType.path("description"))).isEqualTo("A string value representing the entity type. For example, 'DEVICE'");
        assertThat(resolve(entityType.path("schema")).path("default").asText()).isEqualTo("DEVICE");
        assertThat(text(entityId.path("description")))
                .isEqualTo("A string value representing the entity id. For example, '784f394c-42b6-435a-983c-b7beff2784f9'");

        for (String path : PATHS) {
            pathParameters(operation("GET", path)).forEach(p ->
                    assertThat(p.path("required").asBoolean()).as("path parameter " + p.path("name").asText() + " of " + path).isTrue());
        }
    }

    @Test
    void everyOperationHasThePageTimeAndActionTypeFilters() {
        for (String path : PATHS) {
            JsonNode op = operation("GET", path);
            Set<String> queryNames = new HashSet<>();
            parameters(op).stream().filter(p -> "query".equals(p.path("in").asText())).forEach(p -> queryNames.add(p.path("name").asText()));
            assertThat(queryNames).as("query parameters of " + path).containsExactlyInAnyOrderElementsOf(FILTER_PARAMETERS);

            // @RequestParam int pageSize / page: Spring requires them even where @Parameter does not say so.
            for (String name : List.of("pageSize", "page")) {
                JsonNode p = parameter(op, name, "query");
                assertThat(p.path("required").asBoolean()).as(name + " of " + path + " is required").isTrue();
                assertThat(types(p.path("schema"))).as(name + " of " + path).contains("integer");
            }
            for (String name : List.of("textSearch", "sortProperty", "sortOrder", "startTime", "endTime", "actionTypes")) {
                assertThat(parameter(op, name, "query").path("required").asBoolean(false)).as(name + " of " + path + " is optional").isFalse();
            }
            for (String name : List.of("startTime", "endTime")) {
                assertThat(types(parameter(op, name, "query").path("schema"))).as(name + " of " + path).contains("integer");
            }
            assertThat(types(parameter(op, "actionTypes", "query").path("schema"))).as("actionTypes of " + path).contains("string");

            assertThat(enumOf(parameter(op, "sortProperty", "query").path("schema"))).as("sortProperty of " + path)
                    .containsExactlyInAnyOrder("createdTime", "entityType", "entityName", "userName", "actionType", "actionStatus");
            assertThat(enumOf(parameter(op, "sortOrder", "query").path("schema"))).as("sortOrder of " + path)
                    .containsExactlyInAnyOrder("ASC", "DESC");

            assertThat(text(parameter(op, "pageSize", "query").path("description"))).isEqualTo("Maximum amount of entities in a one page");
            assertThat(text(parameter(op, "page", "query").path("description"))).isEqualTo("Sequence number of page starting from 0");
            assertThat(text(parameter(op, "textSearch", "query").path("description"))).isEqualTo(
                    "The case insensitive 'substring' filter based on one of the next properties: entityType, entityName, userName, actionType, actionStatus.");
            assertThat(text(parameter(op, "sortProperty", "query").path("description"))).isEqualTo(normalize(
                    "Property of audit log to sort by. See the 'Model' tab of the Response Class for more details. " +
                    "Note: entityType sort property is not defined in the AuditLog class, however, it can be used to sort audit logs by types of entities that were logged."));
            assertThat(text(parameter(op, "sortOrder", "query").path("description"))).isEqualTo("Sort order. ASC (ASCENDING) or DESC (DESCENDING)");
            assertThat(text(parameter(op, "startTime", "query").path("description"))).isEqualTo(
                    "The start timestamp in milliseconds of the search time range over the AuditLog class field: 'createdTime'.");
            assertThat(text(parameter(op, "endTime", "query").path("description"))).isEqualTo(
                    "The end timestamp in milliseconds of the search time range over the AuditLog class field: 'createdTime'.");
            assertThat(text(parameter(op, "actionTypes", "query").path("description"))).isEqualTo(normalize(
                    "A String value representing comma-separated list of action types. " +
                    "This parameter is optional, but it can be used to filter results to fetch only audit logs of specific action types. " +
                    "For example, 'LOGIN', 'LOGOUT'. See the 'Model' tab of the Response Class for more details."));
        }
    }

    @Test
    void everyOperationReturnsAPageOfAuditLogs() {
        for (String path : PATHS) {
            JsonNode page = responseSchema(operation("GET", path), "200");
            Map<String, JsonNode> props = properties(page);
            assertThat(props).as("page of " + path).containsKeys("data", "totalPages", "totalElements", "hasNext");
            assertThat(types(props.get("data"))).contains("array");
            assertThat(types(props.get("totalPages"))).contains("integer");
            assertThat(types(props.get("totalElements"))).contains("integer");
            assertThat(types(props.get("hasNext"))).contains("boolean");
            assertAuditLogSchema(resolve(props.get("data")).path("items"));
        }
    }

    private static void assertAuditLogSchema(JsonNode schemaRef) {
        Map<String, JsonNode> props = properties(schemaRef);
        assertThat(props).containsKeys("id", "createdTime", "tenantId", "customerId", "entityId", "entityName", "userId", "userName",
                "actionType", "actionData", "actionStatus", "actionFailureDetails");
        // @JsonIgnore getter of IdBased
        assertThat(props).doesNotContainKeys("uuidId");
        assertThat(types(props.get("createdTime"))).contains("integer");
        assertThat(types(props.get("entityName"))).contains("string");
        assertThat(types(props.get("userName"))).contains("string");
        assertThat(types(props.get("actionFailureDetails"))).contains("string");
        for (String id : List.of("id", "tenantId", "customerId", "entityId", "userId")) {
            assertThat(properties(props.get(id))).as(id).containsKey("id");
        }
        assertThat(properties(props.get("entityId"))).containsKey("entityType");
        assertThat(enumOf(props.get("actionType"))).containsExactlyInAnyOrderElementsOf(ACTION_TYPES);
        assertThat(enumOf(props.get("actionStatus"))).containsExactlyInAnyOrderElementsOf(names(ActionStatus.values()));
    }

    /** The names of the path variables, in the order of the path as the specification writes it. */
    private static List<String> pathVariables(String path) {
        for (Map.Entry<String, JsonNode> entry : spec.path("paths").properties()) {
            String key = entry.getKey();
            if (normalizePath(key).equals(path)) {
                List<String> names = new ArrayList<>();
                Matcher m = Pattern.compile("\\{([^}]*)}").matcher(key);
                while (m.find()) {
                    names.add(m.group(1));
                }
                return names;
            }
        }
        return fail("No path " + path + " in the specification");
    }

    private static List<JsonNode> pathParameters(JsonNode op) {
        return parameters(op).stream().filter(p -> "path".equals(p.path("in").asText())).toList();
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
            node.forEach(AuditLogsApiSpecTest::assertReferencesResolve);
        } else if (node.isArray()) {
            node.forEach(AuditLogsApiSpecTest::assertReferencesResolve);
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
