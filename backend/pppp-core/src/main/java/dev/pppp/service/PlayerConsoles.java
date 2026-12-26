package dev.pppp.service;

import dev.pppp.config.Feature;
import dev.pppp.config.PpppProperties;
import dev.pppp.emulator.Button;
import dev.pppp.emulator.Bus;
import dev.pppp.emulator.EmulatorHost;
import dev.pppp.exception.ConsolesFullException;
import dev.pppp.repository.CartridgeRepository;
import dev.pppp.repository.PlayerRepository;
import dev.pppp.service.game.AaaaCalls;
import dev.pppp.service.game.BattleFoe;
import dev.pppp.service.game.CableClubRooms;
import dev.pppp.service.game.Credits;
import dev.pppp.service.game.Intro;
import dev.pppp.service.game.MoveLearning;
import dev.pppp.service.game.Ghosts;
import dev.pppp.service.game.PlayerPic;
import dev.pppp.service.game.PlayerSprites;
import dev.pppp.service.game.PokecenterDig;
import dev.pppp.service.game.AaaaPlus;
import dev.pppp.service.game.AaaaPlusPlus;
import dev.pppp.service.game.V1Red;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * One private Game Boy per player. A console boots when its player opens it (from the state parked on disk, if
 * any). Leaving (the last tab closes, {@link #leave}) keeps it running, so coming back within the hour finds the game
 * ready, but with no screen open for {@link #unwatched} (two minutes) it is paused and parked as below. Untouched (no
 * button, no activity ping) for {@link #inactivity} (an hour), with or without a tab open, it is paused and its state parked ({@link #idle}; open screens are told why, see {@link #onAway}); it stays in memory,
 * so Continue resumes it at once. Paused for {@link #grace} (a day), it is shut down; the next open boots it from the
 * parked state. A linked console stays: its link session has its own rules (LinkService). The game is picked once.
 */
@Service
public class PlayerConsoles {
    private static final Logger log = LoggerFactory.getLogger(PlayerConsoles.class);
    /** Commands waiting behind the one being pressed; more are dropped, so a held key cannot build a backlog. */
    private static final int MAX_PENDING = 3;
    /** A tap (a click, or Enter on a focused pad button): held this long, then released this long, in frames. */
    private static final int TAP_HOLD = 6, TAP_RELEASE = 2;

    private record Console(EmulatorHost host, String cartridgeId, ExecutorService presses, AtomicInteger pending) {}

    private final Map<String, Console> consoles = new ConcurrentHashMap<>();
    private final List<BiConsumer<String, int[]>> frameListeners = new CopyOnWriteArrayList<>();
    private final List<BiConsumer<String, short[]>> audioListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<String>> idleListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<String>> cutListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<String>> awayListeners = new CopyOnWriteArrayList<>();
    /** Told whenever the player does something on their console or page (ActivityService: daily active players). */
    private final List<Consumer<String>> activeListeners = new CopyOnWriteArrayList<>();
    /** Told how each battle ends on a Gold/Silver/Crystal console: "beaten", "lost" or "blackout" (AaaaCalls.battles). */
    private final List<BiConsumer<String, String>> battleListeners = new CopyOnWriteArrayList<>();
    /** Per running console without AAAA+ yet: turns it on in the running cartridge (AaaaPlus; a first win, dev). */
    private final Map<String, Runnable> aaaaPlusOn = new ConcurrentHashMap<>();
    /** Per running console without AAAA++ yet: turns it on in the running cartridge (AaaaPlusPlus; 11th AAAA+ win, dev). */
    private final Map<String, Runnable> aaaaPlusPlusOn = new ConcurrentHashMap<>();
    /** Whether a player has unlocked AAAA++ (11 AAAA+ wins); wired by ProgressTracker. */
    private volatile Predicate<String> plusPlusEligible = user -> false;
    private final List<BiConsumer<String, MoveLearning.Moment>> learnListeners = new CopyOnWriteArrayList<>();
    private final List<BiConsumer<String, BattleFoe.Reading>> foeListeners = new CopyOnWriteArrayList<>();
    /** When each player last did something (a button, or the browser's activity ping): userId -> epoch ms. */
    private final Map<String, Long> lastActive = new ConcurrentHashMap<>();
    /** Consoles parked since: userId -> epoch ms; set and cleared inside the consoles map's compute for that key. */
    private final Map<String, Long> idleSince = new ConcurrentHashMap<>();
    /** How long a parked console waits for its player before it is shut down. */
    private volatile Duration grace;
    /** How long a running console may go untouched before it is parked and shut down. */
    private volatile Duration inactivity;
    /** How long a running console may go with no screen open (its player's /play tab) before it is parked. */
    private volatile Duration unwatched;
    /** Whether the player has their screen open; the app plugs in /ws/screen. Until then every console counts as seen. */
    private volatile Predicate<String> watching = id -> true;
    /** Running consoles first found with no screen open: userId -> epoch ms. Only the sweep touches it. */
    private final Map<String, Long> unseenSince = new ConcurrentHashMap<>();
    /** Players whose arrow keys do nothing: linked, standing at the receptionist until they are in the link room. */
    private final Set<String> pinned = ConcurrentHashMap.newKeySet();
    private static final Set<Button> ARROWS = Set.of(Button.UP, Button.DOWN, Button.LEFT, Button.RIGHT);
    /** Link cables, one entry per end: userId -> the player at the other end. Changes are made holding it; reads
     * ({@link #linkedWith}) take no lock: frame hooks read it on the emulator thread, and link/unlink hold the lock
     * while waiting on that thread (patchRom, EmulatorHost.unlink), so a locked read there deadlocked the console. */
    private final Map<String, String> links = new ConcurrentHashMap<>();
    /** The speed each player picked, put back on a console that boots again (after going away, e.g. a phone's
     * screen locking) so it matches what their speed chip shows. Plugging a cable in clears it (back to 1x).
     * ponytail: memory only, a backend restart boots everyone at 1x; a field in pibs:player:{userId} if that matters. */
    private final Map<String, Double> speeds = new ConcurrentHashMap<>();
    private final PlayerRepository players;
    private final CartridgeService cartridges;
    private final CartridgeRepository files;
    private final Ghosts ghosts;

    public PlayerConsoles(PlayerRepository players, CartridgeService cartridges, CartridgeRepository files, Ghosts ghosts,
                          PpppProperties props) {
        this.grace = props.consoles().grace();
        this.inactivity = props.consoles().inactivity();
        this.unwatched = props.consoles().unwatched();
        this.history = props.consoles().history();
        this.max = props.consoles().max();
        this.fast = props.consoles().fast();
        this.brand = props.brand();
        this.words = props.rom();
        String oakFace = props.rom().oak().face();
        this.face = oakFace.isBlank() ? Intro.facePic() : Intro.face(props.dataDir().resolve(oakFace));
        this.features = props.flags();
        this.snapshotEvery = props.consoles().snapshotEvery().toMillis();
        this.nextSnapshot = System.currentTimeMillis() + snapshotEvery;
        this.players = players;
        this.cartridges = cartridges;
        this.files = files;
        this.ghosts = ghosts;
        ghosts.peers(this::linkedWith); // a link room shows only the partner's ghost
    }

    /** The player's cartridge id, or null before they picked. */
    public String game(String userId) {
        return players.game(userId);
    }

    /** Picks the player's game, once. NotFoundException for an unknown cartridge, IllegalStateException on a second pick. */
    public void pick(String userId, String cartridgeId) {
        cartridges.require(cartridgeId);
        if (players.pickGame(userId, cartridgeId)) return;
        String game = players.game(userId);
        if (!cartridgeId.equals(game)) throw new IllegalStateException("You already picked " + game);
    }

    /**
     * Boots or wakes the player's console. IllegalStateException when they have not picked a game,
     * ConsolesFullException when waking it would pass pppp.consoles.max.
     */
    public void open(String userId) {
        consoles.compute(userId, (id, c) -> {
            // ponytail: two players opening at the same moment can both get the last slot; a global lock if that matters.
            if (max > 0 && (c == null || c.host().status().paused()) && awake().size() >= max) throw new ConsolesFullException(max);
            if (c == null) c = start(id);
            c.host().resume();
            idleSince.remove(id);
            lastActive.put(id, System.currentTimeMillis());
            return c;
        });
        activeListeners.forEach(l -> l.accept(userId));
    }

    /** The player did something on the site (the browser's activity ping): their console is not abandoned. */
    public void touch(String userId) {
        if (!consoles.containsKey(userId)) return;
        lastActive.put(userId, System.currentTimeMillis());
        activeListeners.forEach(l -> l.accept(userId));
    }

    /**
     * The player's last tab closed: they are not here (the listeners take them out of the lobby and their challenges,
     * held buttons let go, their name tag leaves other screens) but the console keeps running until the sweep finds
     * it with no screen for two minutes (or untouched for an hour).
     */
    public void leave(String userId) {
        left(userId);
        releaseAll(userId);
        ghosts.leave(userId);
    }

    /** pppp.consoles.max: consoles awake at once, 0 for no cap. */
    private final int max;
    /** pppp.consoles.fast: the fastest speed a player may pick. */
    private final double fast;
    /** pppp.brand and pppp.rom: the words the ROM patches write. */
    private final PpppProperties.Brand brand;
    private final PpppProperties.Rom words;
    /** Oak's picture (pppp.rom.oak.face, read at start-up: a bad file stops it; else the bundled one). */
    private final byte[] face;
    /** pppp.consoles.history: snapshots kept per player (36 five minutes apart: three hours back). */
    private final int history;
    /** pppp.features: which ROM patches and frame hooks a console gets. */
    private final PpppProperties.Features features;
    /** pppp.consoles.snapshot-every, in ms, and when the next snapshot is due (epoch ms). */
    private final long snapshotEvery;
    private volatile long nextSnapshot;

    public int history() {
        return history;
    }

    /**
     * Every pppp.consoles.snapshot-every (five minutes) each awake, unlinked console is parked as it is (its .sav
     * flushed first, so the two agree), and a copy of both goes to saves/{user}/history/ ({@link #history} kept). The parked state is otherwise written
     * only on pause or a clean shutdown: a crash (2026-11-30, the JVM died) lost every running console's play since.
     */
    @Scheduled(fixedDelay = 5_000)
    public void snapshot() {
        long now = System.currentTimeMillis();
        if (now < nextSnapshot) return;
        nextSnapshot = now + snapshotEvery;
        for (String id : List.copyOf(consoles.keySet())) {
            if (idleSince.containsKey(id) || linkedWith(id) != null) continue;
            try {
                consoles.computeIfPresent(id, (k, c) -> {
                    if (c.host().status().paused()) return c;
                    c.host().flushBattery();
                    if (park(k, c)) files.keepHistory(k, c.cartridgeId(), history);
                    return c;
                });
            } catch (RuntimeException e) {
                log.warn("Could not snapshot the console of {}", id, e);
            }
        }
    }

    /**
     * One snapshot now (the admin's "Save now"): an awake console is flushed and parked first; a paused one already is.
     * False when none is in memory or its state could not be parked; IllegalStateException while linked (its lockstep
     * peer would wait out the park).
     */
    public boolean snapshot(String userId) {
        if (linkedWith(userId) != null) throw new IllegalStateException("Not while linked");
        boolean[] done = {false};
        consoles.computeIfPresent(userId, (k, c) -> {
            boolean parked = c.host().status().paused();
            if (!parked) {
                c.host().flushBattery();
                parked = park(k, c);
            }
            if (parked) {
                files.keepHistory(k, c.cartridgeId(), history);
                done[0] = true;
            }
            return c;
        });
        return done[0];
    }

    /** Untouched for too long (or closed): tell the listeners, pull their link cable, then pause and park the state. */
    public void idle(String userId) {
        left(userId);
        releaseAll(userId);
        ghosts.leave(userId);
        unlink(userId); // before pausing: a paused driver would freeze the other player's console too
        boolean[] paused = {false};
        consoles.computeIfPresent(userId, (id, c) -> {
            paused[0] = true;
            c.host().pause();
            c.host().flushBattery(); // the game's own save on disk too, not only inside the parked state
            // Only a console whose state is safely on disk may be shut down; one that could not park stays paused
            // in memory (and tries again the next time it goes idle).
            if (park(id, c)) idleSince.putIfAbsent(id, System.currentTimeMillis());
            return c;
        });
        // Now that it is paused: any screen or watcher that attached meanwhile is told (4408 / 4410) instead of
        // staring at a frozen frame.
        if (paused[0]) away(userId);
    }

    /**
     * Pauses a running console untouched for the inactivity limit (an hour: idle, its screens are told, see onAway)
     * or with no screen open for {@link #unwatched} (two minutes: nobody sees it, so it only burns a core), and shuts
     * down one paused for the grace period (a day). Linked consoles are left to LinkService. Both checks are
     * repeated, so an open() in between wins.
     */
    @Scheduled(fixedDelayString = "${pppp.jobs.sweep:5s}")
    public void sweep() {
        long now = System.currentTimeMillis();
        unseenSince.keySet().retainAll(consoles.keySet());
        for (String id : List.copyOf(consoles.keySet())) {
            if (linkedWith(id) != null || watching.test(id)) unseenSince.remove(id);
            if (linkedWith(id) != null) continue;
            Long since = idleSince.get(id);
            if (since != null) {
                unseenSince.remove(id);
                // The same idle spell still (a reopen and leave in between starts a new grace period).
                if (now - since >= grace.toMillis()) shutDown(id, c -> since.equals(idleSince.get(id)), "left");
                continue;
            }
            if (!watching.test(id)) {
                long gone = unseenSince.computeIfAbsent(id, k -> now);
                if (now - gone >= unwatched.toMillis() && !watching.test(id) && linkedWith(id) == null) {
                    unseenSince.remove(id);
                    idle(id);
                    log.info("Console paused (no screen open for {}): {}", unwatched, id);
                    continue;
                }
            }
            Long last = lastActive.get(id);
            if (last == null || now - last < inactivity.toMillis()) continue;
            // Untouched for too long. Anything they do meanwhile (open, a button, the activity ping, a link)
            // writes lastActive or links them, so each step checks it is still the same stale moment.
            if (!last.equals(lastActive.get(id)) || linkedWith(id) != null) continue;
            idle(id); // paused and parked, still in memory; its screens are told why (onAway)
            log.info("Console paused (untouched for {}): {}", inactivity, id);
        }
    }

    /**
     * Called with the player's id once their console is paused and parked (they left, nobody touched it for too
     * long, or an admin closed it): its screens and watchers are told it stopped.
     */
    public void onAway(Consumer<String> listener) {
        awayListeners.add(listener);
    }

    /**
     * Parks the player's console and shuts it down now (an admin's Close; a link is pulled first). False without one,
     * or when its state could not be parked (it stays, paused).
     */
    public boolean close(String userId) {
        if (!consoles.containsKey(userId)) return false;
        idle(userId);
        return shutDown(userId, c -> idleSince.containsKey(userId), "closed by an admin");
    }

    private void away(String userId) {
        for (Consumer<String> l : awayListeners) {
            try {
                l.accept(userId);
            } catch (RuntimeException e) {
                log.warn("Away listener failed for {}", userId, e);
            }
        }
    }

    /** For tests: how long a paused console stays in memory, and how long a running one may go untouched. */
    public void limits(Duration grace, Duration inactivity) {
        this.grace = grace;
        this.inactivity = inactivity;
    }

    /** For tests: how long a running console may go with no screen open. */
    public void unwatchedLimit(Duration unwatched) {
        this.unwatched = unwatched;
    }

    /** Tells the sweep who has their screen open (the app's /ws/screen). */
    public void screens(Predicate<String> watching) {
        this.watching = watching;
    }

    /**
     * Stops and removes the console if still(c) holds. Its state is parked already. All of it happens inside the
     * map's compute for that player, so an open() waits until the old console has flushed its battery save and
     * stopped, and never boots a second one beside it.
     */
    private boolean shutDown(String userId, Predicate<Console> still, String why) {
        boolean[] gone = {false};
        consoles.computeIfPresent(userId, (id, c) -> {
            if (linkedWith(id) != null || !still.test(c)) return c;
            c.presses().shutdownNow();
            c.host().shutdown(); // flushes the battery save
            idleSince.remove(id);
            lastActive.remove(id);
            gone[0] = true;
            return null;
        });
        if (gone[0]) log.info("Console shut down ({}): {}", why, userId);
        return gone[0];
    }

    /**
     * A console in memory as the admin overview shows it. state: RUNNING, IDLE (parked, waiting to shut down) or
     * PAUSED (its state could not be parked, so it stays).
     */
    public record Session(String userId, String cartridgeId, String state, String linkedWith, Long lastActive,
                          Long closesAt) {}

    /** Every console in memory now. */
    public List<Session> sessions() {
        List<Session> out = new ArrayList<>();
        consoles.forEach((id, c) -> {
            String peer = linkedWith(id);
            Long since = idleSince.get(id), last = lastActive.get(id);
            Long closes = peer != null ? null
                    : since != null ? since + grace.toMillis()
                    : last != null ? last + inactivity.toMillis() : null;
            // PAUSED: paused but not parked (writing its state failed): it stays in memory, not shut down.
            String state = since != null ? "IDLE" : c.host().status().paused() ? "PAUSED" : "RUNNING";
            out.add(new Session(id, c.cartridgeId(), state, peer, last, "PAUSED".equals(state) ? null : closes));
        });
        return out;
    }

    /**
     * Presses the reset button: the listeners hear the player left (their link session ends), the cable comes out,
     * and the console boots the cartridge again from its battery save, as a real one does: whatever was not saved in
     * the game is gone. IllegalStateException when their console is not running.
     */
    public void reset(String userId) {
        Console c = consoles.get(userId);
        if (c == null) throw new IllegalStateException("Your console is not running");
        touch(userId);
        left(userId);
        pinned.remove(userId); // a reset always frees the arrows, even if a link session's end never reached here
        unlink(userId);
        releaseAll(userId);
        c.host().reset();
        log.info("Console reset: {}", userId);
    }

    private void left(String userId) {
        for (Consumer<String> l : idleListeners) {
            try {
                l.accept(userId);
            } catch (RuntimeException e) {
                log.warn("Idle listener failed for {}", userId, e);
            }
        }
    }

    /** Leaves (listeners, link cable, park) and then shuts the player's console down for good. No-op without one. */
    public void discard(String userId) {
        idle(userId);
        Console c = consoles.remove(userId);
        aaaaPlusOn.remove(userId);
        aaaaPlusPlusOn.remove(userId);
        idleSince.remove(userId);
        lastActive.remove(userId);
        if (c == null) return;
        c.presses().shutdownNow();
        c.host().shutdown();
    }

    /**
     * Taps buttons on the player's own console (each held TAP_HOLD frames), after whatever they tapped before.
     * command and repeat as in CommandParser. Held keys go through {@link #hold} instead.
     */
    public void press(String userId, String command, int repeat) {
        Console c = consoles.get(userId);
        if (c == null) throw new IllegalStateException("Your console is not running");
        touch(userId);
        List<Button> parsed = CommandParser.parse(command, repeat);
        List<Button> steps = pinned.contains(userId) ? parsed.stream().filter(b -> !ARROWS.contains(b)).toList() : parsed;
        if (steps.isEmpty() || c.pending().get() > MAX_PENDING) return;
        c.pending().incrementAndGet();
        c.presses().execute(() -> {
            try {
                for (Button b : steps) c.host().press(b, TAP_HOLD, TAP_RELEASE);
            } catch (RuntimeException e) {
                log.debug("Press dropped for {}: {}", userId, e.getMessage());
            } finally {
                c.pending().decrementAndGet();
            }
        });
    }

    /** Holds or lets go of a button on the player's own console, like a finger on it. No-op without a console. */
    public void hold(String userId, Button button, boolean down) {
        if (down && pinned.contains(userId) && ARROWS.contains(button)) return;
        Console c = consoles.get(userId);
        if (c == null) return;
        if (down) touch(userId);
        c.host().hold(button, down);
    }

    /**
     * Locks or unlocks the player's arrow keys (A, B, Start, Select still work), e.g. while the link receptionist
     * talks to them. Locking lets go of any arrow they hold.
     */
    public void pin(String userId, boolean on) {
        if (!on) {
            pinned.remove(userId);
            return;
        }
        pinned.add(userId);
        Console c = consoles.get(userId);
        if (c != null) for (Button b : ARROWS) c.host().hold(b, false);
    }

    /** Whether the player's arrow keys are locked ({@link #pin}). */
    public boolean pinned(String userId) {
        return pinned.contains(userId);
    }

    /** Lets go of every button the player holds (their input socket closed or their window lost focus). */
    public void releaseAll(String userId) {
        Console c = consoles.get(userId);
        if (c != null) c.host().releaseAll();
    }


    /** Called with the player's id when they leave (before their console pauses) or reset it. */
    public void onActive(Consumer<String> listener) {
        activeListeners.add(listener);
    }

    /** Runs on the emulator thread: hand off and return. */
    /** Dev only: AAAA+ on in this running console now, as a first win over AAAA would. False when not running. */
    public boolean aaaaPlus(String userId) {
        Console c = consoles.get(userId);
        if (c == null) return false;
        Runnable on = aaaaPlusOn.get(userId);
        if (on != null) c.host().withBus(bus -> {
            on.run();
            return null;
        });
        return true;
    }

    /** Turns AAAA++ on in this running console now (11th AAAA+ win, or dev). False when not running. */
    public boolean aaaaPlusPlus(String userId) {
        Console c = consoles.get(userId);
        if (c == null) return false;
        Runnable on = aaaaPlusPlusOn.get(userId);
        if (on != null) c.host().withBus(bus -> {
            on.run();
            return null;
        });
        return true;
    }

    public void plusPlusEligible(Predicate<String> eligible) {
        this.plusPlusEligible = eligible;
    }

    /** The first win over AAAA++: they walk in PlayerSprites.GLITCH from now on, until they pick another colour. */
    public void glitch(String userId) {
        saveColor(userId, PlayerSprites.GLITCH);
    }

    private void saveColor(String userId, String color) {
        players.saveSpriteColor(userId, color);
        ghosts.glitched(userId, PlayerSprites.GLITCH.equals(color));
    }

    public void onBattle(BiConsumer<String, String> listener) {
        battleListeners.add(listener);
    }

    /** A move being learned (MoveLearning). Runs on the emulator thread: hand off and return. */
    public void onLearn(BiConsumer<String, MoveLearning.Moment> listener) {
        learnListeners.add(listener);
    }

    /** The Pokémon being fought (BattleFoe). Runs on the emulator thread: hand off and return. */
    public void onFoe(BiConsumer<String, BattleFoe.Reading> listener) {
        foeListeners.add(listener);
    }

    public void onIdle(Consumer<String> listener) {
        idleListeners.add(listener);
    }

    /** True while the player's console is in memory and not paused, i.e. they have it open. */
    public boolean isAwake(String userId) {
        Console c = consoles.get(userId);
        return c != null && !c.host().status().paused();
    }

    /** Plugs a link cable between the two players' consoles. IllegalStateException when either is not open or already linked. */
    public void link(String userA, String userB) {
        synchronized (links) {
            if (!isAwake(userA) || !isAwake(userB)) throw new IllegalStateException("Both consoles must be open to link");
            Console a = consoles.get(userA), b = consoles.get(userB);
            // Each side's link room friend walks as the other's trainer, and its battle opponent (CAL) is drawn as them.
            CableEnd endA = new CableEnd(cableSprite(userA, a), players.spriteColor(userA)),
                    endB = new CableEnd(cableSprite(userB, b), players.spriteColor(userB));
            Map<Integer, Integer> friendA = friend(a, endA, endB), friendB = friend(b, endB, endA);
            EmulatorHost.link(a.host(), b.host());
            a.host().patchRom(friendA);
            b.host().patchRom(friendB);
            links.put(userA, userB);
            links.put(userB, userA);
            speeds.remove(userA); // EmulatorHost.link set both to 1x
            speeds.remove(userB);
        }
        log.info("Link cable plugged: {} and {}", userA, userB);
    }

    /** What the other end of a cable needs to draw this player: their trainer and colour. */
    public record CableEnd(String sprite, String color) {}

    /** The ROM patch for this console's link room friend and battle opponent (CAL): drawn as the peer. */
    private Map<Integer, Integer> friend(Console c, CableEnd own, CableEnd peer) {
        Map<Integer, Integer> patch = new HashMap<>(PlayerSprites.cableFriend(rom(c.cartridgeId()), peer.sprite(), peer.color()));
        patch.putAll(PlayerPic.linkOpponent(rom(c.cartridgeId()), peer.sprite(), own.sprite()));
        return patch;
    }

    /** This end of a cable to a console on another worker (ConsoleRouter.link). */
    public CableEnd cableEnd(String userId) {
        Console c = consoles.get(userId);
        if (c == null || !isAwake(userId)) throw new IllegalStateException("Both consoles must be open to link");
        return new CableEnd(cableSprite(userId, c), players.spriteColor(userId));
    }

    /**
     * Plugs a network cable into the player's console, to peer's on another worker: out gets the messages for it (on
     * the emulator thread), {@link #cableReceive} takes theirs. If they go silent the cable comes out and onCut is told.
     */
    public void plugNetwork(String userId, String peer, CableEnd peerEnd, Consumer<byte[]> out) {
        synchronized (links) {
            Console c = consoles.get(userId);
            if (c == null || !isAwake(userId)) throw new IllegalStateException("Both consoles must be open to link");
            if (links.containsKey(userId)) throw new IllegalStateException("Console is already linked");
            Map<Integer, Integer> patch = friend(c, new CableEnd(cableSprite(userId, c), players.spriteColor(userId)), peerEnd);
            // Cut runs on the emulator thread: unlinking (and parking) waits for it, so not there.
            c.host().plugNetwork(out, () -> Thread.ofVirtual().start(() -> {
                if (unlink(userId) != null) cutListeners.forEach(l -> l.accept(userId));
            }));
            c.host().patchRom(patch);
            links.put(userId, peer);
            speeds.remove(userId);
        }
        log.info("Network cable plugged: {} to {}", userId, peer);
    }

    /** Messages from the other end of the player's network cable. */
    public void cableReceive(String userId, byte[] messages) {
        Console c = consoles.get(userId);
        if (c != null) c.host().cableReceive(messages);
    }

    /** The other end of a network cable went silent: the cable is out and the console parked. */
    public void onCut(Consumer<String> listener) {
        cutListeners.add(listener);
    }

    /**
     * The trainer the other end of a cable sees: the player's pick, else Kris for a girl in Crystal (wPlayerGender,
     * pokecrystal11.sym, bit 0), whom the friend object would otherwise draw as Chris. Gold/Silver draw her as Chris.
     */
    private String cableSprite(String userId, Console c) {
        String key = players.sprite(userId);
        if (key != null || !PlayerSprites.crystal(rom(c.cartridgeId()))) return key;
        byte[] gender = c.host().readBytes(PlayerSprites.CRYSTAL_GENDER, 1); // null with another WRAM bank in: Chris
        return gender != null && (gender[0] & 1) != 0 ? "KRIS" : null;
    }

    /** The trainers the player can walk as (their game's walking sprites); empty before they pick a game. */
    public List<PlayerSprites.Choice> spriteChoices(String userId) {
        String game = players.game(userId);
        return game == null ? List.of() : PlayerSprites.choices(rom(game));
    }

    /** The trainer the player walks as (PlayerSprites.DEFAULT when they never picked one). */
    public String sprite(String userId) {
        String key = players.sprite(userId);
        return key == null ? PlayerSprites.DEFAULT : key;
    }

    /** The colour they walk in (a PlayerSprites.COLORS name), or null for their trainer's own. */
    public String spriteColor(String userId) {
        return players.spriteColor(userId);
    }

    /** The trainer as a sprite sheet in color (null: its own), drawn from the player's ROM; null when their game cannot. */
    public byte[] spriteSheet(String userId, String key, String color) {
        String game = players.game(userId);
        return game == null ? null : PlayerSprites.sheet(rom(game), key, color);
    }

    /**
     * Walks the player as key's trainer from now on: saved, and a console in memory is rebuilt with the patched ROM
     * from its parked state (nothing is lost; a running one keeps running). The game draws the new trainer on the
     * next map it loads. IllegalArgumentException for a trainer their game has not; IllegalStateException without a
     * game or while a link cable is plugged in (rebuilding would pull it).
     */
    public void pickSprite(String userId, String key) {
        pickSprite(userId, key, players.spriteColor(userId));
    }

    /** As above, walking in color (a PlayerSprites.COLORS name; null: the trainer's own). */
    public void pickSprite(String userId, String key, String color) {
        if (players.game(userId) == null) throw new IllegalStateException("Pick a game first");
        if (spriteChoices(userId).stream().noneMatch(c -> c.key().equals(key))) {
            throw new IllegalArgumentException("No trainer " + key + " in your game");
        }
        if (color != null && !PlayerSprites.GLITCH.equals(color) && PlayerSprites.palette(color) == null) throw new IllegalArgumentException("No colour " + color);
        // Only the colour: two bytes of the running console's ROM and the player's palette in RAM, in place (no
        // rebuild, so nothing on the page reloads; a link cable stays in).
        Console running = consoles.get(userId);
        if (key.equals(sprite(userId)) && running != null) {
            saveColor(userId, color);
            byte[] rom = rom(running.cartridgeId());
            running.host().patchRom(PlayerSprites.colorBytes(rom, key, color));
            for (int i = 0; i < 30 && !Boolean.TRUE.equals(withBus(userId, bus -> PlayerSprites.repaint(bus, rom, key, color))); i++) {
                // another WRAM bank in this frame: the next one
            }
            return;
        }
        if (linkedWith(userId) != null) throw new IllegalStateException("Unplug the link cable first");
        players.saveSprite(userId, key);
        saveColor(userId, color);
        Console c = consoles.remove(userId);
        aaaaPlusOn.remove(userId);
        aaaaPlusPlusOn.remove(userId);
        idleSince.remove(userId);
        lastActive.remove(userId); // open() below sets it again for a running one
        if (c == null) return;
        boolean awake = !c.host().status().paused();
        releaseAll(userId);
        c.presses().shutdownNow();
        park(userId, c);
        c.host().shutdown();
        if (awake) {
            open(userId);
            // The colour shows at once (the trainer itself from the next map: the game loads its graphics then).
            byte[] rom = rom(players.game(userId));
            for (int i = 0; i < 30 && !Boolean.TRUE.equals(withBus(userId, bus -> PlayerSprites.repaint(bus, rom, key, color))); i++) {
                // another WRAM bank in this frame: the next one
            }
        }
    }

    /** A trainer of a cartridge as a sprite sheet (the sign-in page's town map), or null. */
    public byte[] spriteSheetOf(String cartridgeId, String key) {
        return PlayerSprites.sheet(rom(cartridgeId), key);
    }

    /** The cartridge's ROM bytes, read once. */
    private byte[] rom(String cartridgeId) {
        return roms.computeIfAbsent(cartridgeId, id -> {
            try {
                return Files.readAllBytes(cartridges.require(id));
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    private final Map<String, byte[]> roms = new ConcurrentHashMap<>();

    /** Speeds a player has to pick from, up to pppp.consoles.fast. Audio only plays at 1x (EmulatorHost drops it otherwise). */
    public static final Set<Double> SPEEDS = Set.of(1.0, 2.0, 4.0);

    /**
     * Sets the player's own emulation speed. IllegalArgumentException for a speed not in {@link #SPEEDS} or above
     * pppp.consoles.fast;
     * IllegalStateException when their console is not running or a link cable is plugged in (linked consoles run in
     * step at 1x, see EmulatorHost.link).
     */
    public void setSpeed(String userId, double speed) {
        if (!SPEEDS.contains(speed) || speed > fast) throw new IllegalArgumentException("Speed must be 1, 2 or 4, at most " + fast);
        synchronized (links) {
            if (links.containsKey(userId)) throw new IllegalStateException("Speed is locked to 1x while the link cable is plugged in");
            Console c = consoles.get(userId);
            if (c == null) throw new IllegalStateException("Your console is not running");
            c.host().setSpeed(speed);
            speeds.put(userId, speed);
        }
    }

    /** The player's emulation speed, or null when their console is not in memory. */
    public Double speed(String userId) {
        Console c = consoles.get(userId);
        return c == null ? null : c.host().status().speed();
    }

    /** Where the player's console thread's last second went, or null when it is not in memory (or just started). */
    public EmulatorHost.Timing timing(String userId) {
        Console c = consoles.get(userId);
        return c == null ? null : c.host().timing();
    }

    /** How fast the player's console really runs (1.0 = a real Game Boy), or null when it is not in memory. */
    /** Link cable bits the player's console has clocked (diagnostics), or -1 when it is not running. */
    public long serialBits(String userId) {
        Console c = consoles.get(userId);
        try {
            return c == null ? -1 : c.host().serialBits();
        } catch (IllegalStateException e) {
            return -1; // switched off meanwhile
        }
    }

    public Double measuredSpeed(String userId) {
        Console c = consoles.get(userId);
        return c == null ? null : c.host().measuredSpeed();
    }

    /** Pulls the player's link cable and parks both consoles. Returns who was at the other end, or null when not linked. */
    public String unlink(String userId) {
        String peer;
        synchronized (links) {
            peer = links.remove(userId);
            if (peer == null) return null;
            links.remove(peer);
            pinned.remove(userId); // no cable, no receptionist to walk to
            pinned.remove(peer);
            Console c = consoles.get(userId);
            if (c != null) EmulatorHost.unlink(c.host());
            for (String id : List.of(userId, peer)) {
                Console end = consoles.get(id);
                if (end != null) {
                    var back = new java.util.HashMap<>(PlayerSprites.cableFriend(rom(end.cartridgeId()), null, null));
                    back.putAll(PlayerPic.linkOpponent(rom(end.cartridgeId()), null, players.sprite(id)));
                    end.host().patchRom(back);
                }
            }
        }
        for (String id : List.of(userId, peer)) {
            Console c = consoles.get(id);
            if (c != null) park(id, c);
        }
        log.info("Link cable pulled: {} and {}", userId, peer);
        return peer;
    }

    /** The player at the other end of the cable, or null. */
    public String linkedWith(String userId) {
        return links.get(userId);
    }

    /** Players whose console is running now (not paused: idle, away or parked). */
    public Set<String> awake() {
        Set<String> out = new java.util.HashSet<>();
        consoles.forEach((id, c) -> {
            if (!c.host().status().paused()) out.add(id);
        });
        return out;
    }

    /** Players whose console is in memory (running or paused). */
    public Set<String> running() {
        return Set.copyOf(consoles.keySet());
    }

    /** Bytes of the player's console memory, or null when their console is not in memory or WRAM bank 1 is not switched in. */
    public byte[] readBytes(String userId, int address, int length) {
        Console c = consoles.get(userId);
        try {
            return c == null ? null : c.host().readBytes(address, length);
        } catch (IllegalStateException e) {
            return null; // powered off meanwhile (shut down by the sweep)
        }
    }

    /** Runs task on the player's console between frames with its bus, to read and write. Null when their console is not in memory. */
    /** Patches the running console's ROM (offset -> byte); nothing when it is not in memory. */
    public void patchRom(String userId, Map<Integer, Integer> bytes) {
        Console c = consoles.get(userId);
        if (c != null) c.host().patchRom(bytes);
    }

    /** What the player's Game Boy Printer printed since the last call (EmulatorHost.takePaper); null when not in memory. */
    public dev.pppp.emulator.EmulatorHost.Paper takePaper(String userId) {
        Console c = consoles.get(userId);
        try {
            return c == null ? null : c.host().takePaper();
        } catch (IllegalStateException e) {
            return null;
        }
    }

    public <T> T withBus(String userId, Function<Bus, T> task) {
        Console c = consoles.get(userId);
        try {
            return c == null ? null : c.host().withBus(task);
        } catch (IllegalStateException e) {
            return null; // powered off meanwhile (shut down by the sweep)
        }
    }

    /**
     * The cartridge RAM as the game has it now: Coffee GB writes the .sav only when asked (power off, reset, this),
     * so this flushes the battery to {dataDir}/saves/{user}/{cartridge}.sav and reads it back. Null when the
     * player's console is not in memory or the file cannot be read.
     */
    public byte[] batterySave(String userId) {
        Console c = consoles.get(userId);
        if (c == null) return null;
        try {
            c.host().flushBattery();
            return Files.readAllBytes(files.playerBatterySave(userId, c.cartridgeId()));
        } catch (IOException | IllegalStateException e) {
            return null; // unreadable, or powered off meanwhile
        }
    }

    /** The battery save as last written for the player's picked game (no flush: their console may be off), or null. */
    public byte[] savedBattery(String userId) {
        String game = game(userId);
        if (game == null) return null;
        try {
            return Files.readAllBytes(files.playerBatterySave(userId, game));
        } catch (IOException e) {
            return null; // never saved
        }
    }

    /** Every console's frames (every second one, RGB) and audio chunks, tagged with the player's id. */
    public void onFrame(BiConsumer<String, int[]> listener) {
        frameListeners.add(listener);
    }

    public void onAudio(BiConsumer<String, short[]> listener) {
        audioListeners.add(listener);
    }

    public int audioSampleRate() {
        return new EmulatorHost().audioSampleRate();
    }

    @EventListener(ContextClosedEvent.class)
    public void shutdown() {
        consoles.forEach((userId, c) -> {
            c.presses().shutdownNow();
            park(userId, c);
            c.host().shutdown();
        });
        consoles.clear();
        synchronized (links) {
            links.clear();
        }
    }

    private Console start(String userId) {
        String game = players.game(userId);
        if (game == null) throw new IllegalStateException("Pick a game first");
        EmulatorHost host = new EmulatorHost();
        V1Red red = new V1Red(words.aaaa().name());
        boolean aaaa = features.on(Feature.AAAA), helicopter = features.on(Feature.HELICOPTER);
        boolean intro = features.on(Feature.INTRO) || features.on(Feature.OAK_FACE) || features.on(Feature.NAMES) || helicopter;
        // AAAA+ (AaaaPlus) for a player who beat AAAA once; AAAA++ (AaaaPlusPlus) once they beat AAAA+ 11 times.
        AtomicBoolean plusPlus = new AtomicBoolean(aaaa && (players.aaaaPlusPlusUnlocked(userId) || plusPlusEligible.test(userId)));
        AtomicBoolean plus = new AtomicBoolean(plusPlus.get() || (aaaa && players.aaaaCalls(userId).containsKey("beaten")));
        AtomicReference<Map<Integer, Integer>> upgrade = new AtomicReference<>(Map.of());
        AtomicReference<Map<Integer, Integer>> upgradePPFromBase = new AtomicReference<>(Map.of()),
                upgradePPFromPlus = new AtomicReference<>(Map.of());
        AtomicReference<byte[]> redGfx = new AtomicReference<>();
        AtomicReference<Map<Integer, Integer>> creditsOn = new AtomicReference<>(Map.of()), creditsOff = new AtomicReference<>(Map.of());
        AtomicReference<Map<Integer, Integer>> creditsPPOn = new AtomicReference<>(Map.of()), creditsPPOff = new AtomicReference<>(Map.of());
        AtomicBoolean creditsLive = new AtomicBoolean(), creditsPPLive = new AtomicBoolean();
        host.insert(game, cartridges.require(game), files.playerBatterySave(userId, game), rom -> {
            if (aaaa) rom = red.patch(AaaaCalls.patch(rom, AaaaCalls.stage(players.aaaaCalls(userId)), brand, words.aaaa()));
            if (features.on(Feature.CREDITS)) rom = Credits.patch(rom, words.credits());
            rom = PokecenterDig.patch(rom, features.on(Feature.SHORT_TEXTS), brand.name());
            rom = PlayerPic.patch(PlayerSprites.patch(rom, players.sprite(userId), players.spriteColor(userId)), players.sprite(userId));
            if (intro) rom = Intro.patch(rom, brand, words, features, face);
            rom = MoveLearning.forgetHms(MoveLearning.patch(rom));
            rom = CableClubRooms.patch(rom); // last of the chain: it takes zeros the others left
            if (!aaaa) return rom;
            byte[] reloaded = red.plus(rom); // its own bank tails, after everything else
            byte[] reloadedPP = red.plusPlus(rom);
            redGfx.set(AaaaPlus.gfx(rom));
            byte[] out = plusPlus.get() ? reloadedPP : plus.get() ? reloaded : rom;
            if (!plus.get()) upgrade.set(AaaaPlus.firstWin(rom, reloaded));
            if (!plusPlus.get()) {
                upgradePPFromBase.set(AaaaPlus.diff(rom, reloadedPP));
                upgradePPFromPlus.set(AaaaPlus.diff(reloaded, reloadedPP));
            }
            String named = features.on(Feature.CREDITS) ? words.credits() : null;
            byte[] withCredits = AaaaPlus.credits(out, named);
            creditsOn.set(AaaaPlus.diff(out, withCredits));
            creditsOff.set(AaaaPlus.diff(withCredits, out));
            byte[] withCreditsPP = AaaaPlusPlus.credits(reloadedPP, named);
            creditsPPOn.set(AaaaPlus.diff(reloadedPP, withCreditsPP));
            creditsPPOff.set(AaaaPlus.diff(withCreditsPP, reloadedPP));
            return out;
        });
        if (aaaa) {
            host.afterFrame(red::nicknames);
            Runnable turnOn = () -> {
                if (plus.get() || upgrade.get().isEmpty()) return;
                host.patchRom(upgrade.get());
                plus.set(true);
                aaaaPlusOn.remove(userId);
            };
            Runnable turnOnPP = () -> {
                if (plusPlus.get()) return;
                Map<Integer, Integer> patch = plus.get() ? upgradePPFromPlus.get() : upgradePPFromBase.get();
                if (patch.isEmpty()) return;
                host.patchRom(patch);
                plus.set(true);
                plusPlus.set(true);
                aaaaPlusOn.remove(userId);
                aaaaPlusPlusOn.remove(userId);
            };
            if (!plus.get()) aaaaPlusOn.put(userId, turnOn);
            if (!plusPlus.get()) aaaaPlusPlusOn.put(userId, turnOnPP);
            // A win over AAAA++ is "beaten-plus-plus", AAAA+ is "beaten-plus"; the first win over AAAA turns AAAA+ on.
            host.afterFrame(AaaaCalls.battles(outcome -> {
                String told = !"beaten".equals(outcome) ? outcome
                        : plusPlus.get() ? "beaten-plus-plus"
                        : plus.get() ? "beaten-plus" : outcome;
                battleListeners.forEach(l -> l.accept(userId, told));
                if ("beaten".equals(outcome)) turnOn.run();
                if ("beaten-plus".equals(told) && !creditsOn.get().isEmpty() && !creditsLive.getAndSet(true))
                    host.patchRom(creditsOn.get());
                if ("beaten-plus-plus".equals(told) && !creditsPPOn.get().isEmpty() && !creditsPPLive.getAndSet(true))
                    host.patchRom(creditsPPOn.get());
            }));
            host.afterFrame(AaaaPlus.untilNextBattle(() -> creditsLive.get() || creditsPPLive.get(), () -> {
                if (creditsLive.getAndSet(false)) host.patchRom(creditsOff.get());
                if (creditsPPLive.getAndSet(false)) host.patchRom(creditsPPOff.get());
            }));
            host.afterFrame(AaaaPlusPlus.creditsGlitch(creditsPPLive::get));
            if (redGfx.get() != null) {
                host.afterFrame(AaaaPlus.hook(() -> plus.get() && !plusPlus.get(), redGfx.get(),
                        () -> Thread.ofVirtual().start(() -> players.markAaaaPlusSeen(userId))));
                host.afterFrame(AaaaPlusPlus.hook(plusPlus::get, redGfx.get(),
                        () -> Thread.ofVirtual().start(() -> players.markAaaaPlusPlusSeen(userId))));
            }
        }
        host.afterFrame(PokecenterDig.patientReceptionist(host::isLinked));
        host.afterFrame(BattleFoe.hook(reading -> foeListeners.forEach(l -> l.accept(userId, reading))));
        host.afterFrame(MoveLearning.hook(moment -> learnListeners.forEach(l -> l.accept(userId, moment))));
        host.afterFrame(PokecenterDig.invisibleFriend()); // the partner's live ghost (Ghosts) stands in its place
        // Crystal's "Apache Helicopter": a boy to the game, walking as the Sailor (rebuilt off the emulator's thread).
        if (helicopter) host.afterFrame(Intro.helicopter(() -> Thread.ofVirtual().start(() -> {
            try {
                pickSprite(userId, "SAILOR");
            } catch (RuntimeException e) {
                log.warn("Could not make {} the Sailor", userId, e);
            }
        })));
        ghosts.glitched(userId, PlayerSprites.GLITCH.equals(players.spriteColor(userId)));
        host.afterFrame(ghosts.self(userId));
        host.onFrame(pixels -> {
            ghosts.frame(userId, game, host, pixels); // before the listeners: they send this array to the browser
            frameListeners.forEach(l -> l.accept(userId, pixels));
        });
        host.onAudio(samples -> audioListeners.forEach(l -> l.accept(userId, samples)));
        host.setSpeed(speeds.getOrDefault(userId, 1.0));
        host.powerOn();
        Path state = files.playerState(userId, game);
        if (Files.isRegularFile(state)) {
            try {
                if (!host.loadStateIfCurrent(Files.readAllBytes(state)))
                    log.warn("{}'s parked {} is older than its battery save; booting from the save", userId, game);
            } catch (IOException | RuntimeException e) {
                log.warn("Could not resume {} for {}; booting from the battery save", game, userId, e);
            }
        }
        log.info("Console started: {} plays {}", userId, game);
        return new Console(host, game, Executors.newSingleThreadExecutor(Thread.ofVirtual().factory()), new AtomicInteger());
    }

    /** Writes the console's state to its .state file (atomically). False when it could not. */
    private boolean park(String userId, Console c) {
        try {
            Path state = files.playerState(userId, c.cartridgeId());
            Path tmp = state.resolveSibling(state.getFileName() + ".tmp");
            Files.createDirectories(state.getParent());
            Files.write(tmp, c.host().saveState());
            Files.move(tmp, state, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | RuntimeException e) {
            log.warn("Could not park the console of {}", userId, e);
            return false;
        }
    }
}
