package dev.pppp.service;

import dev.pppp.exception.NotFoundException;
import dev.pppp.service.worker.ConsoleRouter;
import dev.pppp.repository.CartridgeRepository;
import dev.pppp.repository.PlayerRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * A player's Game Boy for the admin player page: whether a console is in memory (RUNNING, IDLE: parked and about to
 * shut down, PAUSED: could not be parked, or CLOSED), when they last did something and when it will be shut down, and
 * their two files on disk: the game's own save (.sav, written when they save in the game) and the parked state (.state, where they resume).
 */
@Service
public class PlayerSessionsService {
    /** A file on disk: its size in bytes and when it was last written (epoch ms). */
    public record FileInfo(long size, long modified) {}

    public record PlayerSession(String userId, String cartridgeId, String state, String linkedWith, Long lastActive,
                                Long closesAt, FileInfo save, FileInfo snapshot) {}

    private final ConsoleRouter consoles;
    private final PlayerRepository players;
    private final CartridgeRepository files;
    private final ChatService chat;

    public PlayerSessionsService(ConsoleRouter consoles, PlayerRepository players, CartridgeRepository files,
                                 ChatService chat) {
        this.consoles = consoles;
        this.players = players;
        this.files = files;
        this.chat = chat;
    }

    /** One player's Game Boy (CLOSED when no console is in memory). */
    public PlayerSession of(String id) {
        PlayerConsoles.Session s = consoles.sessions().stream().filter(x -> x.userId().equals(id)).findFirst().orElse(null);
        String game = s != null ? s.cartridgeId() : players.game(id);
        return new PlayerSession(id, game, s != null ? s.state() : "CLOSED", s == null ? null : s.linkedWith(),
                s == null ? null : s.lastActive(), s == null ? null : s.closesAt(),
                game == null ? null : info(files.playerBatterySave(id, game)),
                game == null ? null : info(files.playerState(id, game)));
    }

    /**
     * Parks the player's console and shuts it down now. NotFoundException when none is in memory; IllegalStateException
     * when it stays (its state could not be parked, or they came back meanwhile).
     */
    public void close(String adminId, String userId) {
        if (!consoles.close(userId)) {
            if (!consoles.running().contains(userId)) throw new NotFoundException("No console running for " + userId);
            throw new IllegalStateException("Could not close it: its state could not be saved, or the player just came back");
        }
        chat.postAdmin(adminId + " closed the Game Boy of " + userId);
    }

    /**
     * Adds a copy of their game as it is now to the save history (PlayerConsoles.snapshot). NotFoundException when no
     * console is in memory; IllegalStateException while linked or when its state could not be saved.
     */
    public void snapshot(String adminId, String userId) {
        if (!consoles.running().contains(userId)) throw new NotFoundException("No console running for " + userId);
        if (!consoles.snapshot(userId)) throw new IllegalStateException("Could not save their Game Boy's state");
        chat.postAdmin(adminId + " saved the Game Boy of " + userId + " to its history");
    }

    /** The player's save history (PlayerConsoles.snapshot), newest first; empty without a game. */
    public List<CartridgeRepository.Snapshot> history(String userId) {
        String game = players.game(userId);
        return game == null ? List.of() : files.history(userId, game);
    }

    /**
     * Closes the player's console (if in memory) and puts that history copy back; what it replaces goes to the history
     * first. NotFoundException for no such copy, IllegalStateException when the console would not close.
     */
    public void restore(String adminId, String userId, String stamp) {
        String game = players.game(userId);
        if (game == null) throw new NotFoundException("No game for " + userId);
        if (consoles.running().contains(userId) && !consoles.close(userId))
            throw new IllegalStateException("Could not close their Game Boy: its state could not be saved, or they just came back");
        // ponytail: a player opening /play between the close and the copy boots the old files; reopen fixes it.
        if (!files.restore(userId, game, stamp, consoles.history())) throw new NotFoundException("No such copy: " + stamp);
        chat.postAdmin(adminId + " restored the Game Boy of " + userId + " to " + stamp + " UTC");
    }

    /** The player's in-game save file. NotFoundException without a game or before their first save. */
    public Path save(String userId) {
        String game = players.game(userId);
        Path p = game == null ? null : files.playerBatterySave(userId, game);
        if (p == null || !Files.isRegularFile(p)) throw new NotFoundException("No save for " + userId);
        return p;
    }

    private static FileInfo info(Path p) {
        try {
            return Files.isRegularFile(p) ? new FileInfo(Files.size(p), Files.getLastModifiedTime(p).toMillis()) : null;
        } catch (IOException e) {
            return null;
        }
    }
}
