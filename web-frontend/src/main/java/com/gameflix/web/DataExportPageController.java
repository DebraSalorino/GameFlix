package com.gameflix.web;

import com.gameflix.web.dto.ExportLink;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.client.HttpClientErrorException;

/**
 * "Download my data": asks Auth for a one-time link, shows it, and passes the download through.
 *
 * <p>Where it sits: browser → <b>DataExportPageController</b> → {@link AuthClient}. The link points
 * at this web app ({@code /exports/{token}}), so the browser never talks to Auth directly.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 4.6 and 8.2 ({@code POST /account/export}).
 */
// @Controller: the methods return template names or a file.
@Controller
public class DataExportPageController {

    private final AuthClient authClient;
    private final TokenCookie tokenCookie;

    /**
     * @param authClient  requests and downloads exports
     * @param tokenCookie reads the sign-in cookie
     */
    public DataExportPageController(AuthClient authClient, TokenCookie tokenCookie) {
        this.authClient = authClient;
        this.tokenCookie = tokenCookie;
    }

    /**
     * Requests an export and shows its link once.
     *
     * @param request  the browser's request (for the cookie)
     * @param response the response (gains Cache-Control: no-store)
     * @param model    the page's data
     * @return {@code account-export}, or a redirect to sign in
     */
    // @PostMapping: handles POST from the account page's "Download my data" button.
    @PostMapping("/account/export")
    public String requestExport(HttpServletRequest request, HttpServletResponse response, Model model) {
        // SECURITY: the page holds a one-time link; no browser or proxy may keep a copy (run 23 review).
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        // A 503 (a service cannot be reached) goes to ServiceErrorHandler's "try again later" page.
        ExportLink link = authClient.requestExport(token);
        model.addAttribute("link", "/exports/" + link.downloadToken());
        model.addAttribute("expiresAt", link.expiresAt());
        return "account-export";
    }

    /**
     * Downloads the export once. No sign-in needed: the link's token is the protection.
     *
     * @param downloadToken the secret part of the link (from the path)
     * @return the JSON file as an attachment named gameflix-export.json
     */
    // @GetMapping: handles GET. @PathVariable: takes {downloadToken} from the URL.
    @GetMapping("/exports/{downloadToken}")
    public ResponseEntity<byte[]> download(@PathVariable String downloadToken) {
        byte[] file = authClient.downloadExport(downloadToken);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"gameflix-export.json\"")
                // SECURITY: personal data: never cached, and never read as anything but JSON (run 23 review).
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(file);
    }

    /**
     * The link was already used, has expired, or never existed.
     *
     * @param gone     Auth's 410
     * @param response the response, given status 410
     * @return {@code export-gone}
     */
    // @ExceptionHandler: runs for this exception thrown by this controller (before the shared advice).
    @ExceptionHandler(HttpClientErrorException.Gone.class)
    public String linkGone(HttpClientErrorException.Gone gone, HttpServletResponse response) {
        response.setStatus(HttpStatus.GONE.value());
        return "export-gone";
    }
}
