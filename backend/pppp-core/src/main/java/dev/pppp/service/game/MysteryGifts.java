package dev.pppp.service.game;

import dev.pppp.config.Feature;
import dev.pppp.config.PpppProperties;

import dev.pppp.emulator.Bus;
import dev.pppp.exception.NotFoundException;
import dev.pppp.model.LiveEvent;
import dev.pppp.repository.GiftRepository;
import dev.pppp.repository.PlayerRepository;
import dev.pppp.repository.ProgressRepository;
import dev.pppp.service.ChatService;
import dev.pppp.service.PlayerConsoles;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Mystery Gifts: an admin sends one of CATALOG (fair items, each with a quantity cap) to a player or to everyone. It
 * waits in Redis (GiftRepository) until that player's Gold, Silver or Crystal console runs with them free in the
 * overworld, then lands in the PC's item storage (wNumPCItems: added to a stack of the same item, up to 99, or a new
 * entry while there is room) or, for an event Pokémon (EVENTS), the party, or the first PC box with room when
 * that is full; MYSTERY_GIFT {user, name, quantity, pokemon, box (1-14, 0: none)} tells their browser. Items and the
 * party live in WRAM: the player saves the game to keep them. A box is already in the save (GiftMon.box).
 */
@Service
public class MysteryGifts {
    private static final Logger log = LoggerFactory.getLogger(MysteryGifts.class);

    /** id, the item as the games name it (or the event Pokémon), the most an admin may send at once, pokemon: an event Pokémon. */
    public record Gift(String id, String name, int max, boolean pokemon) {
        Gift(String id, String name, int max) {
            this(id, name, max, false);
        }
    }

    /**
     * Event Pokémon, as Gen 2's distributions gave them (fixed movesets), one at a time, into the party (GiftMon): the
     * GS Ball's Celebi, Crystal's Odd Egg (a baby that knows Dizzy Punch, sometimes shiny), the event Mew and Pokémon
     * Stadium's Surfing Pikachu; and ours: the prima donna, a shiny Jigglypuff, for a player's first Konami code (konami).
     * By gift id; the Odd Egg rolls its baby when it is delivered.
     */
    static final Map<String, java.util.function.Function<java.util.Random, GiftMon.Spec>> EVENTS = Map.of(
            "celebi", r -> new GiftMon.Spec("Celebi", 30, List.of("Heal Bell", "Safeguard", "AncientPower", "Future Sight"), false, false),
            "odd-egg", GiftMon::oddEgg,
            "mew", r -> new GiftMon.Spec("Mew", 5, List.of("Pound"), false, false),
            "surfing-pikachu", r -> new GiftMon.Spec("Pikachu", 5, List.of("ThunderShock", "Growl", "Surf"), false, false),
            "prima-donna", r -> new GiftMon.Spec("Jigglypuff", 15, List.of("Sing", "Defense Curl", "Pound", "Disable"), false, true));

    public static final List<Gift> CATALOG = List.of(
            new Gift("rare-candy", "Rare Candy", 3),
            new Gift("poke-ball", "Poké Ball", 10),
            new Gift("super-potion", "Super Potion", 5),
            new Gift("hyper-potion", "Hyper Potion", 5),
            new Gift("revive", "Revive", 5),
            new Gift("fire-stone", "Fire Stone", 1),
            new Gift("water-stone", "Water Stone", 1),
            new Gift("thunderstone", "Thunderstone", 1),
            new Gift("leaf-stone", "Leaf Stone", 1),
            new Gift("moon-stone", "Moon Stone", 1),
            new Gift("sun-stone", "Sun Stone", 1),
            new Gift("everstone", "Everstone", 1),
            new Gift("pp-up", "PP Up", 3),
            new Gift("full-restore", "Full Restore", 3),
            new Gift("max-revive", "Max Revive", 3),
            new Gift("max-repel", "Max Repel", 10),
            new Gift("escape-rope", "Escape Rope", 5),
            new Gift("ultra-ball", "Ultra Ball", 10),
            new Gift("great-ball", "Great Ball", 10),
            new Gift("gold-berry", "Gold Berry", 5),
            new Gift("moomoo-milk", "Moomoo Milk", 5),
            new Gift("nugget", "Nugget", 3),
            new Gift("amulet-coin", "Amulet Coin", 1),
            new Gift("celebi", "Celebi (GS Ball, Lv 30)", 1, true),
            new Gift("odd-egg", "Odd Egg", 1, true),
            new Gift("mew", "Mew (Lv 5)", 1, true),
            new Gift("surfing-pikachu", "Surfing Pikachu (Lv 5)", 1, true),
            new Gift("prima-donna", "Shiny Jigglypuff (Lv 15)", 1, true));
    private final java.util.Random random = new java.util.Random();

    private static final int MAX_PC_ITEMS = 50, MAX_STACK = 99, END = 0xFF;

    private final GiftRepository gifts;
    private final PlayerConsoles consoles;
    private final PlayerRepository players;
    private final ProgressRepository progress;
    private final PokecenterDig dig;
    private final ChatService chat;
    private final ApplicationEventPublisher events;
    private final PpppProperties.Features features;
    /** pppp.gifts.waiting-reminder, in ms. */
    private final long remindEvery;
    /** pppp.brand.player. */
    private final String player;

    public MysteryGifts(GiftRepository gifts, PlayerConsoles consoles, PlayerRepository players, ProgressRepository progress,
                        PokecenterDig dig, ChatService chat, ApplicationEventPublisher events, PpppProperties props) {
        this.features = props.flags();
        this.remindEvery = props.gifts().waitingReminder().toMillis();
        this.player = props.brand().player();
        this.gifts = gifts;
        this.consoles = consoles;
        this.players = players;
        this.progress = progress;
        this.dig = dig;
        this.chat = chat;
        this.events = events;
    }

    /**
     * Queues the gift for one player (to) or, with to null, everyone who has picked a game. IllegalArgumentException
     * (400) for a quantity outside 1..max; NotFoundException for an unknown gift or player. Returns how many got it.
     */
    public int send(String adminId, String giftId, int quantity, String to) {
        features.require(Feature.MYSTERY_GIFTS);
        Gift gift = CATALOG.stream().filter(g -> g.id().equals(giftId)).findFirst()
                .orElseThrow(() -> new NotFoundException("No such gift"));
        if (quantity < 1 || quantity > gift.max()) {
            throw new IllegalArgumentException("Send 1 to " + gift.max() + " " + gift.name());
        }
        List<String> who = to == null ? progress.ranking().stream().filter(id -> players.game(id) != null).toList() : List.of(to);
        if (to != null && players.game(to) == null) throw new NotFoundException(to + " has not picked a game");
        who.forEach(id -> gifts.add(id, gift.id(), quantity));
        String what = quantity + "x " + gift.name();
        chat.postAdmin(adminId + " sent a Mystery Gift (" + what + ") to " + (to == null ? "everyone" : to));
        if (to == null) chat.postSystem("A Mystery Gift is on its way to every " + player + ": " + what + "!");
        return who.size();
    }

    /**
     * A player entered the Konami code (the opera on /play): the first time, and only once they have picked a game, the
     * prima donna is queued for them. Returns whether this call queued it.
     */
    public boolean konami(String userId) {
        if (players.game(userId) == null || !players.claimKonamiGift(userId)) return false;
        gifts.add(userId, "prima-donna", 1);
        return true;
    }

    /** Players told their party and boxes are full, by "user|gift entry": when (epoch ms), so it is said once every 30 minutes. */
    private final Map<String, Long> toldFull = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Every 10 s: each running console whose player has a gift waiting and stands free gets the oldest one it can take.
     * An event Pokémon goes to a PC box while the party has six; with no box to take it either it waits
     * (MYSTERY_GIFT_WAITING tells them, every 30 minutes) and the gifts behind it go on arriving.
     */
    @Scheduled(fixedDelayString = "${pppp.jobs.gifts:10s}")
    public void deliver() {
        for (String id : consoles.running()) {
            if (!consoles.isAwake(id) || consoles.linkedWith(id) != null) continue;
            PokecenterDig.Game game = dig.game(id);
            if (game == null) continue;
            for (String next : gifts.all(id)) {
                String[] parts = next.split(":");
                GiftMon.Spec plus = AaaaPlus.spec(parts[0]);
                if (plus == null) plus = AaaaPlusPlus.spec(parts[0]);
                Gift gift = plus != null ? new Gift(parts[0], (plus.shiny() ? "Shiny " : "") + plus.species() + " (Lv " + plus.level() + ")", 1, true)
                        : CATALOG.stream().filter(g -> g.id().equals(parts[0])).findFirst().orElse(null);
                int quantity = parts.length > 1 ? Integer.parseInt(parts[1]) : 1;
                if (gift == null) { // retired from the catalog: dropped
                    gifts.drop(id, next);
                    continue;
                }
                String result;
                int[] box = {0};
                if (gift.pokemon()) { // into the party, else a PC box
                    GiftMon.Spec spec = plus != null ? plus : EVENTS.get(gift.id()).apply(random);
                    result = consoles.withBus(id, bus -> PokecenterDig.busy(game, bus) != null ? "busy"
                            : GiftMon.partyFull(bus, game.maps()) ? (box[0] = GiftMon.box(bus, game.maps(), spec, random)) > 0 ? "done" : "full"
                            : GiftMon.add(bus, game.maps(), spec, random) ? "done" : "busy");
                } else {
                    int item = game.maps().itemId(gift.name());
                    if (item == 0) { // not in this game: dropped
                        gifts.drop(id, next);
                        continue;
                    }
                    result = consoles.withBus(id, bus -> PokecenterDig.busy(game, bus) == null
                            && put(bus, game.maps().pcItems(), item, quantity) ? "done" : "busy");
                }
                if ("full".equals(result)) {
                    long now = System.currentTimeMillis(), told = toldFull.getOrDefault(id + "|" + next, 0L);
                    if (now - told >= remindEvery) {
                        toldFull.put(id + "|" + next, now);
                        events.publishEvent(new LiveEvent("MYSTERY_GIFT_WAITING", Map.of("user", id, "name", gift.name())));
                    }
                    continue; // the next gift may still fit
                }
                if ("done".equals(result)) {
                    gifts.delivered(id, next);
                    toldFull.remove(id + "|" + next);
                    events.publishEvent(new LiveEvent("MYSTERY_GIFT", Map.of("user", id, "name", gift.name(), "quantity", quantity,
                            "pokemon", gift.pokemon(), "box", box[0])));
                    log.info("Mystery Gift {}x {} delivered to {}{}", quantity, gift.name(), id, box[0] > 0 ? " (PC box " + box[0] + ")" : "");
                }
                break; // one a turn; busy (or the PC full): again in 10 s
            }
        }
    }

    /**
     * Adds quantity of item to the PC's list at pcItems: onto its stack (up to 99), else as a new entry before the -1.
     * False (nothing written) when the list is full or does not look like one (the next try may do).
     */
    static boolean put(Bus bus, int pcItems, int item, int quantity) {
        int count = bus.getByte(pcItems);
        if (count > MAX_PC_ITEMS || bus.getByte(pcItems + 1 + count * 2) != END) return false;
        for (int i = 0; i < count; i++) {
            int at = pcItems + 1 + i * 2;
            if (bus.getByte(at) == item && bus.getByte(at + 1) + quantity <= MAX_STACK) {
                bus.setByte(at + 1, bus.getByte(at + 1) + quantity);
                return true;
            }
        }
        if (count == MAX_PC_ITEMS) return false;
        int at = pcItems + 1 + count * 2;
        bus.setByte(at, item);
        bus.setByte(at + 1, quantity);
        bus.setByte(at + 2, END);
        bus.setByte(pcItems, count + 1);
        return true;
    }
}
