package com.gameflix.auth;

import com.gameflix.auth.dto.LegacyLoginRequest;
import com.gameflix.auth.dto.LegacyRegisterRequest;
import com.gameflix.auth.dto.MessageResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The legacy endpoints {@code POST /register} and {@code POST /login}.
 *
 * <p><b>This contract is imposed by the course</b> (SRS REQ-ACC-012 to 016): the paths, the
 * request bodies and the exact response bodies below are fixed, and neither endpoint returns a
 * token. They sit beside the main {@code /api/auth} endpoints, which the frontend uses.
 *
 * <p>SECURITY: the 409 {@code "Username already exists"} deliberately reveals that a username is
 * taken, because the course contract requires it. The main {@code /api/auth/register} reveals the
 * same for usernames and emails, so this adds no new leak. Legacy login still gives one generic
 * 401 for every failure.
 *
 * <p>Where it sits: <b>controller</b> → {@link AuthService} → {@link UserRepository} → database.
 * Error bodies (400, 401, 409) come from {@link GlobalExceptionHandler}, which picks the legacy
 * wording because the request path is {@code /register} or {@code /login}.
 *
 * <p>Satisfies docs/SPEC.md section 5, "Legacy endpoints" (M-02, decision D-17).
 */
// @RestController: each method's return value is written to the response as JSON.
// No @RequestMapping on the class: these two paths sit at the root, as the contract requires.
@RestController
public class LegacyAuthController {

    private final AuthService authService;

    /** @param authService registers users and checks passwords */
    public LegacyAuthController(AuthService authService) {
        this.authService = authService;
    }

    /**
     * Registers an account with only a username and password.
     *
     * @param request the JSON body (username, password)
     * @return 200 {@code {"message":"User registered successfully"}}.
     *         Errors: 400 {@code {"message":"Invalid input","errors":{...}}} for a broken rule;
     *         409 {@code {"message":"Username already exists"}} for a taken username (any letter case)
     */
    // @PostMapping: this method handles POST /register.
    // @Valid: check the rules on LegacyRegisterRequest first (failure → 400).
    // @RequestBody: build the record from the JSON body.
    @PostMapping("/register")
    public ResponseEntity<MessageResponse> register(@Valid @RequestBody LegacyRegisterRequest request) {
        authService.legacyRegister(request);
        // 200, not 201: the course contract fixes the status code.
        return ResponseEntity.ok(new MessageResponse("User registered successfully"));
    }

    /**
     * Checks a username and password. No token is returned.
     *
     * @param request the JSON body (username, password)
     * @return 200 {@code {"message":"Login successful"}}.
     *         Error: 401 {@code {"message":"Invalid username or password"}} for anything else
     */
    // No @Valid: a missing field must give the same 401 as a wrong password, not a 400.
    @PostMapping("/login")
    public ResponseEntity<MessageResponse> login(@RequestBody LegacyLoginRequest request) {
        authService.legacyLogin(request);
        return ResponseEntity.ok(new MessageResponse("Login successful"));
    }
}
