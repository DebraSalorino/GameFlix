package com.gameflix.subscription;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves the comparison helper {@link ApiContract} on small, hand-made inputs, so that the two
 * failure messages of the contract test are known to work before a real file ever drifts (run
 * 25-api-contract, spec.md AC-3 and AC-4; idea.md "Done when" 3; docs/SPEC-R2.md section 9.1).
 *
 * <p>Where it sits: a plain unit test. No Spring context starts; the fixture files are written
 * into a temporary folder that JUnit deletes afterwards.
 */
class ApiContractHelperTest {

    // A small, valid contract: two operations, one with a path variable. The path-level
    // "parameters" entry is not an HTTP method, so it must not count as an operation.
    private static final String CONTRACT_3_1_0 = """
            {
              "openapi": "3.1.0",
              "info": { "title": "Fixture", "version": "2.0.0" },
              "paths": {
                "/api/v1/games": {
                  "get": { "operationId": "listGames", "responses": { "200": { "description": "OK" } } }
                },
                "/api/v1/games/{gameId}": {
                  "parameters": [ { "name": "gameId", "in": "path", "required": true } ],
                  "get": { "operationId": "getGame", "responses": { "200": { "description": "OK" } } }
                }
              }
            }
            """;

    // The same shape, but declaring the older OpenAPI version 3.0.3, which the helper refuses.
    private static final String CONTRACT_3_0_3 = """
            {
              "openapi": "3.0.3",
              "info": { "title": "Fixture", "version": "2.0.0" },
              "paths": {
                "/api/v1/games": {
                  "get": { "operationId": "listGames", "responses": { "200": { "description": "OK" } } }
                }
              }
            }
            """;

    // ------------------------------------------------------------------ differences

    /**
     * Rule AC-3 (idea.md "Behavior" 3): an endpoint the code has but the file lacks is named.
     * Sends: code {GET /api/v1/games, GET /api/v1/genres}, contract {GET /api/v1/games}.
     * Expects: exactly one message, "GET /api/v1/genres is in the code but not in the contract".
     */
    @Test
    void differences_pathOnlyInCode_isNamed() {
        Set<String> code = Set.of("GET /api/v1/games", "GET /api/v1/genres");
        Set<String> contract = Set.of("GET /api/v1/games");

        List<String> differences = ApiContract.differences(code, contract);

        assertEquals(List.of("GET /api/v1/genres is in the code but not in the contract"), differences);
    }

    /**
     * Rule AC-3 (idea.md "Behavior" 3): an endpoint the file has but the code lacks is named.
     * Sends: code {GET /api/v1/games}, contract {GET /api/v1/games, GET /api/v1/unicorns}.
     * Expects: exactly one message, "GET /api/v1/unicorns is in the contract but not in the code".
     */
    @Test
    void differences_pathOnlyInContract_isNamed() {
        Set<String> code = Set.of("GET /api/v1/games");
        Set<String> contract = Set.of("GET /api/v1/games", "GET /api/v1/unicorns");

        List<String> differences = ApiContract.differences(code, contract);

        assertEquals(List.of("GET /api/v1/unicorns is in the contract but not in the code"), differences);
    }

    /**
     * Rule AC-3 (spec.md contract): equal sets have no differences.
     * Sends: the same two keys as code and as contract.
     * Expects: an empty list.
     */
    @Test
    void differences_equalSets_isEmpty() {
        Set<String> both = Set.of("GET /api/v1/games", "POST /api/v1/favorites");

        List<String> differences = ApiContract.differences(both, both);

        assertTrue(differences.isEmpty());
    }

    // ------------------------------------------------------------------ key

    /**
     * Rule AC-3 (idea.md "Constraints"): path variables compare by position, not by name, and the
     * method is upper-cased.
     * Sends: key("get", "/api/v1/games/{gameId}") and key("GET", "/api/v1/games/{id}").
     * Expects: both are "GET /api/v1/games/{}".
     */
    @Test
    void key_differentVariableNamesAndMethodCase_areEqual() {
        String fromContract = ApiContract.key("get", "/api/v1/games/{gameId}");
        String fromCode = ApiContract.key("GET", "/api/v1/games/{id}");

        assertEquals(fromCode, fromContract);
        assertEquals("GET /api/v1/games/{}", fromContract);
    }

    // ------------------------------------------------------------------ readContract

    /**
     * Rule AC-3 (spec.md contract): readContract returns one key per operation in the file.
     * Sends: a 3.1.0 fixture with GET /api/v1/games and GET /api/v1/games/{gameId} (plus a
     * path-level "parameters" entry, which is not an operation).
     * Expects: exactly the two keys GET /api/v1/games and GET /api/v1/games/{}.
     *
     * @param folder a temporary folder for the fixture file
     * @throws Exception if the fixture cannot be written or read
     */
    // @TempDir: JUnit creates an empty folder for this test and deletes it afterwards.
    @Test
    void readContract_validFile_returnsItsPairs(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("fixture.openapi.json");
        Files.writeString(file, CONTRACT_3_1_0);

        Set<String> pairs = ApiContract.readContract(file);

        Set<String> expected = Set.of(
                ApiContract.key("GET", "/api/v1/games"),
                ApiContract.key("GET", "/api/v1/games/{gameId}"));
        assertEquals(expected, pairs);
    }

    /**
     * Rule AC-3 (spec.md contract; idea.md "Done when" 2): only OpenAPI 3.1.0 is accepted.
     * Sends: a fixture declaring "openapi": "3.0.3".
     * Expects: IllegalStateException whose message names the file.
     *
     * @param folder a temporary folder for the fixture file
     * @throws Exception if the fixture cannot be written
     */
    @Test
    void readContract_version303_throwsNamingTheFile(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("old-version.openapi.json");
        Files.writeString(file, CONTRACT_3_0_3);

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> ApiContract.readContract(file));

        String message = thrown.getMessage();
        assertTrue(message != null && message.contains("old-version.openapi.json"),
                "The message should name the file, but was: " + message);
    }

    /**
     * Rule (spec.md contract; review nit 2): two paths that differ only in a variable's name are
     * one endpoint, so listing both is a mistake in the file.
     * Sends: a 3.1.0 fixture with GET /api/v1/games/{id} and GET /api/v1/games/{gameId}.
     * Expects: IllegalStateException whose message names the repeated key.
     *
     * @param folder a temporary folder for the fixture file
     * @throws Exception if the fixture cannot be written
     */
    @Test
    void readContract_samePathTwice_throws(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("twice.openapi.json");
        Files.writeString(file, """
                {"openapi": "3.1.0", "paths": {
                  "/api/v1/games/{id}": {"get": {}},
                  "/api/v1/games/{gameId}": {"get": {}}}}
                """);

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> ApiContract.readContract(file));

        assertTrue(thrown.getMessage().contains("GET /api/v1/games/{}"),
                "The message should name the key, but was: " + thrown.getMessage());
    }

    // ------------------------------------------------------------------ readCode

    /**
     * Rule (spec.md contract; review nit 1): a controller mapping with no HTTP method answers
     * every method, which the contract cannot describe.
     * Sends: a mapping table holding /api/v1/anything with no method.
     * Expects: IllegalStateException naming the path.
     *
     * @throws Exception if the example handler method cannot be found
     */
    @Test
    void readCode_mappingWithoutMethod_throws() throws Exception {
        // A bare mapping table, filled by hand instead of by Spring's controller scan.
        RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
        RequestMappingInfo noMethod = RequestMappingInfo.paths("/api/v1/anything").build();
        mapping.registerMapping(noMethod, new Object(), Object.class.getMethod("toString"));

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> ApiContract.readCode(mapping));

        assertTrue(thrown.getMessage().contains("/api/v1/anything"),
                "The message should name the path, but was: " + thrown.getMessage());
    }

    // ------------------------------------------------------------------ ignored

    /**
     * Rule AC-4 (idea.md "Behavior" 4): Spring's error path and the actuator are not part of the API.
     * Sends: ignored("/error"), ignored("/actuator") and ignored("/actuator/health").
     * Expects: true for each.
     */
    @Test
    void ignored_errorAndActuatorPaths_areTrue() {
        assertTrue(ApiContract.ignored("/error"));
        assertTrue(ApiContract.ignored("/actuator"));
        assertTrue(ApiContract.ignored("/actuator/health"));
    }

    /**
     * Rule AC-4 (idea.md "Behavior" 4): an ordinary API path is compared.
     * Sends: ignored("/api/v1/games").
     * Expects: false.
     */
    @Test
    void ignored_apiPath_isFalse() {
        assertFalse(ApiContract.ignored("/api/v1/games"));
    }
}
