package com.gameflix.subscription;

import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Compares this service's OpenAPI contract file with the endpoints its controllers really expose
 * (run 25-api-contract, spec.md "the comparison helper"; docs/SPEC-R2.md section 9.1;
 * REQ-MNT-004, 005).
 *
 * <p>Where it sits: test code only, used by {@code ApiContractTest} (the real check) and
 * {@code ApiContractHelperTest} (which proves the helper itself). Both sides are turned into the
 * same kind of text, {@code "METHOD /path"}, so the comparison is two sets of strings. Only paths
 * and methods are compared; request and response bodies are not (D-76, docs/TECH_DEBT.md).
 * The same helper is copied in auth-service, catalog-service and subscription-service, because
 * the four modules share no code.
 */
final class ApiContract {

    // The OpenAPI version every contract file must declare (idea.md "Done when" 2).
    static final String OPENAPI_VERSION = "3.1.0";

    // The keys under a path in an OpenAPI file that are HTTP methods. Other keys there (for
    // example "parameters" or "summary") describe the path and are not operations.
    private static final Set<String> HTTP_METHODS =
            Set.of("get", "put", "post", "delete", "patch", "head", "options", "trace");

    /** Only static methods; no instances. */
    private ApiContract() {
    }

    /**
     * Builds the comparison key for one endpoint: the method in capitals, a space and the path,
     * with every path variable written as {@code {}}. Path variables are compared by position,
     * so {@code /games/{gameId}} and {@code /games/{id}} give the same key (idea.md
     * "Constraints").
     *
     * @param method the HTTP method in any case, for example "get"
     * @param path   the path, for example "/api/v1/games/{gameId}"
     * @return the key, for example "GET /api/v1/games/{}"
     */
    static String key(String method, String path) {
        // [^/}]+ is "one or more characters that are not a slash or a closing brace", so each
        // {name} inside the path becomes {} and nothing else changes.
        String pathWithoutNames = path.replaceAll("\\{[^/}]+\\}", "{}");
        return method.toUpperCase() + " " + pathWithoutNames;
    }

    /**
     * Says whether a path is left out of the comparison: Spring's own error page and the
     * actuator health endpoints are not part of the API (idea.md "Behavior" 4).
     *
     * @param path a path pattern from a controller mapping
     * @return true for "/error", "/actuator" and anything under "/actuator/"
     */
    static boolean ignored(String path) {
        if (path.equals("/error")) {
            return true;
        }
        return path.equals("/actuator") || path.startsWith("/actuator/");
    }

    /**
     * Reads a contract file and returns the key of every operation it lists.
     *
     * @param file the OpenAPI file, for example ../docs/api/subscription.openapi.json
     * @return the keys, sorted
     * @throws IllegalStateException when the file does not declare OpenAPI 3.1.0, or lists one
     *                               path and method twice
     * @throws IOException           when the file cannot be read
     */
    static Set<String> readContract(Path file) throws IOException {
        // Parse the whole file into a tree of JSON nodes (Jackson 3, as in the services).
        JsonNode root = new ObjectMapper().readTree(Files.readString(file));

        // Refuse a file that is not OpenAPI 3.1.0, so an old or wrong file cannot pass by accident.
        String version = root.path("openapi").asString("");
        if (!version.equals(OPENAPI_VERSION)) {
            throw new IllegalStateException(file + " must declare \"openapi\": \"" + OPENAPI_VERSION
                    + "\" but declares \"" + version + "\"");
        }

        // Walk "paths": each path holds one entry per HTTP method it supports.
        Set<String> keys = new TreeSet<>();
        for (Map.Entry<String, JsonNode> pathEntry : root.path("paths").properties()) {
            String path = pathEntry.getKey();
            for (String name : pathEntry.getValue().propertyNames()) {
                // Skip "parameters", "summary" and other keys that are not operations.
                if (!HTTP_METHODS.contains(name)) {
                    continue;
                }
                // Two paths that differ only in a variable's name would collapse into one key and
                // hide a mistake, so a repeated key is refused.
                boolean added = keys.add(key(name, path));
                if (!added) {
                    throw new IllegalStateException(file + " lists " + key(name, path)
                            + " twice (paths that differ only in a variable name)");
                }
            }
        }
        return keys;
    }

    /**
     * Reads every endpoint Spring registered for the controllers, in the same key form.
     *
     * @param mapping Spring MVC's table of controller methods (the "requestMappingHandlerMapping" bean)
     * @return the keys, sorted, without the ignored paths
     * @throws IllegalStateException when a controller method accepts every HTTP method, which
     *                               the contract cannot describe
     */
    static Set<String> readCode(RequestMappingHandlerMapping mapping) {
        Set<String> keys = new TreeSet<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : mapping.getHandlerMethods().entrySet()) {
            RequestMappingInfo info = entry.getKey();
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String path : info.getPatternValues()) {
                if (ignored(path)) {
                    continue;
                }
                // A mapping with no method answers GET, POST, DELETE and the rest alike.
                if (methods.isEmpty()) {
                    throw new IllegalStateException(entry.getValue() + " maps " + path
                            + " without an HTTP method; name the method in the mapping annotation");
                }
                for (RequestMethod method : methods) {
                    keys.add(key(method.name(), path));
                }
            }
        }
        return keys;
    }

    /**
     * Lists every endpoint that is on one side only.
     *
     * @param code     the keys from the controllers
     * @param contract the keys from the contract file
     * @return one message per difference, sorted; empty when the two sets are equal
     */
    static List<String> differences(Set<String> code, Set<String> contract) {
        List<String> messages = new ArrayList<>();

        // In the code but not in the file: an endpoint was added without documenting it.
        for (String key : code) {
            if (!contract.contains(key)) {
                messages.add(key + " is in the code but not in the contract");
            }
        }

        // In the file but not in the code: an endpoint was removed or renamed, or the file is wrong.
        for (String key : contract) {
            if (!code.contains(key)) {
                messages.add(key + " is in the contract but not in the code");
            }
        }

        Collections.sort(messages);
        return messages;
    }
}
