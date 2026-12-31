package dev.pppp.service.game;

import dev.pppp.config.PpppProperties;

import dev.pppp.exception.NotFoundException;
import dev.pppp.model.Achievement;
import dev.pppp.model.GameSummary;
import dev.pppp.model.LiveEvent;
import dev.pppp.repository.GiftRepository;
import dev.pppp.repository.LinkHistoryRepository;
import org.springframework.context.event.EventListener;
import java.util.HashSet;
import dev.pppp.model.LinkState;
import dev.pppp.model.PartyMon;
import dev.pppp.model.PlayerAchievements;
import dev.pppp.model.PlayerProfile;
import dev.pppp.model.Progress;
import dev.pppp.model.ScoreEvent;
import dev.pppp.model.HallOfFameEntry;
import dev.pppp.model.ScoreRow;
import dev.pppp.model.TrainerCard;
import dev.pppp.model.TrainerLog;
import dev.pppp.model.TrainerScore;
import dev.pppp.repository.ProgressRepository;
import dev.pppp.repository.ReignRepository;
import dev.pppp.model.Reign;
import java.util.stream.Stream;
import dev.pppp.service.CartridgeService;
import dev.pppp.service.PlayerConsoles;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Scores every player's progress. Once a second it reads each in-memory console's RAM through the
 * {@link GameProfile} of that player's cartridge (none: the player scores nothing) and, once a reading has held
 * for two samples in a row, awards whatever it has that the player was never awarded before. The same reading is
 * the player's party box ({@link #summary}); a change goes out as GAME_STATE {user, state}.
 *
 * <p>"Awarded before" is pibs:progress:{userId}, and a player with nothing stored starts from zero rather than
 * from their first sample: every console starts as a new game, so zero is the true baseline, and progress made
 * before this job existed still counts. Stored progress only grows, so a restart, a resumed console or a
 * restarted in-game save never awards the same badge or species twice.
 *
 * <p>For Gold/Silver/Crystal the reading also unlocks {@link Achievements} (kept for good in
 * pibs:achievements:{userId}, the same way: never unlocked twice) and rates the save with a Trainer Score
 * ({@link TrainerScoring}; each part keeps its best, so it never goes down). The scoreboard ranks by Trainer Score, then achievement points.
 * What the achievements need remembered goes to pibs:history:{userId} ({@link TrainerLog}). The battery save (PC
 * boxes, link battle record, Battle Tower) is read once a minute, every few seconds in the Battle Tower, and
 * counts once two reads in a row agree.
 */
@Service
public class ProgressTracker {
    /** Points per event; placeholders. */
    static final int BADGE = 100, CAUGHT = 10, SEEN = 2, LEVEL_MILESTONE = 5, HALL_OF_FAME = 500;
    static final int LINK_WIN = 25; // the first link battle won against each Pib a day; rematches that day pay nothing
    /** The party's highest level scores each time it passes a multiple of this. */
    static final int LEVEL_STEP = 10;
    /** How often the battery save is flushed and read (ms); in the Battle Tower, whose win lasts a short while. */
    static final long LINK_AFTERGLOW = 120_000;
    /** Linked players, and the ones whose cable came out less than LINK_AFTERGLOW ago: userId -> until when (MAX_VALUE while linked). */
    private final Map<String, Long> linkFast = new ConcurrentHashMap<>();
    private static final Logger log = LoggerFactory.getLogger(ProgressTracker.class);

    private final PlayerConsoles consoles;
    /** Who is playing now ("online"): this process's consoles, or on the brain every worker's (WorkerHub sets it). */
    private volatile Supplier<Set<String>> awake;
    private final CartridgeService cartridges;
    private final ProgressRepository repo;
    private final ApplicationEventPublisher events;

    private final Map<String, Optional<GameProfile<?>>> profiles = new ConcurrentHashMap<>(); // by cartridge id
    /** One sample of a console: what it scores, what the party box shows, and the Gen 2 save (or null). */
    private record Reading(Progress progress, GameSummary summary, Gen2Save save) {}

    private final Map<String, Reading> samples = new ConcurrentHashMap<>(); // the previous reading per player
    private final Map<String, GameSummary> summaries = new ConcurrentHashMap<>(); // the last confirmed one per player
    private final Map<String, Progress> awarded = new ConcurrentHashMap<>(); // pibs:progress, read once per player
    private final Map<String, Map<String, Long>> unlocked = new ConcurrentHashMap<>(); // pibs:achievements, likewise
    private final Map<String, TrainerScore> trainers = new ConcurrentHashMap<>(); // pibs:trainer, likewise
    private final Map<String, Gen2Save> saves = new ConcurrentHashMap<>(); // the last confirmed save per running console
    private final Map<String, TrainerCard> cards = new ConcurrentHashMap<>(); // pibs:trainer card, read once
    private final Map<String, Map<String, Integer>> counts = new ConcurrentHashMap<>(); // pibs:trainer counts, read once
    private final Map<String, TrainerLog> logs = new ConcurrentHashMap<>(); // pibs:history, read once
    private final Map<String, Gen2Save.Sram> srams = new ConcurrentHashMap<>(); // the last confirmed battery save read
    private final Map<String, Gen2Save.Sram> sramSamples = new ConcurrentHashMap<>(); // the previous one per player
    private final Map<String, String> lastPartner = new ConcurrentHashMap<>(); // who was last on their link cable
    long sramEvery; // pppp.progress.battery-every; tests read the battery save on every poll
    private final long sramEveryInTower; // pppp.progress.battery-every-in-tower
    /** Achievements.catalogue() in pppp.brand's words. */
    private final List<Achievement> catalogue;
    private final Map<String, Long> sramReadAt = new ConcurrentHashMap<>(); // poll thread only
    private Set<String> online = Set.of(); // poll thread only

    /** pppp.days.zone: where the day of a paid link win starts. */
    private final ZoneId zone;
    private final boolean brain;

    private final LinkHistoryRepository history;
    /** AAAA+ rewards go out as Mystery Gifts. */
    private final GiftRepository gifts;

    public ProgressTracker(PlayerConsoles consoles, CartridgeService cartridges, ProgressRepository repo,
                           ApplicationEventPublisher events, dev.pppp.repository.PlayerRepository players,
                           LinkHistoryRepository history, ReignRepository reigns, GiftRepository gifts,
                           PpppProperties props) {
        this.gifts = gifts;
        this.zone = props.days().zone();
        this.brain = props.workers().role().servesWeb();
        this.reigns = reigns;
        this.sramEvery = props.progress().batteryEvery().toMillis();
        this.sramEveryInTower = props.progress().batteryEveryInTower().toMillis();
        this.catalogue = Achievements.catalogue().stream().map(a -> a.worded(props.brand().player(), props.brand().players())).toList();
        this.history = history;
        this.players = players;
        this.consoles = consoles;
        this.awake = consoles::awake;
        this.cartridges = cartridges;
        this.repo = repo;
        this.events = events;
        consoles.plusPlusEligible(userId -> players.aaaaPlusPlusUnlocked(userId) || repo.plusWins(userId).size() >= AaaaPlus.REWARDS.size());
        // Red's win is told by the battle hook as the battle ends: the save's flag flips only seconds before the credits
        // (which swap the WRAM bank out), so a once-a-second reading rarely saw it in his room.
        consoles.onBattle((userId, outcome) -> {
            Gen2Save save = saves.get(userId);
            List<HallOfFameEntry.Mon> team = save == null ? List.of()
                    : save.members().stream().filter(m -> !m.egg()).map(HallOfFameEntry.Mon::of).toList();
            if ("beaten".equals(outcome)) unlockNow(userId, "the-silent-summit");
            if ("beaten".equals(outcome) && save != null) repo.saveRedWin(userId, System.currentTimeMillis(), team);
            if ("beaten-plus".equals(outcome)) { // AAAA+: every win counts, the nth pays out the nth reward
                int n = repo.savePlusWin(userId, System.currentTimeMillis(), team);
                unlockNow(userId, "aaaa-plus");
                if (n >= AaaaPlus.REWARDS.size()) {
                    unlockNow(userId, "aaaa-plus-all");
                    players.markAaaaPlusPlusUnlocked(userId);
                    consoles.aaaaPlusPlus(userId);
                }
                String reward = AaaaPlus.reward(n);
                if (reward != null) gifts.add(userId, AaaaPlus.GIFT + n, 1);
                Map<String, Object> win = new HashMap<>(Map.of("user", userId, "number", n, "total", AaaaPlus.REWARDS.size()));
                if (reward != null) {
                    win.put("reward", reward);
                    win.put("dex", AaaaPlus.DEX.get(n - 1));
                }
                events.publishEvent(new LiveEvent("AAAA_PLUS_WIN", win));
            }
            if ("beaten-plus-plus".equals(outcome)) { // AAAA++: Lv 121 glitched summit boss; first win pays out Shiny Porygon2
                int n = repo.savePlusPlusWin(userId, System.currentTimeMillis(), team);
                if (n == 1) awardAaaaPlusPlusScore(userId); // before the unlock, whose events make open pages reload
                unlockNow(userId, "aaaa-plus-plus");
                Map<String, Object> win = new HashMap<>(Map.of("user", userId, "number", n));
                if (n == 1) {
                    consoles.glitch(userId);
                    gifts.add(userId, AaaaPlusPlus.GIFT, 1);
                    win.put("reward", AaaaPlusPlus.REWARD);
                    win.put("dex", AaaaPlusPlus.REWARD_DEX);
                    win.put("shiny", true);
                }
                events.publishEvent(new LiveEvent("AAAA_PLUS_PLUS_WIN", win));
            }
            if (save != null && ("beaten".equals(outcome) || "beaten-plus".equals(outcome) || "beaten-plus-plus".equals(outcome))) {
                Achievements.earnedAtRed(save, "beaten-plus-plus".equals(outcome)).forEach(id -> unlockNow(userId, id));
            }
        });
    }

    /** Runs at #1 (the longest-reign medal, profiles). */
    private final ReignRepository reigns;

    @Scheduled(fixedDelayString = "${pppp.jobs.progress:1s}")
    public void poll() {
        Set<String> running = consoles.running();
        samples.keySet().retainAll(running);
        // summaries stay when a console leaves memory: GET /game/state shows the last confirmed one until it boots
        // again (cleared on a player reset, forget()).
        saves.keySet().retainAll(running);
        sramSamples.keySet().retainAll(running);
        for (String userId : running) {
            try {
                GameProfile<?> profile = profile(userId);
                if (profile == null) continue;
                byte[] bytes = consoles.readBytes(userId, profile.ramStart(), profile.ramLength());
                Reading now = bytes == null ? null : read(profile, new Ram(profile.ramStart(), bytes));
                // Not in play (boot, title screen): keep the last reading. RAM is noisy while the game writes it,
                // so only a reading seen twice counts.
                if (now == null || !now.equals(samples.put(userId, now))) continue;
                if (!now.summary().equals(summaries.put(userId, now.summary()))) {
                    events.publishEvent(new LiveEvent("GAME_STATE", Map.of("user", userId, "state", now.summary())));
                }
                // A paused console's cartridge RAM cannot change: no need to write its .sav again, once its last
                // change is confirmed (a player who leaves /play right after a link battle still gets it counted).
                if (now.save() != null && profile instanceof PokemonGen2 && (consoles.isAwake(userId)
                        || srams.get(userId) == null || !srams.get(userId).equals(sramSamples.get(userId)))) {
                    readSram(userId, now.save());
                }
                record(userId, now.progress(), now.save());
            } catch (RuntimeException e) {
                log.warn("Progress poll failed for {}", userId, e);
            }
        }
        Set<String> awake = this.awake.get(); // on the brain: every worker's
        if (!awake.equals(online)) { // a console started, paused or resumed: the online flags changed
            online = awake;
            events.publishEvent(new LiveEvent("SCOREBOARD_CHANGED", scoreboard()));
        }
    }

    /**
     * Flushes and reads the player's battery save when it is due; it counts once two reads in a row agree. Every 5 s in
     * the Battle Tower, while linked and for two minutes after (the link battle record lives only there), else every
     * minute.
     */
    private void readSram(String userId, Gen2Save save) {
        long now = System.currentTimeMillis();
        boolean fast = save.map() != null && save.map().startsWith("BATTLE_TOWER") || linkFast.getOrDefault(userId, 0L) > now;
        long due = fast ? Math.min(sramEveryInTower, sramEvery) : sramEvery;
        if (now - sramReadAt.getOrDefault(userId, 0L) < due) return;
        sramReadAt.put(userId, now);
        Gen2Save.Sram read = PokemonGen2.sram(save.crystal(), consoles.batterySave(userId), save.curBox());
        if (read != null && read.equals(sramSamples.put(userId, read))) srams.put(userId, read);
    }

    /** Awards what this reading has beyond everything the player was awarded before. */
    public void record(String userId, Progress now) {
        record(userId, now, null);
    }

    /**
     * Like {@link #record(String, Progress)}, and for a Gen 2 save also unlocks achievements and rates it. The
     * achievements that look at a moment (the Hall of Fame, beating Red) compare it with the previous save
     * recorded for this player while their console stays in memory.
     */
    public synchronized void record(String userId, Progress now, Gen2Save save) {
        boolean changed = award(userId, now);
        if (save != null) {
            Gen2Save before = saves.put(userId, save);
            changed |= rate(userId, before, save) | card(userId, save);
            hallOfFameMoment(userId, before, save);
        }
        if (changed) events.publishEvent(new LiveEvent("SCOREBOARD_CHANGED", scoreboard()));
    }

    /**
     * Dates a new Hall of Fame entry (its team is in the battery save). Only where it happens (the HALL_OF_FAME map): a
     * Reset onto an older save can flip the same value elsewhere. Wins over Red: the battle hook, in the constructor.
     */
    private void hallOfFameMoment(String userId, Gen2Save before, Gen2Save save) {
        if (before == null) return;
        long at = System.currentTimeMillis();
        if (save.hallOfFame() > before.hallOfFame() && "HALL_OF_FAME".equals(save.map())) {
            repo.saveChampion(userId, save.hallOfFame(), at);
        }
    }

    /**
     * Every Hall of Fame entry of every player who reached it (from their battery save, dated when it was seen
     * happen, the first by their Champion of Johto achievement) and every win over Red, newest first; undated ones last.
     */
    public List<HallOfFameEntry> hallOfFame() {
        List<HallOfFameEntry> out = new ArrayList<>();
        for (ScoreRow row : scoreboard()) {
            String user = row.userId();
            if (row.medals().contains("champion-of-johto") && profile(user) instanceof PokemonGen2 g) {
                Map<Integer, Long> dates = repo.championDates(user);
                Long first = unlocked.computeIfAbsent(user, repo::achievements).get("champion-of-johto");
                if (first != null) dates.putIfAbsent(1, first);
                g.hallOfFame(consoles.savedBattery(user)).forEach((n, team) ->
                        out.add(new HallOfFameEntry(user, HallOfFameEntry.ELITE_FOUR, n, dates.getOrDefault(n, 0L), team)));
            }
            int n = 0;
            for (var win : repo.redWins(user).entrySet()) {
                out.add(new HallOfFameEntry(user, HallOfFameEntry.RED, ++n, win.getKey(), win.getValue()));
            }
            n = 0;
            for (var win : repo.plusWins(user).entrySet()) {
                n++;
                out.add(new HallOfFameEntry(user, HallOfFameEntry.AAAA_PLUS, n, win.getKey(), win.getValue(),
                        AaaaPlus.reward(n), AaaaPlus.reward(n) == null ? null : AaaaPlus.DEX.get(n - 1)));
            }
            n = 0;
            for (var win : repo.plusPlusWins(user).entrySet()) {
                n++;
                out.add(new HallOfFameEntry(user, HallOfFameEntry.AAAA_PLUS_PLUS, n, win.getKey(), win.getValue(),
                        n == 1 ? AaaaPlusPlus.REWARD : null, n == 1 ? AaaaPlusPlus.REWARD_DEX : null));
            }
        }
        out.sort(Comparator.comparingLong(HallOfFameEntry::at).reversed()
                .thenComparing(Comparator.comparingInt(HallOfFameEntry::number).reversed()));
        return out;
    }

    /** A trainer class's picture (PlayerPic) from the player's cartridge; null for other games. */
    public byte[] trainerPic(String userId, int trainerClass) {
        return profile(userId) instanceof PokemonGen2 g ? g.trainerPic(trainerClass) : null;
    }

    /** True when the player holds the achievement. */
    public boolean has(String userId, String achievementId) {
        return unlocked.computeIfAbsent(userId, repo::achievements).containsKey(achievementId);
    }

    /** True when it scored something. */
    private boolean award(String userId, Progress now) {
        Progress before = awarded.computeIfAbsent(userId, repo::progress);
        Progress after = before.merge(now);
        if (after.equals(before)) return false;
        List<ScoreEvent> scored = score(userId, before, after, System.currentTimeMillis());
        repo.award(userId, after, scored);
        awarded.put(userId, after);
        scored.forEach(e -> events.publishEvent(new LiveEvent("PROGRESS", e)));
        return !scored.isEmpty();
    }

    /**
     * Stores the card (party, location, play time, badges) when it changed; true when the scoreboard shows the
     * change. The play time alone changes every minute, so it is stored but not pushed; HP is pushed as the
     * scoreboard shows it (a percentage), and only from a confirmed reading like everything else.
     */
    private boolean card(String userId, Gen2Save save) {
        TrainerCard now = new TrainerCard(save.members(), save.location(), PokemonGen2.playTime(save),
                save.johtoBadges(), save.kantoBadges(), save.trainerName(), save.pin(), save.spot(), cableClub(save));
        TrainerCard was = cards.computeIfAbsent(userId, repo::card);
        if (now.equals(was)) return false;
        repo.saveCard(userId, now);
        cards.put(userId, now);
        return !members(now).equals(members(was)) || !Objects.equals(now.location(), was.location())
                || now.johtoBadges() != was.johtoBadges() || now.kantoBadges() != was.kantoBadges()
                || !Objects.equals(now.trainerName(), was.trainerName()) || now.cableClub() != was.cableClub();
    }

    /** TrainerCard.cableClub of a reading: the story flags that open the Cable Club, furthest first. */
    static int cableClub(Gen2Save save) {
        if (save.flags().contains(Gen2Save.EVENT_GAVE_MYSTERY_EGG_TO_ELM)) return TrainerCard.CABLE_CLUB_OPEN;
        if (save.flags().contains(Gen2Save.EVENT_GOT_MYSTERY_EGG_FROM_MR_POKEMON)) return 2;
        return save.gotStarter() ? 1 : 0;
    }

    /**
     * Whether the player can use a Cable Club: always for games without one to wait for, and for Gold, Silver and
     * Crystal once they gave Elm the Mystery Egg (their last confirmed reading, kept while they are away).
     */
    public boolean cableClubOpen(String userId) {
        String mode = cableClubMode(userId);
        if (mode != null) return mode.equals(OPEN);
        if (!(profile(userId) instanceof PokemonGen2)) return true;
        return gameCableClub(userId) >= TrainerCard.CABLE_CLUB_OPEN;
    }

    /** Where their game is on the way to the Cable Club (0-3, 3 open); -1 for games without one. */
    public int gameCableClub(String userId) {
        if (!(profile(userId) instanceof PokemonGen2)) return -1;
        return cableClub(cards.computeIfAbsent(userId, repo::card), logs.computeIfAbsent(userId, repo::log));
    }

    public static final String OPEN = "OPEN", LOCKED = "LOCKED";
    private final dev.pppp.repository.PlayerRepository players;
    /** Admin Cable Club settings (pibs:player:{userId} cableClub), "" for none: read once per player. */
    private final Map<String, String> clubModes = new ConcurrentHashMap<>();

    /** An admin's Cable Club setting for the player: OPEN, LOCKED, or null (their game decides). */
    public String cableClubMode(String userId) {
        String m = clubModes.computeIfAbsent(userId, id -> java.util.Objects.requireNonNullElse(players.cableClub(id), ""));
        return m.isEmpty() ? null : m;
    }

    /** Sets (OPEN, LOCKED) or clears (null) the admin's Cable Club setting; everyone's scoreboard shows the change. */
    public void setCableClubMode(String userId, String mode) {
        if (mode != null && !mode.equals(OPEN) && !mode.equals(LOCKED)) throw new IllegalArgumentException("Mode must be OPEN, LOCKED or AUTO");
        players.saveCableClub(userId, mode);
        clubModes.put(userId, mode == null ? "" : mode);
        events.publishEvent(new Forgotten(userId, false));
        events.publishEvent(new LiveEvent("SCOREBOARD_CHANGED", scoreboard()));
    }

    /** The row's Cable Club step with the admin's setting applied: OPEN shows open, LOCKED never does. */
    private int clubStep(String userId, int game) {
        String mode = cableClubMode(userId);
        if (OPEN.equals(mode)) return TrainerCard.CABLE_CLUB_OPEN;
        if (LOCKED.equals(mode)) return Math.max(0, Math.min(game, TrainerCard.CABLE_CLUB_OPEN - 1));
        return game;
    }

    /**
     * The card's Cable Club step, or open for a card saved before the step existed (it reads 0) when the player has
     * a badge (Elm gets the egg before Violet's gym) or ever linked.
     */
    static int cableClub(TrainerCard card, TrainerLog log) {
        boolean shows = card.johtoBadges() != 0 || card.kantoBadges() != 0
                || log != null && (log.trades() + log.linkWins() + log.linkLosses() > 0);
        return shows ? TrainerCard.CABLE_CLUB_OPEN : card.cableClub();
    }

    private static List<ScoreRow.Member> members(TrainerCard card) {
        return card.party().stream().map(ScoreRow.Member::of).toList();
    }

    /** Unlocks what the save earns for the first time and stores its Trainer Score; true when either changed. */
    private boolean rate(String userId, Gen2Save before, Gen2Save save) {
        TrainerLog logBefore = logs.computeIfAbsent(userId, repo::log);
        TrainerLog log = log(userId, before, save);
        long at = System.currentTimeMillis();
        List<ScoreEvent> battles = battles(userId, logBefore == null ? TrainerLog.EMPTY : logBefore, log, at);
        Map<String, Long> had = unlocked.computeIfAbsent(userId, repo::achievements);
        TrainerScore was = trainers.computeIfAbsent(userId, repo::trainer), score = TrainerScoring.best(was, TrainerScoring.score(save));
        if (had.containsKey("aaaa-plus-plus") && score.score() < TrainerScoring.S_PLUS) {
            score = TrainerScoring.withAaaaPlusPlus(score);
        }
        Map<String, Long> fresh = new LinkedHashMap<>();
        Achievements.Moment moment = new Achievements.Moment(before, save, log, srams.get(userId));
        Map<String, Integer> progress = Achievements.progress(moment);
        if (!progress.equals(counts.computeIfAbsent(userId, repo::counts))) {
            repo.saveCounts(userId, progress);
            counts.put(userId, progress);
        }
        Achievements.earned(moment).stream()
                .filter(id -> !had.containsKey(id)).forEach(id -> fresh.put(id, at));
        if (fresh.isEmpty() && score.equals(was) && battles.isEmpty()) return false;
        Map<String, Long> all = new HashMap<>(had);
        all.putAll(fresh);
        List<ScoreEvent> feed = new ArrayList<>(battles);
        fresh.keySet().forEach(id -> feed.add(new ScoreEvent(userId, "ACHIEVEMENT", name(id), Achievements.points(id), at)));
        if (!score.title().equals(was.title())) {
            feed.add(new ScoreEvent(userId, "TITLE", score.title() + " (" + score.grade() + ")", 0, at));
        }
        repo.rate(userId, score, fresh, rank(score, all), feed);
        if (!fresh.isEmpty()) repo.saveMilestones(userId, fresh.keySet(), save.playHours() * 60 + save.playMinutes());
        unlocked.put(userId, all);
        trainers.put(userId, score);
        fresh.keySet().forEach(id -> events.publishEvent(new LiveEvent("ACHIEVEMENT_UNLOCKED", Map.of("user", userId,
                "id", id, "name", name(id), "points", Achievements.points(id), "at", at))));
        feed.forEach(e -> events.publishEvent(new LiveEvent("PROGRESS", e)));
        return true;
    }

    /** Awards the AAAA++ Trainer Score bonus (enough to reach S+ / Pokémon Master) immediately on first win. */
    private synchronized void awardAaaaPlusPlusScore(String userId) {
        TrainerScore was = trainers.computeIfAbsent(userId, repo::trainer);
        TrainerScore boosted = TrainerScoring.withAaaaPlusPlus(was);
        if (boosted.equals(was)) return;
        Map<String, Long> all = unlocked.computeIfAbsent(userId, repo::achievements);
        long at = System.currentTimeMillis();
        List<ScoreEvent> feed = boosted.title().equals(was.title()) ? List.of()
                : List.of(new ScoreEvent(userId, "TITLE", boosted.title() + " (" + boosted.grade() + ")", 0, at));
        repo.rate(userId, boosted, Map.of(), rank(boosted, all), feed);
        trainers.put(userId, boosted);
        feed.forEach(e -> events.publishEvent(new LiveEvent("PROGRESS", e)));
    }

    /**
     * A link cable went in (their battery saves are read every 5 s from now until two minutes after it comes out): each
     * Pib is the other's partner from this moment, whether or not a reading of their game
     * gets confirmed during the session (sessions can be a few seconds), and the link achievements that need only
     * that (Plugged In, Social Butterfly) unlock for both at once.
     */
    @EventListener
    public void onLink(LiveEvent event) {
        if (!"LINK_SESSION".equals(event.type()) || !(event.payload() instanceof LinkState.SessionEvent s)) return;
        if ("ENDED".equals(s.status())) {
            long until = System.currentTimeMillis() + LINK_AFTERGLOW;
            linkFast.put(s.a(), until);
            linkFast.put(s.b(), until);
        }
        if (!"STARTED".equals(s.status())) return;
        linkFast.put(s.a(), Long.MAX_VALUE);
        linkFast.put(s.b(), Long.MAX_VALUE);
        linked(s.a(), s.b());
        linked(s.b(), s.a());
    }

    /**
     * Partners recorded only on one side before links were recorded at plug-in time: give the other side theirs
     * (and its link achievements). Runs once at start-up; a no-op when every pair is already mutual. A partner no
     * longer on the scoreboard (reset) is left alone, or each start-up would bring their run back.
     */
    @EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void backfillPartners() {
        List<String> players = repo.ranking();
        for (String userId : players) {
            TrainerLog log = repo.log(userId);
            if (log != null) log.partners().stream().filter(players::contains).forEach(p -> linked(p, userId));
        }
    }

    private synchronized void linked(String userId, String partner) {
        TrainerLog was = logs.computeIfAbsent(userId, repo::log);
        if (was == null) was = TrainerLog.EMPTY;
        if (was.partners().contains(partner)) return;
        Set<String> partners = new HashSet<>(was.partners());
        partners.add(partner);
        TrainerLog now = new TrainerLog(was.contacts(), was.hatched(), Set.copyOf(partners), was.trades(),
                was.crossVersion(), was.eliteFour(), was.linkWins(), was.linkLosses(), was.shinies());
        repo.saveLog(userId, now);
        logs.put(userId, now);
        unlock(userId, Achievements.earnedFromLog(now));
        events.publishEvent(new LiveEvent("SCOREBOARD_CHANGED", scoreboard()));
    }

    /** Unlocks an achievement told by an event rather than a reading (Wonder Trade's), once. */
    public synchronized void unlockNow(String userId, String achievementId) {
        unlock(userId, List.of(achievementId));
    }

    /** Unlocks these achievements for the player (those not unlocked yet), keeping their Trainer Score. */
    private void unlock(String userId, List<String> ids) {
        Map<String, Long> had = unlocked.computeIfAbsent(userId, repo::achievements);
        long at = System.currentTimeMillis();
        Map<String, Long> fresh = new LinkedHashMap<>();
        ids.stream().filter(id -> !had.containsKey(id)).forEach(id -> fresh.put(id, at));
        if (fresh.isEmpty()) return;
        Map<String, Long> all = new HashMap<>(had);
        all.putAll(fresh);
        TrainerScore score = trainers.computeIfAbsent(userId, repo::trainer);
        List<ScoreEvent> feed = new ArrayList<>();
        fresh.keySet().forEach(id -> feed.add(new ScoreEvent(userId, "ACHIEVEMENT", name(id), Achievements.points(id), at)));
        repo.rate(userId, score, fresh, rank(score, all), feed);
        unlocked.put(userId, all);
        fresh.keySet().forEach(id -> events.publishEvent(new LiveEvent("ACHIEVEMENT_UNLOCKED", Map.of("user", userId,
                "id", id, "name", name(id), "points", Achievements.points(id), "at", at))));
        feed.forEach(e -> events.publishEvent(new LiveEvent("PROGRESS", e)));
    }

    /** Two Pibs' link battles against each other: wins each, and the newest few (LINK_WIN entries: user won, detail lost). */
    public record Versus(String a, String b, int aWins, int bWins, List<ScoreEvent> recent) {}

    /** a and b's head-to-head, from the LINK_WIN feed entries naming the other (battles before those existed are not in it). */
    public Versus versus(String a, String b) {
        List<ScoreEvent> between = repo.newestOfType("LINK_WIN").stream()
                .filter(e -> e.user().equals(a) && b.equals(e.detail()) || e.user().equals(b) && a.equals(e.detail()))
                .toList();
        int aWins = (int) between.stream().filter(e -> e.user().equals(a)).count();
        return new Versus(a, b, aWins, between.size() - aWins, between.stream().limit(5).toList());
    }

    /**
     * A LINK_WIN feed entry (LINK_WIN points) per link battle the save's record gained since the last read: one entry per
     * battle, the winner's, naming the loser; losses only count in the record (the loser's game reports them too, and
     * two entries for one battle read twice in the feed). detail: the opponent's user id (on the cable now, else the
     * last one there, else their only partner ever), or "" when unknown. At most a few per read, so an old save's first
     * read does not flood the feed. Only the first win over a Pib each day (pppp.days.zone) pays: beating the same one
     * again and again was free points.
     */
    private List<ScoreEvent> battles(String userId, TrainerLog was, TrainerLog now, long at) {
        String partner = consoles.linkedWith(userId);
        if (partner == null) partner = lastPartner.get(userId);
        if (partner == null) partner = now.partners().size() == 1 ? now.partners().iterator().next() : "";
        List<ScoreEvent> out = new ArrayList<>();
        if (now.linkWins() <= was.linkWins()) return out;
        boolean paid = !partner.isEmpty() && beatenToday(userId, partner, at);
        for (int i = was.linkWins(); i < Math.min(now.linkWins(), was.linkWins() + 3); i++) {
            out.add(new ScoreEvent(userId, "LINK_WIN", partner, paid ? 0 : LINK_WIN, at));
            paid = !partner.isEmpty();
        }
        return out;
    }

    private boolean beatenToday(String userId, String partner, long at) {
        LocalDate today = day(at);
        return repo.newestOfType("LINK_WIN").stream()
                .anyMatch(e -> e.user().equals(userId) && partner.equals(e.detail()) && day(e.at()).equals(today));
    }

    private LocalDate day(long at) {
        return Instant.ofEpochMilli(at).atZone(zone).toLocalDate();
    }

    /**
     * Takes back what rematches were paid before they stopped counting (brain only). Runs again now and then: a console
     * worker still on the older version during a deploy pays them once more.
     */
    @Scheduled(fixedDelay = 10, timeUnit = TimeUnit.MINUTES)
    public void unpayRematches() {
        if (!brain) return;
        long n = repo.unpayRematches(zone);
        if (n == 0) return;
        log.info("Link battle rematches: took back the points of {}", n);
        events.publishEvent(new LiveEvent("SCOREBOARD_CHANGED", scoreboard()));
    }

    /** Updates and stores the player's {@link TrainerLog} with this reading. */
    private TrainerLog log(String userId, Gen2Save before, Gen2Save save) {
        TrainerLog was = logs.computeIfAbsent(userId, repo::log);
        String partner = consoles.linkedWith(userId);
        if (partner != null) lastPartner.put(userId, partner);
        boolean otherVersion = partner != null && !Objects.equals(version(userId), version(partner));
        TrainerLog now = Achievements.log(was, before, save, partner, otherVersion, srams.get(userId));
        if (was != null) record(userId, was, now, before, save);
        if (!now.equals(was)) {
            repo.saveLog(userId, now);
            logs.put(userId, now);
            // The link record is on every scoreboard row: tell everyone when it moves.
            if (!ScoreRow.Link.of(now).equals(ScoreRow.Link.of(was))) events.publishEvent(new LiveEvent("SCOREBOARD_CHANGED", scoreboard()));
        }
        return now;
    }

    /**
     * The link history (LinkHistoryRepository) from what this reading moved: each link battle won or lost (the battery
     * save's record; both teams as last read: the game keeps no list of who fought), and each Pokémon a link trade
     * brought (a new OT and DVs in a trade room, as TrainerLog counts them), with the one that left.
     */
    private void record(String userId, TrainerLog was, TrainerLog now, Gen2Save before, Gen2Save save) {
        String with = consoles.linkedWith(userId);
        if (with == null) with = lastPartner.get(userId);
        long at = System.currentTimeMillis();
        Gen2Save theirs = with == null ? null : saves.get(with);
        for (int i = was.linkWins(); i < Math.min(now.linkWins(), was.linkWins() + 3); i++) {
            history.add(userId, new dev.pppp.model.LinkEvent("BATTLE", at, with, "WIN", team(save), team(theirs), null, null));
        }
        for (int i = was.linkLosses(); i < Math.min(now.linkLosses(), was.linkLosses() + 3); i++) {
            history.add(userId, new dev.pppp.model.LinkEvent("BATTLE", at, with, "LOSS", team(save), team(theirs), null, null));
        }
        if (before == null || now.trades() <= was.trades()) return;
        Set<List<Integer>> had = new HashSet<>(), has = new HashSet<>();
        before.slots().forEach(x -> had.add(List.of(x.ot(), x.dvs())));
        save.slots().forEach(x -> has.add(List.of(x.ot(), x.dvs())));
        List<Gen2Save.Slot> got = save.slots().stream().filter(x -> !had.contains(List.of(x.ot(), x.dvs()))).toList(),
                gave = before.slots().stream().filter(x -> !has.contains(List.of(x.ot(), x.dvs()))).toList();
        for (int i = 0; i < got.size(); i++) {
            history.add(userId, new dev.pppp.model.LinkEvent("TRADE", at, with, null, null, null,
                    i < gave.size() ? mon(gave.get(i)) : null, mon(got.get(i))));
        }
    }

    private static List<dev.pppp.model.LinkEvent.Mon> team(Gen2Save save) {
        return save == null ? List.of() : save.slots().stream().filter(x -> !x.egg()).map(ProgressTracker::mon).toList();
    }

    private static dev.pppp.model.LinkEvent.Mon mon(Gen2Save.Slot x) {
        return new dev.pppp.model.LinkEvent.Mon(x.species(), x.level(), x.shiny());
    }

    /**
     * A player's link history, newest first. The first time it is asked for, the battles from before it was kept are
     * filled in from the activity stream: each LINK_WIN names the winner (user) and the loser (detail), with its time;
     * their teams were never kept. Trades from then were only counted, so they cannot be.
     */
    public List<dev.pppp.model.LinkEvent> linkHistory(String userId) {
        List<dev.pppp.model.LinkEvent> now = history.all(userId);
        long since = now.stream().mapToLong(dev.pppp.model.LinkEvent::at).min().orElse(Long.MAX_VALUE);
        List<dev.pppp.model.LinkEvent> older = repo.newestOfType("LINK_WIN").stream()
                .filter(e -> e.at() < since && (e.user().equals(userId) || userId.equals(e.detail())))
                .map(e -> e.user().equals(userId)
                        ? new dev.pppp.model.LinkEvent("BATTLE", e.at(), e.detail().isEmpty() ? null : e.detail(), "WIN", null, null, null, null)
                        : new dev.pppp.model.LinkEvent("BATTLE", e.at(), e.user(), "LOSS", null, null, null, null))
                .toList();
        return history.fillOnce(userId, older) && !older.isEmpty() ? history.all(userId) : now;
    }

    /** "Gold", "Silver", "Crystal", or the cartridge id for other games. */
    private String version(String userId) {
        return profile(userId) instanceof PokemonGen2 g ? g.version() : consoles.game(userId);
    }

    /** The pibs:scoreboard score: Trainer Score first, achievement points break ties. Only a tie-break now: scoreboard() ranks by the uncapped total. */
    private static long rank(TrainerScore score, Map<String, Long> unlocked) {
        return score.score() * 10_000L + points(unlocked);
    }

    private static int points(Map<String, Long> unlocked) {
        return unlocked.keySet().stream().mapToInt(Achievements::points).sum();
    }

    private static String name(String id) {
        return Achievements.catalogue().stream().filter(a -> a.id().equals(id)).findFirst().orElseThrow().name();
    }

    /** The per-step points of everything awarded: what {@link #score} added up over time. */
    static int points(Progress p) {
        return BADGE * p.badges().size() + CAUGHT * p.caught().size() + SEEN * p.seen().size()
                + LEVEL_MILESTONE * (p.level() / LEVEL_STEP) + (p.hallOfFame() ? HALL_OF_FAME : 0);
    }

    /** The scored steps from before to after. */
    static List<ScoreEvent> score(String userId, Progress before, Progress after, long at) {
        List<ScoreEvent> out = new ArrayList<>();
        fresh(before.badges(), after.badges()).forEach(b -> out.add(new ScoreEvent(userId, "BADGE", b, BADGE, at)));
        fresh(before.caught(), after.caught()).forEach(s -> out.add(new ScoreEvent(userId, "CAUGHT", s, CAUGHT, at)));
        fresh(before.seen(), after.seen()).forEach(s -> out.add(new ScoreEvent(userId, "SEEN", s, SEEN, at)));
        for (int l = (before.level() / LEVEL_STEP + 1) * LEVEL_STEP; l <= after.level(); l += LEVEL_STEP) {
            out.add(new ScoreEvent(userId, "LEVEL", Integer.toString(l), LEVEL_MILESTONE, at));
        }
        if (after.hallOfFame() && !before.hallOfFame()) out.add(new ScoreEvent(userId, "HALL_OF_FAME", "", HALL_OF_FAME, at));
        return out;
    }

    private static List<String> fresh(Set<String> before, Set<String> after) {
        return after.stream().filter(n -> !before.contains(n)).toList();
    }

    /** Drops what this tracker remembers about the player (after their stored progress was deleted). */
    public void forget(String userId) {
        samples.remove(userId);
        summaries.remove(userId);
        awarded.remove(userId);
        unlocked.remove(userId);
        trainers.remove(userId);
        saves.remove(userId);
        cards.remove(userId);
        counts.remove(userId);
        logs.remove(userId);
        srams.remove(userId);
        linkFast.remove(userId);
        sramSamples.remove(userId);
        sramReadAt.remove(userId);
        clubModes.remove(userId);
        reigns.forget(userId);
        events.publishEvent(new Forgotten(userId, true));
        events.publishEvent(new LiveEvent("SCOREBOARD_CHANGED", scoreboard()));
    }

    /** forget (all) or setCableClubMode (not all) ran here: console workers drop theirs too (WorkerHub). */
    public record Forgotten(String userId, boolean all) {}

    /**
     * Another process wrote the player's stored progress (a console worker samples their game): read it from Redis
     * again. The readings, which only the process running the console has, stay.
     */
    public void forgetStored(String userId) {
        awarded.remove(userId);
        unlocked.remove(userId);
        trainers.remove(userId);
        cards.remove(userId);
        counts.remove(userId);
        logs.remove(userId);
        clubModes.remove(userId);
    }

    /** The brain's copy of a console worker's last confirmed reading (its GAME_STATE event). */
    public void confirmed(String userId, GameSummary summary) {
        summaries.put(userId, summary);
    }

    /**
     * A player on the town map for the sign-in page: their spot (null before their first reading on a map), their
     * cartridge, whether online, and their party's species (eggs aside) in order.
     */
    public record OnMap(String userId, dev.pppp.model.MapPin pin, dev.pppp.model.MapSpot spot, String game,
                        boolean online, List<Integer> party) {}

    /** Every player who picked a game, where they last were. */
    public void awake(Supplier<Set<String>> awake) {
        this.awake = awake;
    }

    public List<OnMap> onMap() {
        Set<String> running = awake.get();
        List<OnMap> out = new ArrayList<>();
        for (String userId : repo.ranking()) {
            TrainerCard c = cards.computeIfAbsent(userId, repo::card);
            // Spots read before indoor ones became the door outside may still be indoors: unknown until the next one.
            var spot = c.spot() != null && art() != null && !art().outdoor(c.spot().map()) ? null : c.spot();
            out.add(new OnMap(userId, c.pin(), spot, consoles.game(userId), running.contains(userId),
                    c.party().stream().filter(m -> !m.egg()).map(dev.pppp.model.PartyMon::species).toList()));
        }
        return out;
    }

    private volatile Gen2MapArt mapArt; // from the uploaded Crystal cartridge, loaded on first use

    /**
     * A map of Crystal as the game draws it (PNG), for the sign-in page's camera: time 0 morning, 1 day, 2 night;
     * margin blocks of the map's border round it. Null without a Crystal cartridge or for an unknown map.
     */
    public byte[] mapArt(String map, int time, int margin) {
        Gen2MapArt art = art();
        return art == null ? null : art.png(map, time, margin);
    }

    /** The Pokégear town map of Johto or Kanto (Gen2MapArt#townMap) as a PNG; or null. */
    public byte[] townMap(boolean kanto) {
        Gen2MapArt art = art();
        return art == null ? null : art.townMap(kanto);
    }

    /** Neighbours, NPCs, tall grass and wild Pokémon of a Crystal map at a time of day (Gen2MapArt.Info); or null. */
    public Object mapInfo(String map, int time, int margin) {
        Gen2MapArt art = art();
        return art == null ? null : art.info(map, time, margin);
    }

    /** PNG sheet of a Crystal overworld sprite in a palette at a time of day; or null. */
    public byte[] npcSheet(int sprite, int palette, int time) {
        Gen2MapArt art = art();
        return art == null ? null : art.npcSheet(sprite, palette, time);
    }

    private Gen2MapArt art() {
        Gen2MapArt art = mapArt;
        if (art == null) {
            for (var c : cartridges.list()) {
                try {
                    byte[] rom = Files.readAllBytes(cartridges.require(c.id()));
                    if (Gen2MapArt.fits(rom)) art = mapArt = new Gen2MapArt(rom);
                } catch (IOException | RuntimeException e) {
                    log.warn("Could not read {} for the map art", c.id(), e);
                }
                if (art != null) break;
            }
        }
        return art;
    }

    /** PNG sprite of a cartridge's game, by icon id (a Pokédex number), for the public sign-in page; or null. */
    public byte[] iconOf(String cartridgeId, int id) {
        GameProfile<?> profile = profiles.computeIfAbsent(cartridgeId, this::load).orElse(null);
        return profile == null ? null : profile.icon(id);
    }

    /** PNG sheet of a cartridge's player walking around, for the public sign-in page; or null. */
    public byte[] playerSpriteOf(String cartridgeId) {
        GameProfile<?> profile = profiles.computeIfAbsent(cartridgeId, this::load).orElse(null);
        return profile == null ? null : profile.playerSprite();
    }

    /** Pokémon caught by every player, added up (each player's caught species). */
    public int caughtByAll() {
        int n = 0;
        for (String userId : repo.ranking()) n += awarded.computeIfAbsent(userId, repo::progress).caught().size();
        return n;
    }

    /** Each player's trainer log (eggs hatched, shinies; metrics). */
    public List<TrainerLog> logs() {
        return repo.ranking().stream().map(id -> logs.computeIfAbsent(id, repo::log)).filter(Objects::nonNull).toList();
    }

    /** Each player's in-game play time, in minutes, when they unlocked the achievement (metrics); unknown ones left out. */
    public List<Integer> minutesTo(String achievementId) {
        return repo.ranking().stream().map(id -> repo.milestones(id).get(achievementId)).filter(Objects::nonNull).toList();
    }

    /** Each achievement's share of the players on the scoreboard who have it, in percent (one decimal). */
    private Map<String, Double> shares() {
        List<String> all = repo.ranking();
        Map<String, Integer> n = new HashMap<>();
        for (String id : all) unlocked.computeIfAbsent(id, repo::achievements).keySet().forEach(a -> n.merge(a, 1, Integer::sum));
        Map<String, Double> out = new HashMap<>();
        n.forEach((a, c) -> out.put(a, Math.round(c * 1000.0 / all.size()) / 10.0));
        return out;
    }

    /** How many players on the scoreboard have unlocked the achievement (metrics). */
    public long unlockedBy(String achievementId) {
        return repo.ranking().stream().filter(id -> unlocked.computeIfAbsent(id, repo::achievements).containsKey(achievementId)).count();
    }

    /** Every player who picked a game, best Trainer Score first (then achievement points). */
    public List<ScoreRow> scoreboard() {
        Set<String> running = awake.get(); // "online": playing now; a paused console is offline
        List<ScoreRow> rows = new ArrayList<>();
        String reignHolder = reigns.holder(System.currentTimeMillis());
        Map<String, Integer> rematches = repo.rematches();
        for (String userId : repo.ranking()) {
            Progress p = awarded.computeIfAbsent(userId, repo::progress);
            TrainerScore t = trainers.computeIfAbsent(userId, repo::trainer);
            Map<String, Long> a = unlocked.computeIfAbsent(userId, repo::achievements);
            TrainerCard c = cards.computeIfAbsent(userId, repo::card);
            TrainerLog log = logs.computeIfAbsent(userId, repo::log);
            int linkPoints = log == null ? 0 : Math.max(0, log.linkWins() - rematches.getOrDefault(userId, 0)) * LINK_WIN;
            rows.add(new ScoreRow(userId, points(p) + linkPoints, p.badges().size(), p.caught().size(), p.seen().size(),
                    consoles.game(userId), running.contains(userId), t.score(), t.title(), t.grade(), points(a),
                    a.size(), members(c), c.location(), c.playTime(), c.johtoBadges(), c.kantoBadges(), c.trainerName(),
                    ScoreRow.Link.of(log), profile(userId) instanceof PokemonGen2 ? clubStep(userId, cableClub(c, log))
                            : cableClubMode(userId) == null ? -1 : clubStep(userId, TrainerCard.CABLE_CLUB_OPEN),
                    Stream.concat(ScoreRow.MEDALS.stream().filter(a::containsKey),
                            userId.equals(reignHolder) ? Stream.of(ScoreRow.LONGEST_REIGN) : Stream.empty()).toList()));
        }
        // Ranked by the uncapped total (activity points + achievement points); the capped Trainer Score order of
        // pibs:scoreboard breaks ties (the sort is stable).
        rows.sort(java.util.Comparator.comparingInt((ScoreRow r) -> r.points() + r.achievementPoints()).reversed());
        return rows;
    }

    /** The player's Trainer Score and the achievement catalogue with their unlock times. */
    public PlayerAchievements achievements(String userId) {
        Map<String, Long> a = unlocked.computeIfAbsent(userId, repo::achievements);
        List<Achievement> all = catalogue.stream().map(x -> x.seenBy(a.get(x.id()))).toList();
        return new PlayerAchievements(userId, trainers.computeIfAbsent(userId, repo::trainer), points(a), a.size(), all);
    }

    /** {@link #achievements} of another player; NotFoundException when they are not on the scoreboard. */
    public PlayerAchievements achievementsOf(String userId) {
        if (!repo.ranking().contains(userId)) throw new NotFoundException("No player " + userId);
        return achievements(userId);
    }

    /**
     * A player's page: their scoreboard row, party, achievements, stats and newest activity; NotFoundException
     * when they are not on the scoreboard. Progress towards an achievement only where the stored counts give it.
     */
    /** Where a player on the scoreboard is on the Pokégear town map, or null (off the map, no reading yet); 404 for anyone else. */
    public dev.pppp.model.MapPin pin(String userId) {
        if (!repo.ranking().contains(userId)) throw new NotFoundException("No player " + userId);
        return cards.computeIfAbsent(userId, repo::card).pin();
    }

    /** viewer: who asks; only the owner sees their party's Hidden Power. */
    public PlayerProfile playerProfile(String userId, String viewer) {
        ScoreRow row = scoreboard().stream().filter(r -> r.userId().equals(userId)).findFirst()
                .orElseThrow(() -> new NotFoundException("No player " + userId));
        TrainerCard card = withDetail(userId, cards.computeIfAbsent(userId, repo::card));
        TrainerLog log = logs.computeIfAbsent(userId, repo::log);
        Map<String, Long> a = unlocked.computeIfAbsent(userId, repo::achievements);
        Map<String, Integer> done = counts.computeIfAbsent(userId, repo::counts);
        Map<String, Double> shares = shares();
        List<PlayerProfile.Entry> entries = catalogue.stream().map(c -> c.seenBy(a.get(c.id()))).map(x -> {
            Integer goal = x.hidden() ? null : Achievements.goal(x.id(), row.game() != null && row.game().toLowerCase().contains("crystal"));
            // The Pokédex counts are the scoreboard's caught count, the one shown everywhere else.
            Integer stored = Set.of("rookie", "field-researcher", "dex-holder").contains(x.id()) ? Integer.valueOf(row.caught()) : done.get(x.id()); // boxed: an int here would unbox the map's null
            Integer progress = goal == null ? null : Math.min(goal, stored != null ? stored : switch (x.id()) {
                // before the first reading that stored counts: what the scoreboard and the log already know
                case "back-to-kanto" -> Integer.bitCount(card.kantoBadges());
                case "breeder" -> log.hatched();
                case "social-butterfly" -> log.partners().size();
                case "trader" -> log.trades();
                case "colosseum-regular" -> log.linkWins();
                default -> 0;
            });
            return new PlayerProfile.Entry(x.id(), x.category(), x.name(), x.description(), x.points(), x.rarity(),
                    x.hidden(), x.unlockedAt() != null, progress, goal, shares.getOrDefault(x.id(), 0.0));
        }).toList();
        List<PartyMon> party = card.party();
        if (userId.equals(viewer) && party != null) party = party.stream().map(m -> m.detail() == null ? m
                : new PartyMon(m.species(), m.name(), m.nickname(), m.level(), m.hp(), m.maxHp(), m.status(), m.item(),
                m.moves(), m.shiny(), m.egg(), m.types(), m.moveTypes(), m.tier(), m.detail().withHiddenPower())).toList();
        return new PlayerProfile(row, party, entries, new PlayerProfile.Stats(row.caught(), row.seen(),
                card.playTime(), log.trades(), log.linkWins(), log.linkLosses(), partners(userId, log)), repo.newest(userId, 10),
                card.pin(), reigns.longest(System.currentTimeMillis()).get(userId));
    }

    /**
     * A card stored before party details existed gets them from the battery save, for each member the save still has
     * in that slot (same species and level), and is stored so: the profile shows them before the player plays again.
     */
    private TrainerCard withDetail(String userId, TrainerCard card) {
        List<PartyMon> party = card.party();
        if (party == null || party.stream().allMatch(m -> m.egg() || m.detail() != null)) return card;
        if (!(profile(userId) instanceof PokemonGen2 g)) return card;
        List<PartyMon> saved = g.savedParty(consoles.savedBattery(userId));
        List<PartyMon> merged = new ArrayList<>(party);
        boolean changed = false;
        for (int i = 0; i < merged.size() && i < saved.size(); i++) {
            PartyMon m = merged.get(i), s = saved.get(i);
            if (m.egg() || m.detail() != null || s.detail() == null || s.species() != m.species() || s.level() != m.level()) continue;
            merged.set(i, new PartyMon(m.species(), m.name(), m.nickname(), m.level(), m.hp(), m.maxHp(), m.status(), m.item(),
                    m.moves(), m.shiny(), m.egg(), m.types(), m.moveTypes(), m.tier(), s.detail()));
            changed = true;
        }
        if (!changed) return card;
        TrainerCard now = card.withParty(List.copyOf(merged));
        cards.put(userId, now);
        repo.saveCard(userId, now);
        return now;
    }

    /** The badges' Gym Leaders and teams as this player's cartridge has them; empty for a game without them. */
    /**
     * The badges' Gym Leaders; one whose badge the player has not earned yet keeps only badge, region and gym (leader,
     * type, picture and team stay a surprise until they beat them).
     */
    public List<dev.pppp.model.GymLeader> leaders(String userId) {
        if (!repo.ranking().contains(userId)) throw new NotFoundException("No player " + userId);
        if (!(profile(userId) instanceof PokemonGen2 g)) return List.of();
        Set<String> earned = awarded.computeIfAbsent(userId, repo::progress).badges();
        return g.leaders().stream().map(l -> earned.contains(l.badge()) ? l
                : new dev.pppp.model.GymLeader(l.badge(), l.region(), null, l.gym(), null, -1, List.of())).toList();
    }

    /** A Gym Leader's picture (PNG) from this player's cartridge, or null (also for a leader they have not beaten). */
    public byte[] leaderPic(String userId, int trainerClass) {
        if (!(profile(userId) instanceof PokemonGen2 g)) return null;
        Set<String> earned = awarded.computeIfAbsent(userId, repo::progress).badges();
        return g.leaders().stream().anyMatch(l -> l.trainerClass() == trainerClass && earned.contains(l.badge()))
                ? g.trainerPic(trainerClass) : null;
    }

    /** Everyone they linked with: the log's, and the link history's battles and trades (older links the log missed). */
    private List<String> partners(String userId, TrainerLog log) {
        Set<String> all = new java.util.TreeSet<>(log.partners());
        history.all(userId).stream().filter(e -> !"WONDER".equals(e.kind()) && e.partner() != null && !e.partner().isBlank())
                .forEach(e -> all.add(e.partner()));
        return List.copyOf(all);
    }

    /** The activity feed, newest first. */
    public List<ScoreEvent> activity(int limit) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("limit must be 1 to 100");
        return repo.newest(limit);
    }

    /**
     * The player's own party box: their last confirmed reading, empty until their game comes into play. Null when
     * they have not picked a game or it has no profile.
     */
    public GameSummary summary(String userId) {
        GameProfile<?> profile = profile(userId);
        if (profile == null) return null;
        GameSummary confirmed = summaries.get(userId);
        return confirmed != null ? confirmed : profile.summary(null);
    }

    /**
     * PNG for an icon id of the player's summary, drawn from their cartridge; for a Pib with no game yet (a spectator),
     * from the first installed cartridge that draws one. Null when none does.
     */
    public byte[] icon(String userId, int id) {
        GameProfile<?> profile = profile(userId);
        if (profile != null) return profile.icon(id);
        for (var c : cartridges.list()) {
            byte[] png = iconOf(c.id(), id);
            if (png != null) return png;
        }
        return null;
    }

    /** PNG of a badge of the player's summary (by its index), drawn from their cartridge, or null. */
    public byte[] badge(String userId, int index) {
        GameProfile<?> profile = profile(userId);
        return profile == null ? null : profile.badge(index);
    }

    /**
     * Pokédex number n as the player's own Pokédex shows it: the more of it they have seen and caught, the more of
     * the ROM's entry comes back. Null when their game has no Pokédex entries.
     */
    public dev.pppp.model.PokedexEntry dex(String userId, int n) {
        GameProfile<?> profile = profile(userId);
        GameProfile.Dex d = profile == null ? null : profile.dex(n);
        if (d == null) return null;
        GameSummary.Collection c = summary(userId).collection();
        // Your own party member is caught by definition (answers before your console's first reading too).
        TrainerCard card = cards.computeIfAbsent(userId, repo::card);
        boolean inParty = card != null && card.party() != null && card.party().stream().anyMatch(m -> !m.egg() && m.species() == n);
        boolean caught = inParty || c != null && c.owned().contains(n), seen = caught || c != null && c.seen().contains(n);
        if (!seen) return new dev.pppp.model.PokedexEntry(n, "unseen", null, null, null, null, null, null, null);
        if (!caught) return new dev.pppp.model.PokedexEntry(n, "seen", d.name(), d.category(), d.types(), null, null, null, null);
        return new dev.pppp.model.PokedexEntry(n, "caught", d.name(), d.category(), d.types(), d.heightFeet(),
                d.heightInches(), d.weightTenths() / 10.0, d.text());
    }

    /** PNG sprite sheet of the player character in the player's game, or null. */
    public byte[] playerSprite(String userId) {
        GameProfile<?> profile = profile(userId);
        return profile == null ? null : profile.playerSprite();
    }

    private static <S> Reading read(GameProfile<S> profile, Ram ram) {
        S state = profile.read(ram);
        return state == null ? null : new Reading(profile.progress(state), profile.summary(state), profile.save(state));
    }

    /** The player's Gold, Silver or Crystal as read from its ROM; null for another game or none. */
    PokemonGen2 gen2(String userId) {
        return profile(userId) instanceof PokemonGen2 g ? g : null;
    }

    private GameProfile<?> profile(String userId) {
        String game = consoles.game(userId);
        return game == null ? null : profiles.computeIfAbsent(game, this::load).orElse(null);
    }

    private Optional<GameProfile<?>> load(String cartridgeId) {
        try {
            return Optional.ofNullable(GameProfile.forRom(Files.readAllBytes(cartridges.require(cartridgeId))));
        } catch (IOException | RuntimeException e) {
            log.warn("Could not load a game profile for {}", cartridgeId, e);
            return Optional.empty();
        }
    }
}
