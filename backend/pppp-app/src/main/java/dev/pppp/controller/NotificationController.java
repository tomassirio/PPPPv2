package dev.pppp.controller;

import dev.pppp.exception.ForbiddenException;
import dev.pppp.repository.WeeklyMailRepository;
import dev.pppp.security.CurrentUser;
import dev.pppp.service.mail.UnsubscribeTokens;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * The player's email settings (Settings › Other): the weekly report, sent to their sign-in address (the user id).
 * The unsubscribe link in each mail works signed out, with the token the mail carries: GET (the footer) only shows a
 * confirm page, as mail scanners open links; POST (the page's button, or a mail client's one-click List-Unsubscribe)
 * unsubscribes.
 */
@RestController
class NotificationController {
    record Notifications(boolean weeklyEmail, String email) {}

    record Change(boolean weeklyEmail) {}

    private final WeeklyMailRepository repo;
    private final UnsubscribeTokens tokens;

    NotificationController(WeeklyMailRepository repo, UnsubscribeTokens tokens) {
        this.repo = repo;
        this.tokens = tokens;
    }

    @GetMapping("/api/v1/me/notifications")
    Notifications get(Authentication auth) {
        String id = CurrentUser.id(auth);
        return new Notifications(repo.subscribed(id), id);
    }

    @PutMapping("/api/v1/me/notifications")
    Notifications put(@RequestBody Change change, Authentication auth) {
        String id = CurrentUser.id(auth);
        repo.subscribe(id, change.weeklyEmail());
        return new Notifications(change.weeklyEmail(), id);
    }

    private static final String HEAD = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width\"><title>Weekly report</title></head>"
            + "<body style=\"font-family:Helvetica,Arial,sans-serif;max-width:480px;margin:48px auto;padding:0 16px;\">";

    @GetMapping(path = "/api/v1/public/unsubscribe", produces = MediaType.TEXT_HTML_VALUE)
    String confirm(@RequestParam("u") String user, @RequestParam("t") String token) {
        check(user, token);
        String u = HtmlUtils.htmlEscape(user);
        return HEAD + "<h1>Stop the weekly report?</h1><p>No more weekly report emails to " + u + ".</p>"
                + "<form method=\"post\" action=\"/api/v1/public/unsubscribe\"><input type=\"hidden\" name=\"u\" value=\"" + u + "\">"
                + "<input type=\"hidden\" name=\"t\" value=\"" + HtmlUtils.htmlEscape(token) + "\">"
                + "<button type=\"submit\">Stop these emails</button></form></body></html>";
    }

    @PostMapping(path = "/api/v1/public/unsubscribe", produces = MediaType.TEXT_HTML_VALUE)
    String unsubscribe(@RequestParam("u") String user, @RequestParam("t") String token) {
        check(user, token);
        repo.subscribe(user, false);
        return HEAD + "<h1>Done</h1><p>You won't get the weekly report at " + HtmlUtils.htmlEscape(user)
                + " any more.</p><p>Changed your mind? Turn it back on in <a href=\"/play\">Settings › Other</a>.</p>"
                + "</body></html>";
    }

    private void check(String user, String token) {
        if (!tokens.valid(user, token)) throw new ForbiddenException("That unsubscribe link is not valid");
    }
}
