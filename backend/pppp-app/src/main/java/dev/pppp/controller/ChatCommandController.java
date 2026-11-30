package dev.pppp.controller;

import dev.pppp.exception.ForbiddenException;
import dev.pppp.exception.NotFoundException;
import dev.pppp.model.ScoreRow;
import dev.pppp.realtime.EventPublisher;
import dev.pppp.realtime.GodMessages;
import dev.pppp.security.CurrentUser;
import dev.pppp.service.AllowlistService;
import dev.pppp.service.ChatService;
import dev.pppp.service.LinkService;
import dev.pppp.service.game.GroupDex;
import dev.pppp.service.game.MysteryGifts;
import dev.pppp.service.game.ProgressTracker;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Chat commands: text starting with "/" typed in the chat (or the M box). Lines everyone sees are stored as the
 * player's own chat lines in a form only this writes ("/me waves", "/roll 17 d20", "/flip heads", "/announce ..."; plain
 * chat refuses text starting with "/"); the rest act (whisper, challenge, gg, admin tools) or answer only the caller
 * ({reply}). /pray has its own endpoint (PlayerController) and is listed here for /help.
 */
@RestController
public class ChatCommandController {
    public record Command(String usage, String about, boolean admin) {}
    public record Run(String text) {}
    /** reply: a line only the caller sees (null: nothing to say). */
    public record Reply(String reply) {}

    static final List<Command> COMMANDS = List.of(
            new Command("/me <does something>", "Say what you do: *Tomagnus waves*", false),
            new Command("/roll [d20]", "Roll a die (d6 unless you say), everyone sees it", false),
            new Command("/flip", "Flip a coin, everyone sees it", false),
            new Command("/whisper @name <text>", "Only they see it (also /w)", false),
            new Command("/gg @name", "Cheer them on: floats over their screen", false),
            new Command("/challenge @name [trade|battle]", "Offer a link trade or battle", false),
            new Command("/where @name", "Where they are in their game", false),
            new Command("/dex <Pokémon>", "Who saw and caught it first", false),
            new Command("/rank", "Your place on the scoreboard", false),
            new Command("/pray <text>", "Pray to god. God may answer", false),
            new Command("/help", "This list", false),
            new Command("/god @name <text>", "A god message on their screen", true),
            new Command("/gift @name|everyone <gift> [n]", "A Mystery Gift (ids as in the gift picker)", true),
            new Command("/mute @name [10m|1h|1d]", "Mute them in chat (1 hour unless you say); /unmute @name", true),
            new Command("/announce <text>", "A highlighted line everyone sees", true));

    private static final Set<String> ADMIN_ONLY = Set.of("god", "gift", "mute", "unmute", "announce");
    private static final Pattern DIE = Pattern.compile("d?(\\d{1,4})", Pattern.CASE_INSENSITIVE);
    private static final Pattern DURATION = Pattern.compile("(\\d{1,6})([mhd]?)", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH).withZone(ZoneOffset.UTC);

    private final ChatService chat;
    private final EventPublisher events;
    private final GodMessages god;
    private final LinkService link;
    private final ProgressTracker tracker;
    private final GroupDex dex;
    private final MysteryGifts gifts;
    private final AllowlistService people;
    private final SecureRandom random = new SecureRandom();

    public ChatCommandController(ChatService chat, EventPublisher events, GodMessages god, LinkService link,
                                 ProgressTracker tracker, GroupDex dex, MysteryGifts gifts, AllowlistService people) {
        this.chat = chat;
        this.events = events;
        this.god = god;
        this.link = link;
        this.tracker = tracker;
        this.dex = dex;
        this.gifts = gifts;
        this.people = people;
    }

    /** The commands the caller may use (the Aa menu, /help). */
    @GetMapping("/api/v1/chat/commands")
    public List<Command> list(Authentication auth) {
        boolean admin = CurrentUser.isAdmin(auth);
        return COMMANDS.stream().filter(c -> admin || !c.admin()).toList();
    }

    /** 400 for an unknown command or a bad argument, 403 for an admin command, 404 for nobody by that @name. */
    @PostMapping("/api/v1/chat/commands")
    public Reply run(@RequestBody Run body, Authentication auth) {
        String text = body == null || body.text() == null ? "" : body.text().strip();
        if (!text.startsWith("/")) throw new IllegalArgumentException("Commands start with /");
        String[] parts = text.substring(1).split("\\s+", 2);
        String name = parts[0].toLowerCase(Locale.ROOT);
        String args = parts.length > 1 ? parts[1].strip() : "";
        String me = CurrentUser.id(auth);
        boolean admin = CurrentUser.isAdmin(auth);
        if (ADMIN_ONLY.contains(name) && !admin) {
            throw new ForbiddenException("/" + name + " is for admins");
        }
        return switch (name) {
            case "me" -> say(auth, "/me " + need(args, "/me <does something>"));
            case "roll" -> roll(auth, args);
            case "flip" -> say(auth, "/flip " + (random.nextBoolean() ? "heads" : "tails"));
            case "w", "whisper" -> whisper(me, args);
            case "gg" -> gg(auth, me, args);
            case "challenge" -> challenge(me, args);
            case "where" -> new Reply(where(user(need(args, "/where @name").split("\\s+")[0])));
            case "dex" -> new Reply(dex(need(args, "/dex <Pokémon>")));
            case "rank" -> new Reply(rank(me));
            case "help" -> new Reply(String.join("\n", list(auth).stream().map(c -> c.usage() + ": " + c.about()).toList()));
            case "god" -> godMessage(me, args);
            case "gift" -> gift(me, args);
            case "mute" -> mute(me, args);
            case "unmute" -> unmute(me, args);
            case "announce" -> say(auth, "/announce " + need(args, "/announce <text>"));
            default -> throw new IllegalArgumentException("Unknown command /" + name + ": try /help");
        };
    }

    private Reply say(Authentication auth, String line) {
        chat.postCommand(CurrentUser.id(auth), displayName(auth), line);
        return new Reply(null);
    }

    private Reply roll(Authentication auth, String args) {
        int sides = 6;
        if (!args.isEmpty()) {
            Matcher m = DIE.matcher(args);
            if (!m.matches()) throw new IllegalArgumentException("Roll like /roll or /roll d20");
            sides = Integer.parseInt(m.group(1));
        }
        if (sides < 2 || sides > 1000) throw new IllegalArgumentException("A die has 2 to 1000 sides");
        return say(auth, "/roll " + (random.nextInt(sides) + 1) + " d" + sides);
    }

    /** WHISPER {from, to, text, at} to both players' tabs only. Not stored; chat's mute and one line per second. */
    private Reply whisper(String me, String args) {
        String[] p = handleAndRest(args, "/whisper @name <text>");
        String to = user(p[0]);
        if (to.equals(me)) throw new IllegalArgumentException("Whisper to someone else");
        if (p[1].length() > 300) throw new IllegalArgumentException("Message must be 1 to 300 characters");
        chat.speakSlot(me);
        var message = Map.of("from", me, "to", to, "text", p[1], "at", System.currentTimeMillis());
        if (!events.publishTo(to, "WHISPER", message)) throw new IllegalStateException(people.displayName(to) + " has no tab open");
        events.publishTo(me, "WHISPER", message);
        return new Reply(null);
    }

    /** A cheer floating over their screen (as /watch's reactions) and "gg @them" in the chat. */
    private Reply gg(Authentication auth, String me, String args) {
        String handle = need(args, "/gg @name").split("\\s+")[0];
        String to = user(handle);
        if (to.equals(me)) throw new IllegalArgumentException("Cheer someone else");
        chat.postCommand(me, displayName(auth), "gg " + (handle.startsWith("@") ? handle : "@" + handle));
        chat.cheer(me, to, "love");
        return new Reply(null);
    }

    private Reply challenge(String me, String args) {
        String[] p = need(args, "/challenge @name [trade|battle]").split("\\s+");
        String to = user(p[0]);
        String kind = p.length > 1 ? p[1].toUpperCase(Locale.ROOT) : null;
        link.challenge(me, to, kind);
        return new Reply("Challenge sent to " + people.displayName(to) + ". They have a minute to accept.");
    }

    private String where(String id) {
        ScoreRow row = tracker.scoreboard().stream().filter(r -> r.userId().equals(id)).findFirst().orElse(null);
        String who = people.displayName(id);
        if (row == null || row.game() == null) return who + " has not picked a game yet.";
        if (row.location() == null || row.location().isBlank()) return who + " has not started their adventure yet.";
        return who + (row.online() ? " is at " : " was last at ") + row.location() + ".";
    }

    private String dex(String species) {
        GroupDex.Dex d = dex.dex();
        String key = d.seen().keySet().stream().filter(k -> k.equalsIgnoreCase(species)).findFirst().orElse(null);
        if (key == null) return "Nobody has seen " + species + " yet.";
        GroupDex.First seen = d.seen().get(key);
        GroupDex.First caught = d.caught().get(key);
        String out = key + ": first seen by " + people.displayName(seen.user()) + " (" + day(seen.at()) + ")";
        return out + (caught == null ? ", nobody has caught one yet." : ", first caught by " + people.displayName(caught.user()) + " (" + day(caught.at()) + ").");
    }

    private static String day(long at) {
        return at <= 0 ? "long ago" : DAY.format(Instant.ofEpochMilli(at));
    }

    private String rank(String me) {
        List<ScoreRow> rows = tracker.scoreboard(); // best first
        int i = 0;
        while (i < rows.size() && !rows.get(i).userId().equals(me)) i++;
        if (i == rows.size()) return "You are not on the scoreboard yet: pick a game first.";
        int points = total(rows.get(i));
        String out = "#" + (i + 1) + " of " + rows.size() + " with " + String.format(Locale.ENGLISH, "%,d", points) + " points.";
        if (i == 0) return out + " Nobody is ahead of you.";
        ScoreRow ahead = rows.get(i - 1);
        return out + " " + String.format(Locale.ENGLISH, "%,d", total(ahead) - points + 1) + " to pass "
                + people.displayName(ahead.userId()) + " (#" + i + ").";
    }

    private static int total(ScoreRow r) {
        return r.points() + r.achievementPoints();
    }

    private Reply godMessage(String me, String args) {
        String[] p = handleAndRest(args, "/god @name <text>");
        String to = user(p[0]);
        god.send(me, to, p[1]);
        return new Reply("God message sent to " + people.displayName(to) + ".");
    }

    private Reply gift(String me, String args) {
        String[] p = need(args, "/gift @name|everyone <gift> [n]").split("\\s+");
        if (p.length < 2) throw new IllegalArgumentException("Send like /gift @name rare-candy 2");
        String to = p[0].equalsIgnoreCase("everyone") || p[0].equalsIgnoreCase("@everyone") ? null : user(p[0]);
        String wanted = p[1].toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        MysteryGifts.Gift g = MysteryGifts.CATALOG.stream()
                .filter(c -> c.id().replaceAll("[^a-z0-9]", "").equals(wanted) || c.name().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "").equals(wanted))
                .findFirst().orElseThrow(() -> new NotFoundException("No gift called " + p[1]));
        int quantity = 1;
        if (p.length > 2) {
            try {
                quantity = Integer.parseInt(p[2]);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("How many: a number");
            }
        }
        int sent = gifts.send(me, g.id(), quantity, to);
        return new Reply(quantity + "x " + g.name() + " sent to " + (to == null ? sent + " Pibs" : people.displayName(to)) + ".");
    }

    private Reply mute(String me, String args) {
        String[] p = need(args, "/mute @name [10m|1h|1d]").split("\\s+");
        String to = user(p[0]);
        int minutes = 60;
        if (p.length > 1) {
            Matcher m = DURATION.matcher(p[1]);
            if (!m.matches()) throw new IllegalArgumentException("Mute for like 10m, 1h or 1d");
            int n = Integer.parseInt(m.group(1));
            minutes = switch (m.group(2).toLowerCase(Locale.ROOT)) {
                case "h" -> n * 60;
                case "d" -> n * 1440;
                default -> n;
            };
        }
        if (minutes < 1 || minutes > 525_600) throw new IllegalArgumentException("Mute for 1 minute to a year");
        chat.mute(to, minutes);
        chat.postAdmin(me + " muted " + to + " for " + minutes + " min");
        return new Reply(people.displayName(to) + " is muted for " + minutes + " min.");
    }

    private Reply unmute(String me, String args) {
        String to = user(need(args, "/unmute @name").split("\\s+")[0]);
        chat.unmute(to);
        chat.postAdmin(me + " unmuted " + to);
        return new Reply(people.displayName(to) + " can chat again.");
    }

    /** The player an @name means: their username (e-mail's local part) or their shown name without spaces. */
    private String user(String handle) {
        String h = handle.replaceFirst("^@", "").replaceAll("[._-]+$", "").toLowerCase(Locale.ROOT);
        if (h.isEmpty()) throw new IllegalArgumentException("Who? Name them with @");
        Set<String> ids = new HashSet<>(people.names().keySet());
        tracker.scoreboard().forEach(r -> ids.add(r.userId()));
        return ids.stream()
                .filter(id -> id.split("@")[0].equals(h) || people.displayName(id).replaceAll("\\s+", "").toLowerCase(Locale.ROOT).equals(h))
                .sorted()
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Nobody called @" + h));
    }

    private static String need(String args, String usage) {
        if (args.isEmpty()) throw new IllegalArgumentException("Use it like " + usage);
        return args;
    }

    /** "@name the rest": the handle and the rest, both required. */
    private static String[] handleAndRest(String args, String usage) {
        String[] p = need(args, usage).split("\\s+", 2);
        if (p.length < 2 || p[1].isBlank()) throw new IllegalArgumentException("Use it like " + usage);
        return new String[] {p[0], p[1].strip()};
    }

    private static String displayName(Authentication auth) {
        String id = CurrentUser.id(auth);
        return auth.getPrincipal() instanceof OidcUser oidc && oidc.getFullName() != null ? oidc.getFullName() : id;
    }
}
