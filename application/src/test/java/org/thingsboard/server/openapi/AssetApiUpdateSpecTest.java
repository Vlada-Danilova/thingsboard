// SPDX-FileCopyrightText: Copyright ThingsBoard, Inc.
// SPDX-License-Identifier: BUSL-1.1
package org.thingsboard.server.openapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Checks the update of docs/openapi/asset-api.yaml, the hand-maintained specification of AssetController:
 * the two customer operations are added from the code, getTenantAssets is fixed, and the rest of the file
 * is unchanged against its version before the update (test resource openapi/asset-api-before-update.yaml).
 */
class AssetApiUpdateSpecTest {

    private static final String SPEC = "docs/openapi/asset-api.yaml";
    private static final String BEFORE = "application/src/test/resources/openapi/asset-api-before-update.yaml";
    private static final String READ_CHECK = "Security check is performed to verify that the user has 'READ' permission for the entity (entities).";
    private static final String PAGE_DATA = "You can specify parameters to filter the results. " +
            "The result is wrapped with PageData object that allows you to iterate over result set using pagination. " +
            "See response schema for more details.";
    private static final String CUSTOMER_ASSETS = "/api/customer/{}/assets";
    private static final String CUSTOMER_ASSET_INFOS = "/api/customer/{}/assetInfos";

    private static JsonNode spec;
    private static JsonNode before;

    @BeforeAll
    static void loadSpecs() throws IOException {
        ObjectMapper yaml = new ObjectMapper(new YAMLFactory());
        spec = yaml.readTree(find(SPEC).toFile());
        before = yaml.readTree(find(BEFORE).toFile());
    }

    @Test
    void isOpenApi31() {
        assertThat(spec.path("openapi").asText()).startsWith("3.1");
    }

    @Test
    void coversTheExistingAndTheCustomerOperations() {
        assertThat(operations(spec)).containsExactlyInAnyOrder(
                "GET /api/asset/{}",
                "DELETE /api/asset/{}",
                "GET /api/asset/info/{}",
                "POST /api/asset",
                "GET /api/tenant/assets",
                "GET /api/asset/types",
                "GET " + CUSTOMER_ASSETS,
                "GET " + CUSTOMER_ASSET_INFOS);
    }

    @Test
    void allReferencesResolve() {
        assertReferencesResolve(spec);
    }

    @Test
    void keepsTheInfoServersSecurityAndTags() {
        for (String key : List.of("info", "servers", "security", "tags")) {
            assertThat(spec.path(key)).as(key).isEqualTo(before.path(key));
        }
        assertThat(inline(spec, spec.path("components").path("securitySchemes")))
                .isEqualTo(inline(before, before.path("components").path("securitySchemes")));
    }

    @Test
    void keepsTheOperationsThatWereNotToChange() {
        for (String op : List.of("GET /api/asset/{}", "DELETE /api/asset/{}", "GET /api/asset/info/{}", "POST /api/asset", "GET /api/asset/types")) {
            String[] parts = op.split(" ");
            assertThat(inline(spec, operation(spec, parts[0], parts[1])))
                    .as(op + " is unchanged, with its references followed")
                    .isEqualTo(inline(before, operation(before, parts[0], parts[1])));
        }
    }

    @Test
    void getTenantAssetsGetsTheTextSearchAndTheSortPropertiesOfTheCode() {
        JsonNode now = inline(spec, operation(spec, "GET", "/api/tenant/assets"));
        JsonNode was = inline(before, operation(before, "GET", "/api/tenant/assets"));
        assertThat(without(now, "parameters")).as("getTenantAssets apart from its parameters").isEqualTo(without(was, "parameters"));

        assertThat(parameterNames(now)).containsExactlyInAnyOrder("pageSize", "page", "type", "textSearch", "sortProperty", "sortOrder");
        for (String name : List.of("pageSize", "page", "type", "sortOrder")) {
            assertThat(parameter(now, name, "query")).as(name + " is unchanged").isEqualTo(parameter(was, name, "query"));
        }
        JsonNode textSearch = parameter(now, "textSearch", "query");
        assertThat(textSearch.path("required").asBoolean(false)).isFalse();
        assertThat(types(spec, textSearch.path("schema"))).contains("string");
        assertThat(text(textSearch.path("description"))).isEqualTo("The case insensitive 'substring' filter based on the asset name.");

        JsonNode sortProperty = parameter(now, "sortProperty", "query");
        JsonNode oldSortProperty = parameter(was, "sortProperty", "query");
        assertThat(without(sortProperty, "schema")).isEqualTo(without(oldSortProperty, "schema"));
        assertThat(enumOf(spec, sortProperty.path("schema"))).containsExactlyInAnyOrder("createdTime", "name", "type", "label", "customerTitle");
    }

    @Test
    void keepsTheSchemasOfTheFile() {
        before.path("components").path("schemas").properties().forEach(e ->
                assertThat(inline(spec, spec.path("components").path("schemas").path(e.getKey())))
                        .as("schema " + e.getKey())
                        .isEqualTo(inline(before, e.getValue())));
    }

    @Test
    void customerOperationsFollowTheConventionsOfTheFile() {
        JsonNode unauthorized = inline(before, before.at("/components/responses/Unauthorized"));
        JsonNode forbidden = inline(before, before.at("/components/responses/Forbidden"));
        for (String path : List.of(CUSTOMER_ASSETS, CUSTOMER_ASSET_INFOS)) {
            JsonNode op = operation(spec, "GET", path);
            assertThat(op.path("tags")).as(path + " tags").containsExactly(JsonNodeFactory.instance.textNode("Assets"));
            assertThat(op.path("x-tb-stability").asText()).as(path + " x-tb-stability").isEqualTo("beta");
            assertThat(inline(spec, op.path("responses").path("401"))).as(path + " 401").isEqualTo(unauthorized);
            assertThat(inline(spec, op.path("responses").path("403"))).as(path + " 403").isEqualTo(forbidden);
        }
    }

    @Test
    void customerOperationsTakeTheirTextsFromTheCode() {
        JsonNode assets = operation(spec, "GET", CUSTOMER_ASSETS);
        assertThat(assets.path("operationId").asText()).isEqualTo("getCustomerAssets");
        assertThat(assets.path("summary").asText()).isEqualTo("Get Customer Assets (getCustomerAssets)");
        assertThat(text(assets.path("description"))).isEqualTo(normalize(
                "Returns a page of assets objects owned by customer. " + PAGE_DATA + " " + READ_CHECK));

        JsonNode infos = operation(spec, "GET", CUSTOMER_ASSET_INFOS);
        assertThat(infos.path("operationId").asText()).isEqualTo("getCustomerAssetInfos");
        assertThat(infos.path("summary").asText()).isEqualTo("Get Customer Asset Infos (getCustomerAssetInfos)");
        assertThat(text(infos.path("description"))).isEqualTo(normalize(
                "Returns a page of asset info objects owned by the specified customer. " +
                "Asset Info is an extension of the default Asset object that contains information about the owner name. " +
                PAGE_DATA + " Available for users with 'TENANT_ADMIN' or 'CUSTOMER_USER' authority. " + READ_CHECK));
    }

    @Test
    void getCustomerAssetsHasTheCustomerAndPageParameters() {
        JsonNode op = operation(spec, "GET", CUSTOMER_ASSETS);
        assertThat(parameterNames(op)).containsExactlyInAnyOrder("customerId", "pageSize", "page", "type", "textSearch", "sortProperty", "sortOrder");
        assertCustomerAndPage(op);
        assertThat(text(parameter(op, "type", "query").path("description"))).isEqualTo("Asset type");
        assertThat(parameter(op, "type", "query").path("required").asBoolean(false)).isFalse();
        assertSearchAndSort(op);
    }

    @Test
    void getCustomerAssetInfosHasItsFilters() {
        JsonNode op = operation(spec, "GET", CUSTOMER_ASSET_INFOS);
        assertThat(parameterNames(op)).containsExactlyInAnyOrder("customerId", "pageSize", "page", "includeCustomers", "assetProfileId",
                "textSearch", "sortProperty", "sortOrder");
        assertCustomerAndPage(op);

        JsonNode includeCustomers = parameter(op, "includeCustomers", "query");
        assertThat(includeCustomers.path("required").asBoolean(false)).isFalse();
        assertThat(types(spec, includeCustomers.path("schema"))).contains("boolean");
        assertThat(text(includeCustomers.path("description"))).isEqualTo(
                "Include customer or sub-customer entities. For tenant administrator: when true, includes entities for all customers; " +
                "when false (default), only own entities are returned. For customer user: when true, includes entities for all sub-customers.");

        JsonNode assetProfileId = parameter(op, "assetProfileId", "query");
        assertThat(assetProfileId.path("required").asBoolean(false)).isFalse();
        assertThat(types(spec, assetProfileId.path("schema"))).contains("string");
        assertThat(text(assetProfileId.path("description")))
                .isEqualTo("A string value representing the asset profile id. For example, '784f394c-42b6-435a-983c-b7beff2784f9'");
        assertSearchAndSort(op);
    }

    @Test
    void customerOperationsReturnPagesOfAssetsAndAssetInfos() {
        Map<String, JsonNode> assetsPage = page(responseSchema(operation(spec, "GET", CUSTOMER_ASSETS), "200"));
        assertThat(inline(spec, resolve(spec, assetsPage.get("data")).path("items")))
                .as("items of the customer assets page are the Asset schema of the file")
                .isEqualTo(inline(before, before.at("/components/schemas/Asset")));

        Map<String, JsonNode> infosPage = page(responseSchema(operation(spec, "GET", CUSTOMER_ASSET_INFOS), "200"));
        JsonNode info = resolve(spec, infosPage.get("data")).path("items");
        Map<String, JsonNode> props = properties(spec, info);
        assertThat(props).containsKeys("id", "createdTime", "tenantId", "customerId", "ownerId", "name", "type", "label",
                "assetProfileId", "externalId", "version", "additionalInfo", "ownerName", "groups");
        assertThat(types(spec, props.get("ownerName"))).contains("string");
        assertThat(types(spec, props.get("groups"))).contains("array");
        assertThat(properties(spec, resolve(spec, props.get("groups")).path("items"))).containsKeys("id", "name");
    }

    private static void assertCustomerAndPage(JsonNode op) {
        JsonNode customerId = parameter(op, "customerId", "path");
        assertThat(customerId.path("required").asBoolean()).isTrue();
        assertThat(types(spec, customerId.path("schema"))).contains("string");
        assertThat(text(customerId.path("description")))
                .isEqualTo("A string value representing the customer id. For example, '784f394c-42b6-435a-983c-b7beff2784f9'");
        for (String name : List.of("pageSize", "page")) {
            JsonNode p = parameter(op, name, "query");
            assertThat(p.path("required").asBoolean()).as(name + " is required").isTrue();
            assertThat(types(spec, p.path("schema"))).as(name).contains("integer");
        }
        assertThat(text(parameter(op, "pageSize", "query").path("description"))).isEqualTo("Maximum amount of entities in a one page");
        assertThat(text(parameter(op, "page", "query").path("description"))).isEqualTo("Sequence number of page starting from 0");
    }

    private static void assertSearchAndSort(JsonNode op) {
        for (String name : List.of("textSearch", "sortProperty", "sortOrder")) {
            assertThat(parameter(op, name, "query").path("required").asBoolean(false)).as(name + " is optional").isFalse();
        }
        assertThat(text(parameter(op, "textSearch", "query").path("description")))
                .isEqualTo("The case insensitive 'substring' filter based on the asset name.");
        assertThat(text(parameter(op, "sortProperty", "query").path("description"))).isEqualTo("Property of entity to sort by");
        assertThat(enumOf(spec, parameter(op, "sortProperty", "query").path("schema")))
                .containsExactlyInAnyOrder("createdTime", "name", "type", "label", "customerTitle");
        assertThat(enumOf(spec, parameter(op, "sortOrder", "query").path("schema"))).containsExactlyInAnyOrder("ASC", "DESC");
    }

    private static Map<String, JsonNode> page(JsonNode schema) {
        Map<String, JsonNode> props = properties(spec, schema);
        assertThat(props).containsKeys("data", "totalPages", "totalElements", "hasNext");
        assertThat(types(spec, props.get("data"))).contains("array");
        assertThat(types(spec, props.get("totalPages"))).contains("integer");
        assertThat(types(spec, props.get("totalElements"))).contains("integer");
        assertThat(types(spec, props.get("hasNext"))).contains("boolean");
        return props;
    }

    // ---- OpenAPI document helpers ----

    private static final Set<String> HTTP_METHODS = Set.of("get", "put", "post", "delete", "patch", "head", "options", "trace");

    private static Path find(String file) {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve(file);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return fail("The file " + file + " was not found in the project root");
    }

    /** "METHOD /path" of every operation, with each path variable written as {}. */
    private static Set<String> operations(JsonNode doc) {
        Set<String> result = new TreeSet<>();
        doc.path("paths").properties().forEach(path -> resolve(doc, path.getValue()).properties().forEach(op -> {
            if (HTTP_METHODS.contains(op.getKey())) {
                result.add(op.getKey().toUpperCase() + " " + normalizePath(path.getKey()));
            }
        }));
        return result;
    }

    private static String normalizePath(String path) {
        return path.replaceAll("\\{[^}]*}", "{}");
    }

    /** The operation with the parameters of its path item merged in, as an OpenAPI reader sees it. */
    private static JsonNode operation(JsonNode doc, String method, String path) {
        for (Map.Entry<String, JsonNode> entry : doc.path("paths").properties()) {
            if (normalizePath(entry.getKey()).equals(path)) {
                JsonNode item = resolve(doc, entry.getValue());
                JsonNode op = item.path(method.toLowerCase());
                assertThat(op.isObject()).as(method + " " + path + " is in the specification").isTrue();
                if (!item.path("parameters").isArray()) {
                    return op;
                }
                ObjectNode merged = op.deepCopy();
                ArrayNode params = merged.has("parameters") ? (ArrayNode) merged.get("parameters") : merged.putArray("parameters");
                for (JsonNode p : item.path("parameters")) {
                    JsonNode resolved = resolve(doc, p);
                    boolean overridden = false;
                    for (JsonNode own : op.path("parameters")) {
                        JsonNode r = resolve(doc, own);
                        overridden |= r.path("name").equals(resolved.path("name")) && r.path("in").equals(resolved.path("in"));
                    }
                    if (!overridden) {
                        params.add(p);
                    }
                }
                return merged;
            }
        }
        return fail("No path " + path + " in the specification");
    }

    /** The parameters of an operation, with $ref resolved. */
    private static List<JsonNode> parameters(JsonNode op) {
        List<JsonNode> result = new ArrayList<>();
        op.path("parameters").forEach(p -> result.add(resolve(spec, p)));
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

    private static JsonNode responseSchema(JsonNode op, String status) {
        JsonNode response = resolve(spec, op.path("responses").path(status));
        assertThat(response.isObject()).as(status + " response of " + op.path("operationId").asText()).isTrue();
        JsonNode content = response.path("content");
        JsonNode media = content.path("application/json");
        if (media.isMissingNode() && content.size() == 1) {
            media = content.elements().next();
        }
        assertThat(media.path("schema").isObject()).as("JSON schema in " + content).isTrue();
        return media.path("schema");
    }

    private static JsonNode resolve(JsonNode doc, JsonNode node) {
        int depth = 0;
        while (node != null && node.has("$ref")) {
            String ref = node.get("$ref").asText();
            assertThat(ref).as("local reference").startsWith("#/");
            node = doc.at(ref.substring(1));
            assertThat(node.isMissingNode()).as("target of " + ref).isFalse();
            assertThat(++depth).as("reference chain of " + ref).isLessThan(20);
        }
        return unwrapNullable(doc, node);
    }

    /** An OpenAPI 3.1 nullable wrapper, oneOf or anyOf of one schema and {type: 'null'}, is that schema. */
    private static JsonNode unwrapNullable(JsonNode doc, JsonNode node) {
        for (String composition : List.of("oneOf", "anyOf")) {
            JsonNode parts = node.path(composition);
            if (parts.isArray() && parts.size() == 2) {
                for (int i = 0; i < 2; i++) {
                    if ("null".equals(parts.get(1 - i).path("type").asText()) && !parts.get(i).path("type").asText().equals("null")) {
                        return resolve(doc, parts.get(i));
                    }
                }
            }
        }
        return node;
    }

    /**
     * The node with every local $ref replaced by its target, so that two documents compare equal when they say the
     * same thing, whether a parameter, response or schema is written in place or kept in components.
     */
    private static JsonNode inline(JsonNode doc, JsonNode node) {
        return inline(doc, node, 0);
    }

    private static JsonNode inline(JsonNode doc, JsonNode node, int depth) {
        assertThat(depth).as("depth of the inlined references").isLessThan(40);
        if (node.isObject() && node.has("$ref") && node.size() == 1) {
            return inline(doc, resolve(doc, node), depth + 1);
        }
        if (node.isObject()) {
            ObjectNode copy = JsonNodeFactory.instance.objectNode();
            node.properties().forEach(e -> {
                // "parameters: []" says the same as no parameters
                if (!("parameters".equals(e.getKey()) && e.getValue().isArray() && e.getValue().isEmpty())) {
                    copy.set(e.getKey(), inline(doc, e.getValue(), depth + 1));
                }
            });
            return copy;
        }
        if (node.isArray()) {
            ArrayNode copy = JsonNodeFactory.instance.arrayNode();
            node.forEach(e -> copy.add(inline(doc, e, depth + 1)));
            return copy;
        }
        return node;
    }

    private static JsonNode without(JsonNode node, String field) {
        ObjectNode copy = node.deepCopy();
        copy.remove(field);
        return copy;
    }

    /** The properties of a schema, merged over allOf, with each property schema resolved. */
    private static Map<String, JsonNode> properties(JsonNode doc, JsonNode schema) {
        Map<String, JsonNode> result = new LinkedHashMap<>();
        JsonNode resolved = resolve(doc, schema);
        resolved.path("allOf").forEach(part -> result.putAll(properties(doc, part)));
        resolved.path("properties").properties().forEach(e -> result.put(e.getKey(), resolve(doc, e.getValue())));
        return result;
    }

    /** The types of a schema: OpenAPI 3.1 allows a list, such as [string, "null"]. */
    private static Set<String> types(JsonNode doc, JsonNode schema) {
        JsonNode resolved = resolve(doc, schema);
        Set<String> result = new HashSet<>();
        JsonNode type = resolved.path("type");
        if (type.isArray()) {
            type.forEach(t -> result.add(t.asText()));
        } else if (type.isTextual()) {
            result.add(type.asText());
        }
        resolved.path("allOf").forEach(part -> result.addAll(types(doc, part)));
        if (result.isEmpty() && resolved.path("const").isTextual()) {
            result.add("string");
        }
        return result;
    }

    private static List<String> enumOf(JsonNode doc, JsonNode schema) {
        JsonNode resolved = resolve(doc, schema);
        List<String> result = new ArrayList<>();
        resolved.path("enum").forEach(v -> {
            if (!v.isNull()) {
                result.add(v.asText());
            }
        });
        if (result.isEmpty()) {
            resolved.path("allOf").forEach(part -> result.addAll(enumOf(doc, part)));
        }
        return result;
    }

    private static void assertReferencesResolve(JsonNode node) {
        if (node.isObject()) {
            if (node.has("$ref")) {
                resolve(spec, node);
            }
            node.forEach(AssetApiUpdateSpecTest::assertReferencesResolve);
        } else if (node.isArray()) {
            node.forEach(AssetApiUpdateSpecTest::assertReferencesResolve);
        }
    }

    private static String text(JsonNode node) {
        return normalize(node.asText());
    }

    /** Line breaks and runs of spaces depend on the YAML style, so the texts are compared without them. */
    private static String normalize(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

}
