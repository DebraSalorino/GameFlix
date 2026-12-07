package com.gameflix.web;

import com.gameflix.web.dto.ProfileInfo;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

/**
 * What every page does when a service call fails, plus the "signed in?" flag every page's
 * navigation bar needs.
 *
 * <p>Where it sits: around all page controllers. When a client ({@link AuthClient},
 * {@link CatalogClient}, {@link SubscriptionClient}) throws and the page controller does not
 * handle that case itself, Spring calls the matching method here.
 *
 * <p>Satisfies docs/SPEC.md section 8 ("Any 401 from a service clears the cookie and redirects to
 * /login?expired. Any 5xx or connection failure renders error.html with a plain message and a link
 * home. Do this in one @ControllerAdvice") and assignment requirement A-08.
 */
// @ControllerAdvice: the @ExceptionHandler and @ModelAttribute methods here apply to every controller.
@ControllerAdvice
public class ServiceErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(ServiceErrorHandler.class);

    private final TokenCookie tokenCookie;
    private final ProfileCheck profileCheck;

    /**
     * @param tokenCookie  reads and clears the sign-in cookie
     * @param profileCheck finds the selected profile for the navigation bar (run 10)
     */
    public ServiceErrorHandler(TokenCookie tokenCookie, ProfileCheck profileCheck) {
        this.tokenCookie = tokenCookie;
        this.profileCheck = profileCheck;
    }

    /**
     * Adds {@code signedIn} to every page's model, so the navigation bar can show "Sign in" or
     * "Account / Sign out".
     *
     * @param request the browser's request
     * @return true when the sign-in cookie is present
     */
    // @ModelAttribute("signedIn"): Spring calls this before every page controller method and puts
    // the result into the model under that name.
    @ModelAttribute("signedIn")
    public boolean signedIn(HttpServletRequest request) {
        return tokenCookie.read(request) != null;
    }

    /**
     * Adds {@code currentProfile} (name and avatar of the selected profile, or null) to every page,
     * for the navigation bar (docs/SPEC-R2.md section 8.2).
     *
     * @param request the browser's request
     * @return the selected profile, or null
     */
    @ModelAttribute("currentProfile")
    public ProfileInfo currentProfile(HttpServletRequest request) {
        // Only pages (GET) show a navigation bar; form posts end in a redirect, so skip the calls.
        if (!"GET".equals(request.getMethod())) {
            return null;
        }
        return profileCheck.selectedProfile(tokenCookie.read(request));
    }

    /**
     * Any service answered 401: the token is missing, expired or invalid.
     *
     * @param response the response, which will carry the cookie-clearing header
     * @return a redirect to the login page with the "session expired" notice
     */
    // @ExceptionHandler: runs when this exception type reaches Spring from any page controller.
    @ExceptionHandler(HttpClientErrorException.Unauthorized.class)
    public String handleUnauthorized(HttpServletResponse response) {
        // SECURITY: forget the rejected token, then ask the user to sign in again.
        tokenCookie.clear(response);
        return "redirect:/login?expired";
    }

    /**
     * A service answered 5xx, or could not be reached at all (connection refused, timeout).
     *
     * @param ex       the failure (logged for the developer, never shown)
     * @param request  the browser's request
     * @param response the response, whose status becomes 503
     * @param model    the page's data
     * @return the {@code error} template with a plain message and a link home
     */
    @ExceptionHandler({HttpServerErrorException.class, ResourceAccessException.class})
    public String handleServiceDown(RestClientException ex, HttpServletRequest request,
                                    HttpServletResponse response, Model model) {
        log.warn("A service is unavailable: {}", ex.getClass().getSimpleName());
        response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        model.addAttribute("signedIn", signedIn(request));
        model.addAttribute("message", "GameFlix cannot reach one of its services right now. Please try again in a moment.");
        return "error";
    }

    /**
     * A service answered 404 to a request the page did not expect to fail (for example a game id
     * typed into the address bar that does not exist or is hidden).
     *
     * @param request  the browser's request
     * @param response the response, whose status becomes 404
     * @param model    the page's data
     * @return the {@code error} template
     */
    @ExceptionHandler(HttpClientErrorException.NotFound.class)
    public String handleNotFound(HttpServletRequest request, HttpServletResponse response, Model model) {
        response.setStatus(HttpStatus.NOT_FOUND.value());
        model.addAttribute("signedIn", signedIn(request));
        model.addAttribute("message", "We could not find that page.");
        return "error";
    }

    /**
     * Any other failed service call (another 4xx, or an answer that could not be read).
     *
     * @param ex       the failure (logged for the developer, never shown)
     * @param request  the browser's request
     * @param response the response, whose status becomes 502
     * @param model    the page's data
     * @return the {@code error} template
     */
    @ExceptionHandler(RestClientException.class)
    public String handleOtherServiceError(RestClientException ex, HttpServletRequest request,
                                          HttpServletResponse response, Model model) {
        log.warn("Unexpected answer from a service: {}", ex.getClass().getSimpleName());
        response.setStatus(HttpStatus.BAD_GATEWAY.value());
        model.addAttribute("signedIn", signedIn(request));
        model.addAttribute("message", "Something went wrong. Please try again.");
        return "error";
    }

    /**
     * A sign-in or registration is over its rate limit (docs/SPEC-R2.md section 5).
     *
     * @param ex       the refusal, with the minutes left
     * @param request  the browser's request
     * @param response the response, whose status becomes 429
     * @param model    the page's data
     * @return the {@code too-many-attempts} template
     */
    @ExceptionHandler(TooManyAttemptsException.class)
    public String handleTooManyAttempts(TooManyAttemptsException ex, HttpServletRequest request,
                                        HttpServletResponse response, Model model) {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        model.addAttribute("signedIn", signedIn(request));
        model.addAttribute("minutes", ex.getMinutes());
        return "too-many-attempts";
    }
}
