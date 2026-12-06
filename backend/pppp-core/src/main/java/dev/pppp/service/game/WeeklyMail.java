package dev.pppp.service.game;

import dev.pppp.config.PpppProperties;
import dev.pppp.model.Reign;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * The weekly report as one email (WeeklyMailer): every part of WeeklyReport.svelte, in its order and words, drawn with
 * tables and inline styles in fixed light colours so mail clients show it. Pictures (Pokémon, Johto badges) are inline
 * parts named cid:mon-{dex} / cid:badge-{i}; avatars are their own URLs (Google photos are public). Not a Spring bean:
 * WeeklyMailer makes one.
 */
public final class WeeklyMail {
    /**
     * name: display name; picture: avatar URL or null; species: Pokémon names by dex number - 1; tiers: Power Rating
     * letters by dex number (index 0 unused); icon: dex number -> PNG or null; badge: Johto badge index (0-7) -> PNG.
     */
    public record Sources(Function<String, String> name, Function<String, String> picture, List<String> species,
                          List<String> tiers, IntFunction<byte[]> icon, IntFunction<byte[]> badge) {}

    public record Mail(String subject, String html, Map<String, byte[]> images) {}

    private static final String[] DAYS = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"};
    private static final List<String> JOHTO = List.of("Zephyr", "Hive", "Plain", "Fog", "Storm", "Mineral", "Glacier", "Rising");
    private static final long DAY = 86_400_000L;
    private static final String MUTED = "#6b7280", TEXT = "#1d232a", LINE = "#e5e1d8", GOLD = "#f5c542", UP = "#15803d",
            DOWN = "#b91c1c";

    private final PpppProperties.Brand brand;
    private final ZoneId zone;
    private final String base;

    public WeeklyMail(PpppProperties.Brand brand, ZoneId zone, String baseUrl) {
        this.brand = brand;
        this.zone = zone;
        this.base = baseUrl.replaceAll("/+$", "");
    }

    /** One reader's mail: the same report, with their own week. */
    public Mail build(WeeklyReport.Report r, String reader, Sources s, String unsubscribeUrl) {
        Map<String, byte[]> images = new LinkedHashMap<>();
        Draw d = new Draw(s, images);
        List<Reign> reigns = r.reigns() == null ? List.of() : r.reigns();
        Reign longest = reigns.stream().max(Comparator.comparingLong(Reign::ms)).orElse(null);
        List<WeeklyStory.Held> holders = WeeklyStory.timeOnTop(reigns);
        WeeklyStory.Movers moves = WeeklyStory.climbers(r.moves() == null ? List.of() : r.moves(), 3);
        boolean dex = !s.species().isEmpty() && r.catches() != null;
        List<WeeklyStory.Catch> catches = dex
                ? WeeklyStory.bestCatches(r.catches(), s.species(), s.tiers(), "A").stream().limit(8).toList() : List.of();
        long legendaries = catches.stream().filter(c -> Set.of("S+", "S", "M").contains(c.tier())).count();
        long span = Math.max(1, r.to() - r.from());
        List<String[]> headline = headline(r, longest, span, moves, legendaries, s);
        String week = day(r.from()) + " – " + day(r.to());

        StringBuilder b = new StringBuilder(32_000);
        b.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<title>").append(esc(brand.name())).append(" weekly</title></head>")
                .append("<body style=\"margin:0;padding:0;background:#f2efe8;\">")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:#f2efe8;\">")
                .append("<tr><td align=\"center\" style=\"padding:24px 8px;\">")
                .append("<table role=\"presentation\" width=\"600\" cellpadding=\"0\" cellspacing=\"0\" style=\"width:600px;max-width:100%;")
                .append("font-family:Helvetica,Arial,sans-serif;color:").append(TEXT).append(";font-size:14px;line-height:1.4;\">");

        // Hero: the week, the title, the story lines, the totals.
        b.append("<tr><td style=\"background:#1d232a;color:#ffffff;border-radius:16px 16px 0 0;padding:24px;\">")
                .append("<div style=\"font-size:12px;letter-spacing:.08em;text-transform:uppercase;color:").append(GOLD).append(";\">Weekly report · ")
                .append(esc(week)).append("</div>")
                .append("<h1 style=\"margin:6px 0 12px;font-size:26px;line-height:1.2;\">").append(esc(brand.players())).append(" of the week</h1>");
        for (String[] h : headline)
            b.append("<div style=\"font-size:15px;margin:4px 0;\">").append(h[0]).append(" ").append(esc(h[1])).append("</div>");
        b.append("<div style=\"font-size:13px;color:#c9d1d9;margin-top:12px;\">").append(esc(rangeLine(r))).append("</div></td></tr>");

        b.append("<tr><td style=\"background:#ffffff;padding:8px 24px 24px;border-radius:0 0 16px 16px;\">");
        podium(b, r, d);
        if (longest != null) king(b, r, reigns, longest, holders, span, d);
        you(b, r, reader, holders, dex ? r.catches() : null, s, d);
        if (!moves.up().isEmpty() || !moves.down().isEmpty()) movers(b, moves, d);
        List<WeeklyStory.Moment> moments = WeeklyStory.moments(r.moments() == null ? List.of() : r.moments(), 8);
        if (!moments.isEmpty()) moments(b, moments, d);
        if (!catches.isEmpty()) catches(b, catches, legendaries, d);
        if (r.dexFirsts() != null && !r.dexFirsts().isEmpty()) firsts(b, r.dexFirsts(), s, d);
        if (r.rivalries() != null && !r.rivalries().isEmpty()) rivals(b, r.rivalries(), d);
        if (r.days() != null && r.days().stream().anyMatch(x -> x > 0)) rhythm(b, r.days());
        blackouts(b, r, d);
        b.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin-top:24px;\"><tr><td align=\"center\">")
                .append("<a href=\"").append(esc(base + "/play?weekly")).append("\" style=\"display:inline-block;background:").append(GOLD)
                .append(";color:#1d232a;font-weight:bold;text-decoration:none;padding:12px 24px;border-radius:999px;\">Open the report</a>")
                .append("</td></tr></table></td></tr>");

        b.append("<tr><td style=\"padding:16px 24px;font-size:12px;color:").append(MUTED).append(";text-align:center;\">")
                .append("You get this because you turned on the weekly report in ").append(esc(brand.name()))
                .append("'s Settings. <a href=\"").append(esc(unsubscribeUrl)).append("\" style=\"color:").append(MUTED)
                .append(";\">Stop these emails</a></td></tr>")
                .append("</table></td></tr></table></body></html>");

        String subject = brand.name() + " weekly: " + (headline.isEmpty() ? week : headline.get(0)[1]);
        return new Mail(subject.replaceAll("[\\r\\n]+", " "), b.toString(), images);
    }

    /** Up to three [emoji, text] lines, as the dialog's headline. */
    private List<String[]> headline(WeeklyReport.Report r, Reign longest, long span, WeeklyStory.Movers moves,
                                    long legendaries, Sources s) {
        List<String[]> out = new ArrayList<>();
        if (longest != null) {
            boolean all = longest.ms() >= span * 0.95;
            out.add(new String[] {"👑", s.name().apply(longest.user()) + (all ? " held #1 all week"
                    : " held #1 the longest: " + WeeklyStory.duration(longest.ms()))});
        }
        if (!r.top().isEmpty()) {
            WeeklyReport.Top w = r.top().get(0);
            out.add(new String[] {"⭐", s.name().apply(w.user()) + " scored the most: " + num(w.points()) + " pts"});
        }
        if (!moves.up().isEmpty()) {
            WeeklyReport.Move up = moves.up().get(0);
            out.add(new String[] {"🚀", s.name().apply(up.user()) + " climbed " + plural(up.from() - up.to(), "place", "places") + " to #" + up.to()});
        } else if (legendaries > 0) {
            out.add(new String[] {"🐉", plural((int) legendaries, "legendary", "legendaries") + " caught"});
        }
        return out.size() > 3 ? out.subList(0, 3) : out;
    }

    private String rangeLine(WeeklyReport.Report r) {
        StringBuilder t = new StringBuilder(plural(r.players(), brand.player(), brand.players())).append(" played");
        if (r.lastPlayers() != null && r.lastPlayers() != r.players())
            t.append(" (").append(r.players() > r.lastPlayers() ? "▲" : "▼").append(Math.abs(r.players() - r.lastPlayers())).append(" on last week)");
        Map<String, Integer> tot = r.totals();
        return t.append(" · ").append(plural(tot.getOrDefault("caught", 0), "catch", "catches"))
                .append(" · ").append(plural(tot.getOrDefault("badges", 0), "badge", "badges"))
                .append(" · ").append(plural(tot.getOrDefault("achievements", 0), "achievement", "achievements")).toString();
    }

    private void podium(StringBuilder b, WeeklyReport.Report r, Draw d) {
        if (r.top().isEmpty()) {
            b.append("<p style=\"text-align:center;color:").append(MUTED).append(";margin:24px 0;\">A quiet week: nobody scored. Next week is yours!</p>");
            return;
        }
        b.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin-top:16px;\" aria-label=\"Top 3 by points this week\"><tr valign=\"bottom\">");
        for (int i : new int[] {1, 0, 2}) {
            if (i >= r.top().size()) continue;
            WeeklyReport.Top t = r.top().get(i);
            int h = i == 0 ? 90 : i == 1 ? 64 : 44;
            String step = i == 0 ? GOLD : i == 1 ? "#c0c7d0" : "#d9a066";
            b.append("<td align=\"center\" width=\"33%\" style=\"padding:0 4px;\">")
                    .append(i == 0 ? "<div style=\"font-size:22px;\">🏆</div>" : "")
                    .append(d.avatar(t.user(), i == 0 ? 56 : 44))
                    .append("<div style=\"font-weight:bold;margin-top:6px;\">").append(esc(d.name(t.user()))).append("</div>")
                    .append("<div>").append(num(t.points())).append(" pts</div>")
                    .append("<div style=\"font-size:11px;color:").append(MUTED).append(";\">").append(esc(detail(t))).append("</div>")
                    .append("<div style=\"margin-top:8px;background:").append(step).append(";height:").append(h)
                    .append("px;line-height:").append(h).append("px;border-radius:8px 8px 0 0;font-size:22px;font-weight:bold;\">")
                    .append(i + 1).append("</div></td>");
        }
        b.append("</tr></table>");
    }

    private void king(StringBuilder b, WeeklyReport.Report r, List<Reign> reigns, Reign longest,
                      List<WeeklyStory.Held> holders, long span, Draw d) {
        StringBuilder c = new StringBuilder();
        c.append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\"><tr><td style=\"padding-right:12px;\">")
                .append(d.avatar(longest.user(), 52)).append("</td><td>")
                .append("<div style=\"font-size:12px;color:").append(MUTED).append(";\">Longest run at #1</div>")
                .append("<div style=\"font-weight:bold;font-size:16px;\">").append(esc(d.name(longest.user()))).append("</div>")
                .append("<div><b>").append(WeeklyStory.duration(longest.ms())).append("</b> <span style=\"font-size:12px;color:").append(MUTED)
                .append(";\">").append(moment(longest.from())).append(" – ").append(longest.current() ? "still on top" : moment(longest.to()))
                .append("</span></div></td></tr></table>");
        // The runs as one strip through the week: a cell per run (or gap), as wide as it lasted.
        c.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin-top:12px;table-layout:fixed;\"><tr>");
        long at = r.from();
        for (Reign x : reigns.stream().sorted(Comparator.comparingLong(Reign::from)).toList()) {
            if (x.from() > at) c.append(strip(x.from() - at, span, "#e5e7eb", null));
            c.append(strip(x.to() - Math.max(x.from(), at), span, color(x.user(), x == longest ? 50 : 62),
                    d.name(x.user()) + ": " + WeeklyStory.duration(x.ms())));
            at = Math.max(at, x.to());
        }
        if (r.to() > at) c.append(strip(r.to() - at, span, "#e5e7eb", null));
        c.append("</tr></table>");
        c.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"table-layout:fixed;font-size:11px;color:")
                .append(MUTED).append(";\"><tr>");
        for (int i = 0; i < 7; i++) {
            long len = Math.min(DAY, r.to() - r.from() - i * DAY);
            if (len <= 0) break;
            c.append("<td width=\"").append(pct(len, span)).append("%\">").append(DAYS[i], 0, 3).append("</td>");
        }
        c.append("</tr></table>");
        if (holders.size() > 1) {
            c.append("<div style=\"margin-top:10px;font-size:13px;\">");
            for (WeeklyStory.Held h : holders.subList(0, Math.min(4, holders.size())))
                c.append("<span style=\"display:inline-block;margin-right:14px;\"><span style=\"display:inline-block;width:10px;height:10px;border-radius:50%;background:")
                        .append(color(h.user(), 62)).append(";\"></span> ").append(esc(d.name(h.user()))).append(" <span style=\"color:").append(MUTED)
                        .append(";\">").append(WeeklyStory.duration(h.ms())).append("</span></span>");
            c.append("</div>");
        }
        card(b, "👑", "King of the hill", plural(Math.max(0, reigns.size() - 1), "lead change", "lead changes"), c);
    }

    private static String strip(long ms, long span, String bg, String title) {
        String w = pct(ms, span);
        if (Double.parseDouble(w) < 0.3) return "";
        return "<td width=\"" + w + "%\" style=\"background:" + bg + ";height:14px;font-size:0;line-height:0;\""
                + (title == null ? "" : " title=\"" + esc(title) + "\"") + ">&nbsp;</td>";
    }

    private void you(StringBuilder b, WeeklyReport.Report r, String me, List<WeeklyStory.Held> holders,
                     Map<String, List<String>> catches, Sources s, Draw d) {
        if (r.everyone() == null) return;
        List<WeeklyReport.Top> scorers = r.everyone().stream().filter(t -> t.points() > 0).toList();
        WeeklyReport.Top mine = r.everyone().stream().filter(t -> t.user().equals(me)).findFirst().orElse(null);
        int place = mine != null && mine.points() > 0 ? scorers.indexOf(mine) + 1 : 0;
        Integer last = r.lastPoints() == null ? null : r.lastPoints().get(me);
        WeeklyReport.Move move = r.moves() == null ? null : r.moves().stream().filter(m -> m.user().equals(me)).findFirst().orElse(null);
        long top = holders.stream().filter(h -> h.user().equals(me)).mapToLong(WeeklyStory.Held::ms).sum();
        StringBuilder c = new StringBuilder();
        if (mine == null || (mine.points() <= 0 && top == 0 && move == null)) {
            c.append("<p style=\"color:").append(MUTED).append(";margin:0;\">You didn't score this week. Next week is yours!</p>");
        } else {
            List<String> tiles = new ArrayList<>();
            String vs = last != null && last != mine.points()
                    ? arrow(mine.points() > last, num(Math.abs(mine.points() - last)) + " on last week") : "";
            tiles.add(tile("Points", "<b style=\"font-size:20px;\">" + num(mine.points()) + "</b>", vs));
            tiles.add(move != null
                    ? tile("Scoreboard", "<b style=\"font-size:20px;\">#" + move.to() + "</b>",
                            arrow(move.to() < move.from(), Math.abs(move.from() - move.to()) + " from #" + move.from()))
                    : tile("Scoreboard", "<b style=\"font-size:20px;\">Held on</b>", small("same place as Monday")));
            StringBuilder dots = new StringBuilder();
            for (int i = 0; i < 7; i++)
                dots.append("<span style=\"display:inline-block;width:10px;height:10px;margin-right:3px;border-radius:50%;background:")
                        .append(i < mine.days() ? GOLD : LINE).append(";\"></span>");
            tiles.add(tile("Days played", dots.toString(), small(mine.days() + " of 7")));
            if (catches != null) {
                WeeklyStory.bestCatches(catches, s.species(), s.tiers(), "F").stream()
                        .filter(x -> x.users().contains(me)).findFirst()
                        .ifPresent(x -> tiles.add(tile("Best catch", d.mon(x.dex(), 32, x.species()) + " " + esc(x.species()),
                                x.tier() == null ? "" : small("Tier " + x.tier()))));
            }
            if (mine.rarest() != null)
                tiles.add(tile("Best unlock", "<b>" + esc(mine.rarest()) + "</b>", small(mine.rarestPoints() + " pts")));
            if (top > 0) tiles.add(tile("At #1", "<b style=\"font-size:20px;\">" + WeeklyStory.duration(top) + "</b>", ""));
            c.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\">");
            for (int i = 0; i < tiles.size(); i += 3) {
                c.append("<tr valign=\"top\">");
                for (int j = i; j < i + 3; j++) c.append("<td width=\"33%\" style=\"padding:4px;\">").append(j < tiles.size() ? tiles.get(j) : "").append("</td>");
                c.append("</tr>");
            }
            c.append("</table>");
        }
        card(b, d.avatar(me, 26), "Your week", place > 0 ? "#" + place + " of " + scorers.size() + " this week" : null, c);
    }

    private void movers(StringBuilder b, WeeklyStory.Movers moves, Draw d) {
        StringBuilder c = new StringBuilder("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\"><tr valign=\"top\">");
        for (List<WeeklyReport.Move> side : List.of(moves.up(), moves.down())) {
            c.append("<td width=\"50%\">");
            for (WeeklyReport.Move m : side) {
                boolean up = m.to() < m.from();
                c.append("<div style=\"margin:4px 0;\"><b style=\"color:").append(up ? UP : DOWN).append(";\">").append(up ? "▲" : "▼")
                        .append(Math.abs(m.from() - m.to())).append("</b> ").append(d.avatar(m.user(), 22)).append(" ")
                        .append(esc(d.name(m.user()))).append(" ").append(small("#" + m.from() + " → #" + m.to())).append("</div>");
            }
            c.append("</td>");
        }
        card(b, "📊", "Climbers &amp; fallers", null, c.append("</tr></table>"));
    }

    private void moments(StringBuilder b, List<WeeklyStory.Moment> moments, Draw d) {
        StringBuilder c = new StringBuilder("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\">");
        for (WeeklyStory.Moment m : moments) {
            int j = m.badge() == null ? -1 : JOHTO.indexOf(m.badge());
            String pic = j >= 0 ? d.badge(j, m.badge() + " Badge") : "";
            if (pic.isEmpty()) pic = m.kind() == WeeklyStory.Kind.HOF ? "👑" : m.kind() == WeeklyStory.Kind.LEGENDARY ? "🌟" : "⭐";
            String what = switch (m.kind()) {
                case HOF -> "<b>Hall of Fame</b> · " + plural(m.users().size(), brand.player(), brand.players());
                case BADGE -> "<b>" + esc(m.title()) + "</b> · " + plural(m.users().size(), brand.player(), brand.players());
                default -> "<b>" + esc(m.title()) + "</b> <span style=\"font-size:11px;text-transform:uppercase;color:"
                        + (m.kind() == WeeklyStory.Kind.LEGENDARY ? "#b45309" : "#7c3aed") + ";\">" + m.kind().name().toLowerCase(Locale.ROOT) + "</span>";
            };
            c.append("<tr valign=\"middle\"><td width=\"44\" style=\"font-size:12px;color:").append(MUTED).append(";\">").append(weekday(m.at()))
                    .append("</td><td width=\"32\" style=\"font-size:20px;\">").append(pic).append("</td><td style=\"padding:4px 0;\">")
                    .append(what).append("<br>").append(small(esc(who(m.users(), d)))).append("</td></tr>");
        }
        card(b, "✨", "Big moments", null, c.append("</table>"));
    }

    private void catches(StringBuilder b, List<WeeklyStory.Catch> catches, long legendaries, Draw d) {
        StringBuilder c = new StringBuilder("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\">");
        for (int i = 0; i < catches.size(); i += 4) {
            c.append("<tr valign=\"top\">");
            for (int j = i; j < i + 4; j++) {
                c.append("<td width=\"25%\" align=\"center\" style=\"padding:6px 2px;\">");
                if (j < catches.size()) {
                    WeeklyStory.Catch x = catches.get(j);
                    c.append(x.tier() == null ? "" : "<div style=\"font-size:11px;font-weight:bold;color:" + tierColor(x.tier()) + ";\">" + esc(x.tier()) + "</div>")
                            .append(d.mon(x.dex(), 48, x.species()))
                            .append("<div style=\"font-weight:bold;font-size:13px;\">").append(esc(x.species())).append("</div>")
                            .append(small(esc(x.users().size() == 1 ? d.name(x.users().get(0)) : plural(x.users().size(), brand.player(), brand.players()))));
                }
                c.append("</td>");
            }
            c.append("</tr>");
        }
        card(b, "🎯", "Best catches", legendaries > 0 ? plural((int) legendaries, "legendary", "legendaries") : null, c.append("</table>"));
    }

    private void firsts(StringBuilder b, List<WeeklyReport.First> firsts, Sources s, Draw d) {
        StringBuilder c = new StringBuilder();
        List<WeeklyReport.First> shown = s.species().isEmpty() ? List.of() : firsts.stream()
                .filter(f -> WeeklyStory.dexOf(f.species(), s.species()) > 0)
                .sorted(Comparator.comparingInt(f -> tierRank(s, WeeklyStory.dexOf(f.species(), s.species()))))
                .limit(14).toList();
        if (!shown.isEmpty()) {
            c.append("<div>");
            for (WeeklyReport.First f : shown) c.append(d.mon(WeeklyStory.dexOf(f.species(), s.species()), 36, f.species()));
            if (firsts.size() > shown.size()) c.append(small(" +" + (firsts.size() - shown.size())));
            c.append("</div>");
        }
        Map<String, Integer> by = new HashMap<>();
        firsts.forEach(f -> by.merge(f.user(), 1, Integer::sum));
        by.entrySet().stream().max(Map.Entry.comparingByValue()).ifPresent(e -> c.append("<p style=\"font-size:13px;color:")
                .append(MUTED).append(";margin:8px 0 0;\">Most found by <b>").append(esc(d.name(e.getKey()))).append("</b> · ")
                .append(e.getValue()).append(" first</p>"));
        card(b, "📕", plural(firsts.size(), "new species", "new species") + " for the " + esc(brand.players()) + "' Pokédex", null, c);
    }

    private static int tierRank(Sources s, int dex) {
        String t = dex < s.tiers().size() ? s.tiers().get(dex) : null;
        int i = WeeklyStory.TIER_ORDER.indexOf(t == null ? "F" : t);
        return i < 0 ? WeeklyStory.TIER_ORDER.size() : i;
    }

    private void rivals(StringBuilder b, List<WeeklyReport.Rivalry> rivalries, Draw d) {
        StringBuilder c = new StringBuilder("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\">");
        for (WeeklyReport.Rivalry x : rivalries) {
            c.append("<tr valign=\"middle\"><td width=\"40%\" style=\"padding:4px 0;").append(x.aWins() > x.bWins() ? "font-weight:bold;" : "")
                    .append("\">").append(d.avatar(x.a(), 24)).append(" ").append(esc(d.name(x.a())))
                    .append("</td><td width=\"20%\" align=\"center\" style=\"font-size:18px;font-weight:bold;\">").append(x.aWins()).append("–").append(x.bWins())
                    .append("</td><td width=\"40%\" align=\"right\" style=\"").append(x.bWins() > x.aWins() ? "font-weight:bold;" : "").append("\">")
                    .append(esc(d.name(x.b()))).append(" ").append(d.avatar(x.b(), 24)).append("</td></tr>");
            if (x.trades() > 0)
                c.append("<tr><td colspan=\"3\" align=\"center\">").append(small("🔁 " + plural(x.trades(), "trade", "trades"))).append("</td></tr>");
        }
        card(b, "⚔️", "Rivalries", null, c.append("</table>"));
    }

    private void rhythm(StringBuilder b, List<Integer> days) {
        int peak = 0, max = 1;
        for (int i = 0; i < days.size(); i++) {
            if (days.get(i) > days.get(peak)) peak = i;
            max = Math.max(max, days.get(i));
        }
        StringBuilder c = new StringBuilder("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\">");
        for (int i = 0; i < days.size() && i < 7; i++) {
            int w = Math.max(1, days.get(i) * 100 / max);
            c.append("<tr><td width=\"36\" style=\"font-size:12px;color:").append(MUTED).append(";\">").append(DAYS[i], 0, 3)
                    .append("</td><td><table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\"><tr><td width=\"").append(w)
                    .append("%\" style=\"background:").append(i == peak ? GOLD : "#cbd5e1").append(";height:12px;font-size:0;line-height:0;\">&nbsp;</td>")
                    .append(w < 100 ? "<td style=\"font-size:0;line-height:0;\">&nbsp;</td>" : "")
                    .append("</tr></table></td><td width=\"60\" align=\"right\" style=\"font-size:12px;\">").append(num(days.get(i)))
                    .append("</td></tr>");
        }
        card(b, "📈", "Busiest: " + DAYS[peak], null, c.append("</table>"));
    }

    private void blackouts(StringBuilder b, WeeklyReport.Report r, Draw d) {
        StringBuilder c = new StringBuilder();
        if (r.mostBlackouts() != null) {
            c.append("<p style=\"margin:0;\"><b>").append(esc(d.name(r.mostBlackouts().name()))).append("</b> fell ")
                    .append(plural(r.mostBlackouts().count(), "time", "times")).append("</p>");
            if (r.deadliest() != null)
                c.append("<p style=\"margin:4px 0 0;color:").append(MUTED).append(";\">Deadliest: <b>").append(esc(r.deadliest().name()))
                        .append("</b> (").append(r.deadliest().count()).append(")</p>");
        } else {
            c.append("<p style=\"margin:0;color:").append(MUTED).append(";\">Nobody blacked out. Brave week!</p>");
        }
        card(b, "💀", plural(r.totals().getOrDefault("blackouts", 0), "blackout", "blackouts"), null, c);
    }

    /** One card: icon (emoji or an avatar), title (already escaped), an optional badge, the body. */
    private static void card(StringBuilder b, String icon, String title, String badge, CharSequence body) {
        b.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin-top:16px;border:1px solid ")
                .append(LINE).append(";border-radius:12px;\"><tr><td style=\"padding:14px 16px;\">")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin-bottom:10px;\"><tr valign=\"middle\">")
                .append("<td width=\"32\" style=\"font-size:18px;\">").append(icon).append("</td>")
                .append("<td><h2 style=\"margin:0;font-size:16px;\">").append(title).append("</h2></td>");
        if (badge != null)
            b.append("<td align=\"right\"><span style=\"font-size:12px;background:#f3f0e8;border-radius:999px;padding:3px 10px;\">")
                    .append(esc(badge)).append("</span></td>");
        b.append("</tr></table>").append(body).append("</td></tr></table>");
    }

    private static String tile(String label, String value, String sub) {
        return "<div style=\"background:#faf8f3;border-radius:10px;padding:10px;\"><div style=\"font-size:11px;text-transform:uppercase;color:"
                + MUTED + ";\">" + label + "</div><div style=\"margin:4px 0;\">" + value + "</div>" + sub + "</div>";
    }

    private static String arrow(boolean up, String text) {
        return "<div style=\"font-size:12px;color:" + (up ? UP : DOWN) + ";\">" + (up ? "▲" : "▼") + esc(text) + "</div>";
    }

    private static String small(String escaped) {
        return "<span style=\"font-size:12px;color:" + MUTED + ";\">" + escaped + "</span>";
    }

    private static String detail(WeeklyReport.Top t) {
        List<String> p = new ArrayList<>();
        if (t.caught() > 0) p.add(plural(t.caught(), "caught", "caught"));
        if (t.badges() > 0) p.add(plural(t.badges(), "badge", "badges"));
        if (t.achievements() > 0) p.add(plural(t.achievements(), "achievement", "achievements"));
        return String.join(" · ", p);
    }

    private static String who(List<String> users, Draw d) {
        if (users.size() == 1) return d.name(users.get(0));
        if (users.size() <= 3) return String.join(", ", users.stream().map(d::name).toList());
        return d.name(users.get(0)) + " and " + (users.size() - 1) + " more";
    }

    private static String tierColor(String tier) {
        return switch (tier) {
            case "S+" -> "#6d28d9";
            case "S" -> "#dc2626";
            case "M" -> "#db2777";
            case "A" -> "#b45309";
            default -> MUTED;
        };
    }

    /** nameColor's hue (saturation 60%) at a lightness that reads on white, as hex: Outlook ignores hsl(). */
    private static String color(String user, int lightness) {
        double h = WeeklyStory.hue(user), sat = 0.6, l = lightness / 100.0, c = (1 - Math.abs(2 * l - 1)) * sat;
        double x = c * (1 - Math.abs((h / 60) % 2 - 1)), m = l - c / 2;
        double[] rgb = switch ((int) (h / 60) % 6) {
            case 0 -> new double[] {c, x, 0};
            case 1 -> new double[] {x, c, 0};
            case 2 -> new double[] {0, c, x};
            case 3 -> new double[] {0, x, c};
            case 4 -> new double[] {x, 0, c};
            default -> new double[] {c, 0, x};
        };
        return String.format("#%02x%02x%02x", Math.round((rgb[0] + m) * 255), Math.round((rgb[1] + m) * 255), Math.round((rgb[2] + m) * 255));
    }

    private static String pct(long part, long whole) {
        return String.format(Locale.ROOT, "%.2f", part * 100.0 / whole);
    }

    private String day(long ms) {
        return DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH).withZone(zone).format(Instant.ofEpochMilli(ms));
    }

    private String weekday(long ms) {
        return DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH).withZone(zone).format(Instant.ofEpochMilli(ms));
    }

    private String moment(long ms) {
        return DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ENGLISH).withZone(zone).format(Instant.ofEpochMilli(ms));
    }

    private static String num(int n) {
        return String.format(Locale.US, "%,d", n);
    }

    private static String plural(int n, String one, String many) {
        return num(n) + " " + (n == 1 ? one : many);
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder o = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '&' -> o.append("&amp;");
                case '<' -> o.append("&lt;");
                case '>' -> o.append("&gt;");
                case '"' -> o.append("&quot;");
                case '\'' -> o.append("&#39;");
                default -> o.append(ch);
            }
        }
        return o.toString();
    }

    /** Names, avatars and pictures for one mail; each picture attached once. */
    private record Draw(Sources s, Map<String, byte[]> images) {
        String name(String user) {
            String n = s.name().apply(user);
            return n == null || n.isBlank() ? user : n;
        }

        String avatar(String user, int size) {
            String url = s.picture().apply(user);
            if (url != null && url.startsWith("https://"))
                return "<img src=\"" + esc(url) + "\" width=\"" + size + "\" height=\"" + size + "\" alt=\"\" style=\"border-radius:50%;vertical-align:middle;\">";
            String n = name(user);
            String initial = n.isEmpty() ? "?" : n.substring(0, n.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT);
            return "<span style=\"display:inline-block;width:" + size + "px;height:" + size + "px;line-height:" + size
                    + "px;border-radius:50%;background:" + color(user, 62) + ";color:#1d232a;font-weight:bold;text-align:center;font-size:"
                    + Math.max(10, size / 2) + "px;vertical-align:middle;\">" + esc(initial) + "</span>";
        }

        String mon(int dex, int size, String alt) {
            return picture("mon-" + dex, dex > 0 ? s.icon().apply(dex) : null, size, alt);
        }

        String badge(int index, String alt) {
            return picture("badge-" + index, s.badge().apply(index), 28, alt);
        }

        private String picture(String cid, byte[] png, int size, String alt) {
            if (png == null) return "";
            images.putIfAbsent(cid, png);
            return "<img src=\"cid:" + cid + "\" width=\"" + size + "\" height=\"" + size + "\" alt=\"" + esc(alt)
                    + "\" style=\"vertical-align:middle;image-rendering:pixelated;\">";
        }
    }
}
