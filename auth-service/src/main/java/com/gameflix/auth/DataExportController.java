package com.gameflix.auth;

import com.gameflix.auth.dto.ExportCreatedResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The data export endpoints: request one (signed in) and download it once (with the link only).
 *
 * <p>Where it sits: {@link SecurityConfig} needs a token for the request and lets the download
 * through without one (the link's token is the protection); then <b>controller</b> →
 * {@link DataExportService}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6.
 */
// @RestController: the return values become the response bodies.
@RestController
public class DataExportController {

    private final DataExportService dataExportService;

    /** @param dataExportService the export rules */
    public DataExportController(DataExportService dataExportService) {
        this.dataExportService = dataExportService;
    }

    /**
     * @param jwt the caller's token; its subject is the account, and it is forwarded to the services
     * @return 201 {@code {"exportId","downloadToken","expiresAt"}}; 503
     */
    // @PostMapping: handles POST. @AuthenticationPrincipal: the token Spring Security verified.
    @PostMapping("/api/v1/users/me/exports")
    public ResponseEntity<ExportCreatedResponse> requestExport(@AuthenticationPrincipal Jwt jwt) {
        // SECURITY: the account is the token's subject; nothing in the request can name another.
        ExportCreatedResponse created = dataExportService.createExport(Long.parseLong(jwt.getSubject()),
                jwt.getTokenValue());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * @param downloadToken the secret part of the link
     * @return 200 the document as a download named gameflix-export.json; 410
     */
    // @GetMapping: handles GET. @PathVariable: takes {downloadToken} from the URL.
    @GetMapping("/api/v1/exports/{downloadToken}")
    public ResponseEntity<String> download(@PathVariable String downloadToken) {
        String payload = dataExportService.download(downloadToken);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                // "attachment": the browser saves the file instead of showing it.
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"gameflix-export.json\"")
                .body(payload);
    }
}
