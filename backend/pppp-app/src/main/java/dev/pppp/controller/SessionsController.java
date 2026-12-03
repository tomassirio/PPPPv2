package dev.pppp.controller;

import dev.pppp.repository.CartridgeRepository;
import dev.pppp.security.CurrentUser;
import dev.pppp.service.PlayerSessionsService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin: a player's Game Boy session and files, closing it, and downloading their save. */
@RestController
@RequestMapping("/api/v1/admin/sessions")
public class SessionsController {
    private final PlayerSessionsService sessions;

    public SessionsController(PlayerSessionsService sessions) {
        this.sessions = sessions;
    }

    /** One player's session and files (the admin player page). */
    @GetMapping("/{userId}")
    public PlayerSessionsService.PlayerSession one(@PathVariable String userId) {
        return sessions.of(userId.toLowerCase(Locale.ROOT));
    }

    /** Parks the console and shuts it down; 404 when none is in memory. */
    @PostMapping("/{userId}/close")
    public ResponseEntity<Void> close(@PathVariable String userId, Authentication auth) {
        sessions.close(CurrentUser.id(auth), userId.toLowerCase(Locale.ROOT));
        return ResponseEntity.noContent().build();
    }

    /** A copy of their game as it is now, into the save history; 404 when no console is in memory, 409 while linked. */
    @PostMapping("/{userId}/snapshot")
    public ResponseEntity<Void> snapshot(@PathVariable String userId, Authentication auth) {
        sessions.snapshot(CurrentUser.id(auth), userId.toLowerCase(Locale.ROOT));
        return ResponseEntity.noContent().build();
    }

    /** Their save history, newest first: {stamp, at}. */
    @GetMapping("/{userId}/history")
    public List<CartridgeRepository.Snapshot> history(@PathVariable String userId) {
        return sessions.history(userId.toLowerCase(Locale.ROOT));
    }

    /** Closes their console and puts that copy back; 404 for no such copy, 409 when the console would not close. */
    @PostMapping("/{userId}/history/{stamp}/restore")
    public ResponseEntity<Void> restore(@PathVariable String userId, @PathVariable String stamp, Authentication auth) {
        sessions.restore(CurrentUser.id(auth), userId.toLowerCase(Locale.ROOT), stamp);
        return ResponseEntity.noContent().build();
    }

    /** The player's in-game save (.sav) as a download; 404 before their first save. */
    @GetMapping("/{userId}/save")
    public ResponseEntity<byte[]> save(@PathVariable String userId) throws IOException {
        Path p = sessions.save(userId.toLowerCase(Locale.ROOT));
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(userId.replaceAll("[^A-Za-z0-9._-]", "_") + "-" + p.getFileName()).build().toString())
                .body(Files.readAllBytes(p));
    }
}
