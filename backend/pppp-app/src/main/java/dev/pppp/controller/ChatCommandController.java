package dev.pppp.controller;

import dev.pppp.config.Feature;
import dev.pppp.config.PpppProperties;

import dev.pppp.exception.ForbiddenException;
import dev.pppp.exception.NotFoundException;
import dev.pppp.realtime.GodMessages;
import dev.pppp.security.CurrentUser;
import dev.pppp.service.AllowlistService;
import dev.pppp.service.ChatService;
import dev.pppp.service.worker.ConsoleRouter;
import dev.pppp.service.game.MysteryGifts;
import dev.pppp.service.game.ProgressTracker;
import java.util.List;
import java.util.Locale;
import java.util.HashSet;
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
 * Chat commands: text starting with "/" typed in the chat (or the M box). /dance spins the player's trainer in their
 * game (Dance); admins: /god, /gift, /mute, /unmute and /announce (a line everyone sees, stored as the admin's own
 * chat line "/announce ..." in a form only this writes: plain chat refuses text starting with "/"). An answer only the
 * caller sees comes back as {reply}. /pray has its own endpoint (PlayerController) and is listed here for the Aa panel.
 */
@RestController
public class ChatCommandController {
    /** feature: the one it needs (null: none), hidden from the list while that is switched off. */
    public record Command(String usage, String about, boolean admin, Feature feature) {}
    public record Run(String text) {}
    /** reply: a line only the caller sees (null: nothing to say). */
    public record Reply(String reply) {}

    static final List<Command> COMMANDS = List.of(
            new Command("/dance", "Your trainer spins in place", false, Feature.DANCE),
            new Command("/pray <text>", "Pray to god. God may answer", false, Feature.PRAYERS),
            new Command("/help", "These commands", false, null),
            new Command("/god @name <text>", "A god message on their screen", true, Feature.GOD_MESSAGES),
            new Command("/gift @name|everyone <gift> [n]", "A Mystery Gift (ids as in the gift picker)", true, Feature.MYSTERY_GIFTS),
            new Command("/mute @name [10m|1h|1d]", "Mute them in chat (1 hour unless you say); /unmute @name", true, null),
            new Command("/announce <text>", "A highlighted line everyone sees", true, null));

    private static final Set<String> ADMIN_ONLY = Set.of("god", "gift", "mute", "unmute", "announce");
    private static final Pattern DURATION = Pattern.compile("(\\d{1,6})([mhd]?)", Pattern.CASE_INSENSITIVE);

    private final ChatService chat;
    private final GodMessages god;
    private final ConsoleRouter consoles;
    private final ProgressTracker tracker;
    private final MysteryGifts gifts;
    private final AllowlistService people;
    private final PpppProperties.Features features;
    private final String players;

    public ChatCommandController(ChatService chat, GodMessages god, ConsoleRouter consoles, ProgressTracker tracker,
                                 MysteryGifts gifts, AllowlistService people, PpppProperties props) {
        this.features = props.flags();
        this.players = props.brand().players();
        this.chat = chat;
        this.god = god;
        this.consoles = consoles;
        this.tracker = tracker;
        this.gifts = gifts;
        this.people = people;
    }

    /** The commands the caller may use (the Aa menu, /help). */
    @GetMapping("/api/v1/chat/commands")
    public List<Command> list(Authentication auth) {
        boolean admin = CurrentUser.isAdmin(auth);
        return COMMANDS.stream().filter(c -> (admin || !c.admin()) && (c.feature() == null || features.on(c.feature()))).toList();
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
            case "help" -> new Reply(String.join("\n", list(auth).stream().map(c -> c.usage() + "  " + c.about()).toList()));
            case "dance" -> {
                consoles.call(me, "dance", null);
                yield new Reply(null);
            }
            case "god" -> godMessage(me, args);
            case "gift" -> gift(me, args);
            case "mute" -> mute(me, args);
            case "unmute" -> unmute(me, args);
            case "announce" -> say(auth, "/announce " + need(args, "/announce <text>"));
            default -> throw new IllegalArgumentException("Unknown command /" + name + " (the Aa button lists them)");
        };
    }

    private Reply say(Authentication auth, String line) {
        chat.postCommand(CurrentUser.id(auth), displayName(auth), line);
        return new Reply(null);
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
        return new Reply(quantity + "x " + g.name() + " sent to " + (to == null ? sent + " " + players : people.displayName(to)) + ".");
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
