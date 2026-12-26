package dev.pppp.service.worker;

import dev.pppp.emulator.Button;
import dev.pppp.exception.ConsolesFullException;
import dev.pppp.exception.ForbiddenException;
import dev.pppp.exception.NotFoundException;
import dev.pppp.exception.RateLimitedException;
import dev.pppp.service.PlayerConsoles;
import dev.pppp.service.game.AaaaCalls;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.service.game.Dance;
import dev.pppp.service.game.Ghosts;
import dev.pppp.service.game.ProgressTracker;
import java.util.List;
import java.util.function.BiConsumer;
import dev.pppp.service.game.PokecenterDig;
import dev.pppp.service.game.WonderTrade;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Runs one brain call against the consoles in this process (a worker's, or everything with pppp.workers.role=all).
 * Each op is the method brain code called before the split; a failure comes back as the status the API gives it.
 */
@Service
public class WorkerOps {
    private static final Logger log = LoggerFactory.getLogger(WorkerOps.class);
    /** Status for ConsolesFullException: the brain rethrows it as that, not as a plain 409. */
    static final int FULL = 503;

    private final PlayerConsoles consoles;
    private final PokecenterDig dig;
    private final Dance dance;
    private final WonderTrade wonder;
    private final AaaaCalls calls;
    /** Who looks at each console, by kind: "play" (their /play screen), "watch" (spectators, admins), "audio". */
    private final Map<String, Set<String>> wants = new ConcurrentHashMap<>();
    private final Screens screens;
    private final Ghosts ghosts;
    private final ProgressTracker tracker;
    /** Where a network cable's messages go (WorkerClient: to the brain, which relays them to the peer's worker). */
    private volatile BiConsumer<String, byte[]> cableOut = (user, m) -> {};
    private final ObjectMapper json = new ObjectMapper();

    public WorkerOps(PlayerConsoles consoles, PokecenterDig dig, Dance dance, WonderTrade wonder, AaaaCalls calls,
                     Screens screens, Ghosts ghosts, ProgressTracker tracker) {
        this.ghosts = ghosts;
        this.tracker = tracker;
        this.screens = screens;
        if (consoles != null) consoles.screens(this::watched); // the unwatched sweep parks a console nobody plays on
        this.consoles = consoles;
        this.dig = dig;
        this.dance = dance;
        this.wonder = wonder;
        this.calls = calls;
    }

    public void cableOut(BiConsumer<String, byte[]> out) {
        this.cableOut = out;
    }

    /**
     * Reconnected to the brain: who watches what is the brain's to say again (its hello resends it), so a console
     * nobody watches after a brain restart is paused as unwatched instead of running on.
     */
    public void forgetWants() {
        for (String user : List.copyOf(wants.keySet())) {
            wants.remove(user);
            if (screens != null) screens.want(user, false);
        }
    }

    /** The player has their /play screen open somewhere. */
    public boolean watched(String userId) {
        return wants(userId, "play");
    }

    public boolean wants(String userId, String kind) {
        Set<String> k = wants.get(userId);
        return k != null && k.contains(kind);
    }

    public Wire.Reply run(Wire.Call call) {
        try {
            return new Wire.Reply(call.id(), true, value(call.op(), call.user(), call.args() == null ? Map.of() : call.args()), 0, null);
        } catch (IllegalArgumentException e) {
            return fail(call, 400, e);
        } catch (ForbiddenException e) {
            return fail(call, 403, e);
        } catch (NotFoundException e) {
            return fail(call, 404, e);
        } catch (ConsolesFullException e) {
            return fail(call, FULL, e);
        } catch (IllegalStateException e) {
            return fail(call, 409, e);
        } catch (RateLimitedException e) {
            return fail(call, 429, e);
        } catch (RuntimeException e) {
            log.warn("Worker op {} failed", call.op(), e);
            return fail(call, 500, e);
        }
    }

    private static Wire.Reply fail(Wire.Call call, int status, RuntimeException e) {
        return new Wire.Reply(call.id(), false, null, status, e.getMessage());
    }

    private Object value(String op, String user, Map<String, Object> a) {
        switch (op) {
            case "open" -> consoles.open(user);
            case "leave" -> consoles.leave(user);
            case "touch" -> consoles.touch(user);
            case "releaseAll" -> consoles.releaseAll(user);
            case "discard" -> consoles.discard(user);
            case "reset" -> consoles.reset(user);
            case "idle" -> consoles.idle(user);
            case "close" -> {
                return consoles.close(user);
            }
            case "snapshot" -> {
                return consoles.snapshot(user);
            }
            case "hold" -> consoles.hold(user, Button.valueOf((String) a.get("button")), (Boolean) a.get("down"));
            case "press" -> consoles.press(user, (String) a.get("command"), number(a, "repeat").intValue());
            case "pin" -> consoles.pin(user, (Boolean) a.get("on"));
            case "setSpeed" -> consoles.setSpeed(user, number(a, "speed").doubleValue());
            case "pickSprite" -> consoles.pickSprite(user, (String) a.get("key"), (String) a.get("color"));
            case "link" -> consoles.link(user, (String) a.get("peer"));
            case "cableEnd" -> {
                return consoles.cableEnd(user);
            }
            case "plugNetwork" -> consoles.plugNetwork(user, (String) a.get("peer"),
                    new PlayerConsoles.CableEnd((String) a.get("sprite"), (String) a.get("color")), m -> cableOut.accept(user, m));
            case "unlink" -> {
                return consoles.unlink(user);
            }
            case "readBytes" -> {
                return consoles.readBytes(user, number(a, "address").intValue(), number(a, "length").intValue());
            }
            case "sessions" -> {
                return consoles.sessions();
            }
            case "history" -> {
                return consoles.history();
            }
            case "status" -> {
                if (!consoles.running().contains(user)) return null;
                return new ConsoleStatus(consoles.isAwake(user), consoles.linkedWith(user), consoles.speed(user),
                        consoles.measuredSpeed(user), consoles.timing(user), consoles.serialBits(user));
            }
            case "watching" -> {
                String kind = (String) a.get("kind");
                if ((Boolean) a.get("on")) wants.computeIfAbsent(user, u -> ConcurrentHashMap.newKeySet()).add(kind);
                else wants.computeIfPresent(user, (u, k) -> {
                    k.remove(kind);
                    return k.isEmpty() ? null : k;
                });
                if (screens != null) screens.want(user, wants(user, "play") || wants(user, "watch"));
            }
            case "dance" -> dance.dance(user);
            case "forget" -> {
                if (Boolean.TRUE.equals(a.get("all"))) tracker.forget(user);
                else tracker.forgetStored(user);
            }
            case "spots" -> ghosts.apply(json.convertValue(a.get("marks"), new TypeReference<List<Ghosts.Mark>>() {}));
            case "wonderTrade" -> {
                return wonder.trade(user, number(a, "slot").intValue(), number(a, "species").intValue());
            }
            case "dig.blocker" -> {
                return dig.blocker(user);
            }
            case "dig.dig" -> {
                return dig.dig(user, (String) a.get("kind"));
            }
            case "dig.map" -> {
                return dig.map(user);
            }
            case "dig.atReceptionist" -> {
                return dig.atReceptionist(user, (String) a.get("kind"));
            }
            case "dig.openCableClub" -> {
                return dig.openCableClub(user);
            }
            case "dev.teleport" -> {
                return dig.teleport(user, (String) a.get("map"), number(a, "x").intValue(), number(a, "y").intValue());
            }
            case "dev.pokerus" -> {
                return dig.pokerus(user, number(a, "slot").intValue(), (String) a.get("state"));
            }
            case "dev.give" -> {
                @SuppressWarnings("unchecked") List<String> moves = (List<String>) a.get("moves");
                return dig.give(user, (String) a.get("species"), number(a, "level").intValue(), moves, Boolean.TRUE.equals(a.get("shiny")));
            }
            case "dev.oneHp" -> {
                return dig.oneHp(user);
            }
            case "dev.aaaaPlus" -> { // AAAA+ on, Red back on the summit, the player on the tile below him
                if (!consoles.aaaaPlus(user)) return "no console running";
                return dig.toRed(user);
            }
            case "dev.aaaaPlusPlus" -> { // AAAA++ on, Red back on the summit, the player on the tile below him
                if (!consoles.aaaaPlusPlus(user)) return "no console running";
                return dig.toRed(user);
            }
            case "dev.weaken" -> {
                return dig.weaken(user);
            }
            case "dev.call" -> {
                return calls.redo(user, (String) a.get("call"));
            }
            default -> throw new IllegalArgumentException("Unknown op " + op);
        }
        return null;
    }

    private static Number number(Map<String, Object> a, String key) {
        Object v = a.get(key);
        if (!(v instanceof Number n)) throw new IllegalArgumentException("Missing " + key);
        return n;
    }
}
