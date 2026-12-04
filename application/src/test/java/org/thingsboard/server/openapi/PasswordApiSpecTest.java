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
 * Checks docs/openapi/password-api.yaml, the OpenAPI specification of the login and password flows, against the code:
 * the login endpoint that SwaggerConfiguration declares for RestLoginProcessingFilter, and the password handlers of AuthController.
 */
class PasswordApiSpecTest {

    private static final String SPEC = "docs/openapi/password-api.yaml";

    private static final String LOGIN = "/api/auth/login";
    private static final String RESET_BY_EMAIL = "/api/noauth/resetPasswordByEmail";
    private static final String RESET = "/api/noauth/resetPassword";
    private static final String CHANGE = "/api/auth/changePassword";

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
    void coversExactlyTheLoginAndPasswordOperations() {
        assertThat(operations()).containsExactlyInAnyOrder(
                "POST " + LOGIN,
                "POST " + RESET_BY_EMAIL,
                "GET " + RESET,
                "POST " + RESET,
                "POST " + CHANGE);
    }

    @Test
    void allReferencesResolve() {
        assertReferencesResolve(spec);
    }

    @Test
    void summariesAndDescriptionsComeFromTheCode() {
        // SwaggerConfiguration.addLoginOperation
        assertThat(operation("POST", LOGIN).path("summary").asText()).isEqualTo("Login method to get user JWT token data");
        assertThat(text(operation("POST", LOGIN).path("description"))).isEqualTo(normalize(
                "Login method used to authenticate user and get JWT token data.\n\n" +
                "Value of the response **token** field can be used as **X-Authorization** header value:\n\n" +
                "`X-Authorization: Bearer $JWT_TOKEN_VALUE`."));

        // AuthController
        assertThat(operation("POST", RESET_BY_EMAIL).path("summary").asText()).isEqualTo("Request reset password email (requestResetPasswordByEmail)");
        assertThat(text(operation("POST", RESET_BY_EMAIL).path("description"))).isEqualTo(normalize(
                "Request to send the reset password email if the user with specified email address is present in the database. " +
                "Always return '200 OK' status for security purposes."));
        assertThat(operation("GET", RESET).path("summary").asText()).isEqualTo("Check password reset token (checkResetToken)");
        assertThat(text(operation("GET", RESET).path("description"))).isEqualTo(normalize(
                "Checks the password reset token and forwards user to 'Reset Password' page. " +
                "If token is valid, returns '303 See Other' (redirect) response code with the correct address of 'Reset Password' page " +
                "and same 'resetToken' specified in the URL parameters. " +
                "If token is not valid, returns '409 Conflict'. " +
                "If token is expired, redirects to error page."));
        assertThat(operation("POST", RESET).path("summary").asText()).isEqualTo("Reset password (resetPassword)");
        assertThat(text(operation("POST", RESET).path("description"))).isEqualTo(normalize(
                "Checks the password reset token and updates the password. If token is not valid, returns '400 Bad Request'."));
        assertThat(operation("POST", CHANGE).path("summary").asText()).isEqualTo("Change password for current User (changePassword)");
        assertThat(text(operation("POST", CHANGE).path("description"))).isEqualTo(normalize(
                "Change the password for the User which credentials are used to perform this REST API call. " +
                "Be aware that previously generated [JWT](https://jwt.io/) tokens will be still valid until they expire."));
    }

    @Test
    void securitySchemesAreTheOnesOfSwaggerConfiguration() {
        assertThat(httpScheme()).as("http scheme for the JWT of the login form").isNotNull();
        JsonNode apiKey = resolve(spec.path("components").path("securitySchemes").path(apiKeyScheme()));
        assertThat(apiKey.path("in").asText()).isEqualTo("header");
        assertThat(apiKey.path("name").asText()).isEqualTo("X-Authorization");
    }

    @Test
    void loginAndTheNoauthOperationsArePublic() {
        assertThat(effectiveSecurity(operation("POST", LOGIN))).as("login").isEmpty();
        assertThat(effectiveSecurity(operation("POST", RESET_BY_EMAIL))).as("requestResetPasswordByEmail").isEmpty();
        assertThat(effectiveSecurity(operation("GET", RESET))).as("checkResetToken").isEmpty();
        assertThat(effectiveSecurity(operation("POST", RESET))).as("resetPassword").isEmpty();
    }

    @Test
    void changePasswordIsProtectedByTheJwtAndTheApiKey() {
        Set<String> schemes = new HashSet<>();
        effectiveSecurity(operation("POST", CHANGE)).forEach(requirement -> requirement.fieldNames().forEachRemaining(schemes::add));
        assertThat(schemes).contains(httpScheme(), apiKeyScheme());
    }

    @Test
    void loginTakesTheCredentialsAndReturnsTheTokens() {
        JsonNode op = operation("POST", LOGIN);
        assertThat(properties(jsonSchema(resolve(op.path("requestBody")).path("content")))).containsKeys("username", "password");
        assertThat(properties(responseSchema(op, "200"))).containsKeys("token", "refreshToken");
        assertThat(resolve(op.path("responses").path("401")).isObject()).as("401 of login").isTrue();
    }

    @Test
    void checkResetTokenRedirectsOrAnswersConflictOrTooManyRequests() {
        JsonNode op = operation("GET", RESET);
        assertThat(parameterNames(op)).containsExactly("resetToken");
        assertThat(parameter(op, "resetToken", "query").path("required").asBoolean()).isTrue();
        // checkResetToken sets the status in code: redirectTo (303), response(CONFLICT), response(TOO_MANY_REQUESTS)
        assertThat(responseCodes(op)).contains("303", "409", "429");
    }

    @Test
    void requestBodiesAreRequiredAndHaveTheFieldsOfTheRequestClasses() {
        assertRequiredBody(operation("POST", RESET_BY_EMAIL), "email");
        assertRequiredBody(operation("POST", RESET), "resetToken", "password");
        assertRequiredBody(operation("POST", CHANGE), "currentPassword", "newPassword");
    }

    @Test
    void changePasswordReturnsANewTokenPair() {
        assertThat(properties(responseSchema(operation("POST", CHANGE), "200"))).containsKeys("token", "refreshToken");
    }

    @Test
    void resetPasswordAndChangePasswordDocumentTheBadRequest() {
        // Both handlers throw ThingsboardException with BAD_REQUEST_PARAMS, which the error handler maps to 400.
        assertThat(responseCodes(operation("POST", RESET))).contains("400");
        assertThat(responseCodes(operation("POST", CHANGE))).contains("400");
    }

    private static void assertRequiredBody(JsonNode op, String... fields) {
        JsonNode body = resolve(op.path("requestBody"));
        assertThat(body.path("required").asBoolean()).as("request body of " + op.path("operationId").asText() + " is required").isTrue();
        assertThat(properties(jsonSchema(body.path("content")))).containsKeys(fields);
    }

    private static Set<String> responseCodes(JsonNode op) {
        Set<String> codes = new HashSet<>();
        op.path("responses").fieldNames().forEachRemaining(codes::add);
        return codes;
    }

    /** The security requirements of the operation, or of the document when the operation has none. */
    private static List<JsonNode> effectiveSecurity(JsonNode op) {
        JsonNode security = op.has("security") ? op.get("security") : spec.path("security");
        List<JsonNode> result = new ArrayList<>();
        security.forEach(requirement -> {
            if (!requirement.isEmpty()) {
                result.add(requirement);
            }
        });
        return result;
    }

    private static String httpScheme() {
        return schemeName(s -> "http".equals(s.path("type").asText()));
    }

    private static String apiKeyScheme() {
        return schemeName(s -> "apiKey".equals(s.path("type").asText()) && "X-Authorization".equals(s.path("name").asText()));
    }

    private static String schemeName(java.util.function.Predicate<JsonNode> definition) {
        for (Map.Entry<String, JsonNode> e : spec.path("components").path("securitySchemes").properties()) {
            if (definition.test(resolve(e.getValue()))) {
                return e.getKey();
            }
        }
        return fail("No such security scheme in components.securitySchemes");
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
            node.forEach(PasswordApiSpecTest::assertReferencesResolve);
        } else if (node.isArray()) {
            node.forEach(PasswordApiSpecTest::assertReferencesResolve);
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
