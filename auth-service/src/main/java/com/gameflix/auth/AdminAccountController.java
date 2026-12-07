package com.gameflix.auth;

import com.gameflix.auth.dto.AdminAccountResponse;
import com.gameflix.auth.dto.RegionChangeRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The administrator's account endpoints under {@code /api/v1/admin/accounts}.
 *
 * <p>Where it sits: {@link SecurityConfig} lets only ADMIN tokens through (rule E-7); then
 * <b>controller</b> → {@link AdminAccountService}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.7.
 */
// @RestController: the methods' return values become JSON. @RequestMapping: the common path.
@RestController
@RequestMapping("/api/v1/admin/accounts")
public class AdminAccountController {

    private final AdminAccountService adminAccountService;

    /** @param adminAccountService the account administration rules */
    public AdminAccountController(AdminAccountService adminAccountService) {
        this.adminAccountService = adminAccountService;
    }

    /**
     * @param query text to find in usernames and emails (at least 2 characters)
     * @return 200 up to 20 accounts; 400
     */
    // @GetMapping: handles GET. @RequestParam(required = false): a missing query reaches the
    // service, which answers 400.
    @GetMapping
    public List<AdminAccountResponse> search(@RequestParam(required = false) String query) {
        return adminAccountService.search(query);
    }

    /**
     * @param userId the account (from the path)
     * @return 200 the account; 404
     */
    // @PathVariable: takes {userId} from the URL.
    @GetMapping("/{userId}")
    public AdminAccountResponse getAccount(@PathVariable Long userId) {
        return adminAccountService.getAccount(userId);
    }

    /**
     * @param jwt     the administrator's token; its subject is the administrator's id
     * @param userId  the account
     * @param request the new region
     * @return 200 the account afterwards; 400; 404
     */
    // @PutMapping: handles PUT. @AuthenticationPrincipal: the token Spring Security verified.
    // @Valid @RequestBody: read the JSON body and check its rules.
    @PutMapping("/{userId}/region")
    public AdminAccountResponse changeRegion(@AuthenticationPrincipal Jwt jwt, @PathVariable Long userId,
                                             @Valid @RequestBody RegionChangeRequest request) {
        // SECURITY: the administrator's id comes from the verified token, never from the body.
        return adminAccountService.changeRegion(Long.parseLong(jwt.getSubject()), userId, request.region());
    }

    /**
     * @param jwt    the administrator's token
     * @param userId the account
     * @return 204; 404
     */
    // @PostMapping: handles POST.
    @PostMapping("/{userId}/unlock")
    public ResponseEntity<Void> unlock(@AuthenticationPrincipal Jwt jwt, @PathVariable Long userId) {
        adminAccountService.unlock(Long.parseLong(jwt.getSubject()), userId);
        return ResponseEntity.noContent().build();
    }
}
