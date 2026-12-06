package dev.pppp.controller;

import dev.pppp.security.CurrentUser;
import dev.pppp.service.TerminalLogins;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Signing in the terminal client (TerminalLogins). The first two are anonymous: the terminal has no session yet. */
@RestController
class TerminalController {
    record Claim(String code, String secret) {}
    record Token(String token) {}
    record Approve(String code) {}

    private final TerminalLogins logins;

    TerminalController(TerminalLogins logins) {
        this.logins = logins;
    }

    @PostMapping("/api/v1/public/terminal/codes")
    TerminalLogins.Start start() {
        return logins.start();
    }

    /** 200 {token} once approved, 202 while waiting, 404 when expired. */
    @PostMapping("/api/v1/public/terminal/token")
    ResponseEntity<Token> claim(@RequestBody Claim body) {
        String token = logins.claim(body.code(), body.secret());
        return token == null ? ResponseEntity.accepted().build() : ResponseEntity.ok(new Token(token));
    }

    /** The /terminal page: signs that terminal in as the caller. */
    @PostMapping("/api/v1/terminal/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void approve(@RequestBody Approve body, Authentication auth) {
        logins.approve(CurrentUser.id(auth), body.code());
    }

    /** pppp logout: forgets the token it was called with. */
    @DeleteMapping("/api/v1/terminal/token")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest req) {
        String header = req.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) logins.revoke(header.substring(7).strip());
    }
}
