package com.gameflix.web;

import com.gameflix.web.dto.AdminGameDetail;
import com.gameflix.web.dto.ApiError;
import com.gameflix.web.dto.TierEntry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpClientErrorException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The administrator's catalog pages: {@code /admin}, the game list, creating a game, and a game's
 * page (edit, Publish / Archive / Draft, Delist, tier schedule).
 *
 * <p>Where it sits: browser → <b>AdminPageController</b> → {@link CatalogClient} → Catalog's
 * {@code /api/v1/admin/**}. Only an administrator sees these pages; anyone else gets the 404 page
 * (docs/SPEC-R2.md section 8.3): {@link AdminInterceptor} checks that before any method here runs.
 * Catalog checks the role again for every call (rule E-7).
 *
 * <p>Satisfies docs/SPEC-R2.md sections 6.6 and 8.3 (REQ-ADM-001 to 003, 007 to 016).
 */
// @Controller: the methods return template names (or "redirect:...").
@Controller
public class AdminPageController {

    // How date-times are typed into and shown in the forms: "2026-12-31T00:00", in UTC.
    private static final DateTimeFormatter FORM_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    // The labels of the plain text fields, in form order (run 20 review: no nested ternary).
    private static final Map<String, String> FIELD_LABELS = new LinkedHashMap<>();

    static {
        FIELD_LABELS.put("title", "Title");
        FIELD_LABELS.put("slug", "Slug (lower-case words joined by hyphens)");
        FIELD_LABELS.put("shortDescription", "Short description");
        FIELD_LABELS.put("publisher", "Publisher");
        FIELD_LABELS.put("developer", "Developer");
        FIELD_LABELS.put("coverImage", "Cover image URL");
    }

    // The regions a game can be offered in.
    private static final List<String> REGIONS = List.of("US", "EU", "UK");

    private final CatalogClient catalogClient;
    private final TokenCookie tokenCookie;
    private final Clock clock;

    /**
     * @param catalogClient calls Catalog's administrator endpoints
     * @param tokenCookie   reads the sign-in cookie
     * @param clock         decides which tier entries are still in the future
     */
    public AdminPageController(CatalogClient catalogClient, TokenCookie tokenCookie, Clock clock) {
        this.catalogClient = catalogClient;
        this.tokenCookie = tokenCookie;
        this.clock = clock;
    }

    /**
     * The administration home page.
     *
     * @return {@code admin/index}, a redirect to sign in, or the 404 page
     */
    // @GetMapping: handles GET for this path.
    @GetMapping("/admin")
    public String index(HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        return "admin/index";
    }

    /**
     * Every game in every status, newest first.
     *
     * @param page the page, from 0
     * @return {@code admin/games}
     */
    // @RequestParam(defaultValue): the query parameter is optional.
    @GetMapping("/admin/games")
    public String games(@RequestParam(defaultValue = "0") int page, HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        model.addAttribute("games", catalogClient.adminListGames(token, page));
        return "admin/games";
    }

    /**
     * The empty form for a new game.
     *
     * @return {@code admin/game-form}
     */
    @GetMapping("/admin/games/new")
    public String newGameForm(HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        Map<String, Object> form = new HashMap<>();
        form.put("genres", List.of());
        form.put("permittedRegions", REGIONS);
        form.put("initialTier", "1");
        addFormModel(model, form, null, Map.of());
        return "admin/game-form";
    }

    /**
     * Creates a game (DRAFT) from the form.
     *
     * @return a redirect to the new game's page, or the form again with the errors
     */
    // @PostMapping: handles POST. Every field arrives as a form parameter.
    @PostMapping("/admin/games")
    public String createGame(@RequestParam Map<String, String> fields,
                             @RequestParam(required = false) List<String> genres,
                             @RequestParam(required = false) List<String> permittedRegions,
                             HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        Map<String, Object> form = formFrom(fields, genres, permittedRegions);
        // Dates typed in the wrong format are reported under their own fields (run 20 review).
        Map<String, String> dateErrors = dateErrors(form);
        if (!dateErrors.isEmpty()) {
            addFormModel(model, form, null, dateErrors);
            return "admin/game-form";
        }
        try {
            AdminGameDetail created = catalogClient.adminCreateGame(token, bodyFrom(form, true));
            return "redirect:/admin/games/" + created.gameId() + "?created";
        } catch (HttpClientErrorException.BadRequest | HttpClientErrorException.Conflict refused) {
            addFormModel(model, form, refused, Map.of());
            return "admin/game-form";
        }
    }

    /**
     * A game's page: the edit form, the status buttons, Delist and the tier schedule.
     *
     * @param gameId the game (from the path)
     * @return {@code admin/game}
     */
    // @PathVariable: takes {gameId} from the URL.
    @GetMapping("/admin/games/{gameId}")
    public String game(@PathVariable Long gameId, HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        AdminGameDetail game = catalogClient.adminGetGame(token, gameId);
        addGameModel(model, game, formFrom(game), null, Map.of());
        return "admin/game";
    }

    /**
     * Saves the edit form.
     *
     * @param gameId the game
     * @return a redirect to the game's page, or the page again with the errors
     */
    @PostMapping("/admin/games/{gameId}")
    public String updateGame(@PathVariable Long gameId, @RequestParam Map<String, String> fields,
                             @RequestParam(required = false) List<String> genres,
                             @RequestParam(required = false) List<String> permittedRegions,
                             HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        Map<String, Object> form = formFrom(fields, genres, permittedRegions);
        Map<String, String> dateErrors = dateErrors(form);
        if (!dateErrors.isEmpty()) {
            addGameModel(model, catalogClient.adminGetGame(token, gameId), form, null, dateErrors);
            return "admin/game";
        }
        try {
            catalogClient.adminUpdateGame(token, gameId, bodyFrom(form, false));
            return "redirect:/admin/games/" + gameId + "?saved";
        } catch (HttpClientErrorException.BadRequest | HttpClientErrorException.Conflict refused) {
            addGameModel(model, catalogClient.adminGetGame(token, gameId), form, refused, Map.of());
            return "admin/game";
        }
    }

    /**
     * Publish, Archive or back to Draft.
     *
     * @param gameId the game
     * @param status DRAFT, PUBLISHED or ARCHIVED
     * @return a redirect to the game's page
     */
    @PostMapping("/admin/games/{gameId}/status")
    public String changeStatus(@PathVariable Long gameId, @RequestParam String status, HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        catalogClient.adminChangeStatus(token, gameId, status);
        return "redirect:/admin/games/" + gameId + "?statusChanged";
    }

    /**
     * Delist: the license ends now.
     *
     * @param gameId  the game
     * @param confirm "yes" when the confirmation box was ticked
     * @return a redirect to the game's page
     */
    @PostMapping("/admin/games/{gameId}/delist")
    public String delist(@PathVariable Long gameId, @RequestParam(required = false) String confirm,
                         HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        // Delisting cannot be undone by a click: the box "I understand ..." must be ticked (run 20 review).
        if (!"yes".equals(confirm)) {
            return "redirect:/admin/games/" + gameId + "?delistNeedsConfirm";
        }
        catalogClient.adminDelist(token, gameId);
        return "redirect:/admin/games/" + gameId + "?delisted";
    }

    /**
     * Adds a future tier change.
     *
     * @param gameId        the game
     * @param tierRank      1 to 3
     * @param effectiveFrom "2027-01-15T00:00" (UTC)
     * @return a redirect to the game's page with a notice
     */
    @PostMapping("/admin/games/{gameId}/tier-schedule")
    public String addTierEntry(@PathVariable Long gameId, @RequestParam int tierRank, @RequestParam String effectiveFrom,
                               HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            catalogClient.adminAddTierEntry(token, gameId, tierRank, parseFormDateTime(effectiveFrom, "effectiveFrom"));
        } catch (HttpClientErrorException.BadRequest | IllegalArgumentException refused) {
            return "redirect:/admin/games/" + gameId + "?tierError";
        }
        return "redirect:/admin/games/" + gameId + "?tierAdded";
    }

    /**
     * Changes a future tier change.
     *
     * @param entryId       the entry
     * @param gameId        its game (for the redirect)
     * @param tierRank      1 to 3
     * @param effectiveFrom the new moment (UTC)
     * @return a redirect to the game's page with a notice
     */
    @PostMapping("/admin/tier-schedule/{entryId}")
    public String updateTierEntry(@PathVariable Long entryId, @RequestParam Long gameId, @RequestParam int tierRank,
                                  @RequestParam String effectiveFrom, HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            catalogClient.adminUpdateTierEntry(token, entryId, tierRank, parseFormDateTime(effectiveFrom, "effectiveFrom"));
        } catch (HttpClientErrorException.BadRequest | HttpClientErrorException.Conflict | IllegalArgumentException refused) {
            return "redirect:/admin/games/" + gameId + "?tierError";
        }
        return "redirect:/admin/games/" + gameId + "?tierSaved";
    }

    /**
     * Removes a future tier change.
     *
     * @param entryId the entry
     * @param gameId  its game (for the redirect)
     * @return a redirect to the game's page with a notice
     */
    @PostMapping("/admin/tier-schedule/{entryId}/delete")
    public String deleteTierEntry(@PathVariable Long entryId, @RequestParam Long gameId, HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            catalogClient.adminDeleteTierEntry(token, entryId);
        } catch (HttpClientErrorException.Conflict alreadyInEffect) {
            return "redirect:/admin/games/" + gameId + "?tierError";
        }
        return "redirect:/admin/games/" + gameId + "?tierDeleted";
    }

    /**
     * The submitted form, kept as typed so it can be shown again with errors.
     *
     * @param fields           the single-value fields
     * @param genres           the ticked genres, possibly none
     * @param permittedRegions the ticked regions, possibly none
     * @return field name → value
     */
    private static Map<String, Object> formFrom(Map<String, String> fields, List<String> genres,
                                                List<String> permittedRegions) {
        Map<String, Object> form = new HashMap<>(fields);
        // An unticked group of checkboxes sends nothing at all: treat it as an empty list.
        List<String> genreList = List.of();
        if (genres != null) {
            genreList = genres;
        }
        List<String> regionList = List.of();
        if (permittedRegions != null) {
            regionList = permittedRegions;
        }
        form.put("genres", genreList);
        form.put("permittedRegions", regionList);
        return form;
    }

    /**
     * A game's current values in the form's shape.
     *
     * @param game the game
     * @return field name → value
     */
    private static Map<String, Object> formFrom(AdminGameDetail game) {
        Map<String, Object> form = new HashMap<>();
        form.put("title", game.title());
        form.put("slug", game.slug());
        form.put("shortDescription", game.shortDescription());
        form.put("longDescription", game.longDescription());
        form.put("publisher", game.publisher());
        form.put("developer", game.developer());
        form.put("releaseDate", game.releaseDate().toString());
        form.put("coverImage", game.coverImage());
        form.put("genres", game.genres());
        form.put("permittedRegions", game.permittedRegions());
        form.put("licenseStart", FORM_DATE_TIME.format(game.licenseStart().atZone(ZoneOffset.UTC)));
        form.put("licenseEnd", FORM_DATE_TIME.format(game.licenseEnd().atZone(ZoneOffset.UTC)));
        return form;
    }

    /**
     * Checks the two license date-times before anything is sent to Catalog.
     *
     * @param form the submitted form
     * @return field name → message, for each date in the wrong format (empty when both are fine)
     */
    private static Map<String, String> dateErrors(Map<String, Object> form) {
        Map<String, String> errors = new HashMap<>();
        for (String field : List.of("licenseStart", "licenseEnd")) {
            try {
                parseFormDateTime((String) form.get(field), field);
            } catch (IllegalArgumentException badDate) {
                errors.put(field, badDate.getMessage());
            }
        }
        return errors;
    }

    /**
     * The JSON body Catalog expects, from the form.
     *
     * @param form        the submitted form
     * @param withTier    true when creating (the initial tier is sent)
     * @return field name → value (the dates were checked by {@link #dateErrors} first)
     */
    private static Map<String, Object> bodyFrom(Map<String, Object> form, boolean withTier) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (String field : List.of("title", "slug", "shortDescription", "longDescription", "publisher", "developer",
                "releaseDate", "coverImage")) {
            body.put(field, form.get(field));
        }
        body.put("genres", form.get("genres"));
        body.put("permittedRegions", form.get("permittedRegions"));
        body.put("licenseStart", parseFormDateTime((String) form.get("licenseStart"), "licenseStart").toString());
        body.put("licenseEnd", parseFormDateTime((String) form.get("licenseEnd"), "licenseEnd").toString());
        if (withTier) {
            body.put("initialTier", form.get("initialTier"));
        }
        return body;
    }

    /**
     * @param text  "2026-12-31T00:00" from a datetime-local input, read as UTC
     * @param field the field's name, for the error
     * @return the moment
     * @throws IllegalArgumentException with a short message when the text is missing or malformed
     */
    private static Instant parseFormDateTime(String text, String field) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Enter a date and time");
        }
        try {
            return LocalDateTime.parse(text, FORM_DATE_TIME).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException wrongFormat) {
            throw new IllegalArgumentException("Use the format 2026-12-31T00:00");
        }
    }

    /**
     * Puts the form, its errors and the choices (genres, regions) into the model.
     *
     * @param model       the page's data
     * @param form        the form's values
     * @param refused     Catalog's 400 or 409, or null
     * @param extraErrors errors found here (for example a malformed date), by field
     */
    private void addFormModel(Model model, Map<String, Object> form, HttpClientErrorException refused,
                              Map<String, String> extraErrors) {
        Map<String, String> fieldErrors = new HashMap<>(extraErrors);
        String formError = null;
        if (refused != null) {
            ApiError error = refused.getResponseBodyAs(ApiError.class);
            formError = "That did not work. Please check the form.";
            if (error != null && error.message() != null) {
                formError = error.message();
            }
            if (error != null && error.errors() != null) {
                fieldErrors.putAll(error.errors());
            }
        }
        if (formError == null && !fieldErrors.isEmpty()) {
            formError = "Please check the form.";
        }
        model.addAttribute("form", form);
        model.addAttribute("formError", formError);
        model.addAttribute("fieldErrors", fieldErrors);
        model.addAttribute("fieldLabels", FIELD_LABELS);
        model.addAttribute("genreChoices", catalogClient.listGenres());
        model.addAttribute("regionChoices", REGIONS);
    }

    /**
     * Puts a game, its form and the schedule into the model, with which entries are still ahead.
     *
     * @param model       the page's data
     * @param game        the game
     * @param form        the form's values
     * @param refused     Catalog's 400 or 409, or null
     * @param extraErrors errors found here, by field
     */
    private void addGameModel(Model model, AdminGameDetail game, Map<String, Object> form,
                              HttpClientErrorException refused, Map<String, String> extraErrors) {
        addFormModel(model, form, refused, extraErrors);
        model.addAttribute("game", game);
        // The game's cover beside the title (run 37): the cover file or a generated cover.
        model.addAttribute("adminCover", game == null ? null : CoverResolver.cover(game.slug(), game.coverImage()));
        // Entry ids that have not taken effect yet: only these can be changed or removed.
        List<Long> futureEntries = new ArrayList<>();
        Instant now = clock.instant();
        for (TierEntry entry : game.tierSchedule()) {
            if (entry.effectiveFrom().isAfter(now)) {
                futureEntries.add(entry.entryId());
            }
        }
        model.addAttribute("futureEntries", futureEntries);
        model.addAttribute("formDateTime", FORM_DATE_TIME.withZone(ZoneOffset.UTC));
    }
}
