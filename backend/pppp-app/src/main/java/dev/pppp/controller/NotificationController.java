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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * The player's email settings (Settings › Other): the weekly report, sent to their sign-in address (the user id).
 * The unsubscribe link in each mail works signed out, with the token the mail carries (GET from the footer, POST from
 * a mail client's one-click List-Unsubscribe).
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

    @RequestMapping(path = "/api/v1/public/unsubscribe", method = {RequestMethod.GET, RequestMethod.POST},
            produces = MediaType.TEXT_HTML_VALUE)
    String unsubscribe(@RequestParam("u") String user, @RequestParam("t") String token) {
        if (!tokens.valid(user, token)) throw new ForbiddenException("That unsubscribe link is not valid");
        repo.subscribe(user, false);
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\">"
                + "<title>Unsubscribed</title></head><body style=\"font-family:Helvetica,Arial,sans-serif;max-width:480px;"
                + "margin:48px auto;padding:0 16px;\"><h1>Done</h1><p>You won't get the weekly report at "
                + HtmlUtils.htmlEscape(user) + " any more.</p><p>Changed your mind? Turn it back on in "
                + "<a href=\"/play\">Settings › Other</a>.</p></body></html>";
    }
}
