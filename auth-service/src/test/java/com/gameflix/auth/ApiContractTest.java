package com.gameflix.auth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves that the Auth Service's API description {@code docs/api/auth.openapi.json} and its
 * controllers list the same path-and-method pairs (run 25-api-contract, spec.md AC-1 and AC-2;
 * docs/SPEC-R2.md section 9.1; REQ-MNT-004, 005).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} with no controller named starts every
 * controller of the service, the exception handler and the real security rules from
 * {@link SecurityConfig}; every service the controllers need is a mock, so no database is needed.
 * No request is sent: the test only reads the table of mappings Spring built from the
 * controllers' annotations and compares it with the file, using {@link ApiContract}.
 */
// @WebMvcTest: start only the web layer; with no class named, it loads all controllers.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest
@Import(SecurityConfig.class)
class ApiContractTest {

    // The contract file; the test runs in the auth-service folder, so docs/ is one level up.
    private static final Path CONTRACT_FILE = Path.of("../docs/api/auth.openapi.json");

    /**
     * Gives this test run its own random JWT secret, so no secret is written in the code, and the
     * one CORS origin Auth's SecurityConfig requires.
     *
     * @param registry where test-only property values are registered
     */
    // @DynamicPropertySource: sets properties before the application context starts.
    @DynamicPropertySource
    static void testProperties(DynamicPropertyRegistry registry) {
        byte[] randomBytes = new byte[32];
        new SecureRandom().nextBytes(randomBytes);
        String base64Secret = Base64.getEncoder().encodeToString(randomBytes);
        registry.add("gameflix.jwt.secret", () -> base64Secret);
        // Auth's SecurityConfig also builds its CORS rules from this property.
        registry.add("gameflix.cors.allowed-origin", () -> "http://localhost:8081");
    }

    // @MockitoBean: put a Mockito mock in the context. Each controller below needs one of these
    // services in its constructor, and the real ones would need the database. None is called.

    // AuthController, LegacyAuthController, RefreshController and UserController.
    @MockitoBean
    private AuthService authService;

    // ProfileController.
    @MockitoBean
    private ProfileService profileService;

    // AccountSettingsController.
    @MockitoBean
    private AccountSettingsService accountSettingsService;

    // AccountDeletionController.
    @MockitoBean
    private AccountDeletionService accountDeletionService;

    // DataExportController.
    @MockitoBean
    private DataExportService dataExportService;

    // AdminAccountController.
    @MockitoBean
    private AdminAccountService adminAccountService;

    // AuditController.
    @MockitoBean
    private AuditService auditService;

    private final RequestMappingHandlerMapping mapping;

    /**
     * @param mapping Spring's table of every controller method with its paths and HTTP methods
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    // @Qualifier: there is more than one handler mapping; take the one built from @RequestMapping.
    @Autowired
    ApiContractTest(@Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mapping) {
        this.mapping = mapping;
    }

    /**
     * Rule AC-2 (REQ-MNT-004, 005): the contract file and the code expose the same endpoints.
     * Sends: nothing; reads docs/api/auth.openapi.json and the controllers' mappings.
     * Expects: no differences; otherwise the failure lists every difference, one per line.
     *
     * @throws Exception if the contract file cannot be read
     */
    @Test
    void contractFile_matchesTheControllers() throws Exception {
        // Read both sides as "METHOD /path" keys (readContract also checks "openapi": "3.1.0").
        Set<String> contract = ApiContract.readContract(CONTRACT_FILE);
        Set<String> code = ApiContract.readCode(mapping);

        // Compare them and name every pair that is only on one side.
        List<String> differences = ApiContract.differences(code, contract);
        assertTrue(differences.isEmpty(), "The API contract and the code differ:\n" + String.join("\n", differences));
    }
}
