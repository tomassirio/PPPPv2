package dev.pppp.config;

import java.util.Locale;

/**
 * What an operator may switch off (pppp.features.<kebab-case name>: false, e.g. wonder-trade). Everything left out is on.
 * The backend refuses a disabled feature's calls with 404 (FeatureGate, or the service itself) and stops its jobs;
 * the browser hides it (GET /api/v1/public/config "disabled"). ROM patches (intro, credits, aaaa, short-texts) take
 * effect when a console next boots.
 */
public enum Feature {
    /** Chat, its reactions and commands. */
    CHAT,
    /** /pray and the admins' list of prayers. */
    PRAYERS,
    /** Admins writing on a player's screen (/god, the admin player page). */
    GOD_MESSAGES,
    /** /dance. */
    DANCE,
    /** Waving at Pibs nearby with B. */
    WAVES,
    /** Rings and edge markers for Pibs on your map off screen. */
    RADAR,
    /** Notes left on the ground. */
    NOTES,
    /** Bloodstains where someone blacked out, their replays and reactions. */
    BLOODSTAINS,
    /** Players watching link sessions (/watch) and cheering; admins can always watch. */
    SPECTATING,
    /** Reactions on the activity feed. */
    FEED_REACTIONS,
    /** The link cable: lobby, challenges, sessions, the Cable Club setting. */
    LINK_CABLE,
    /** Wonder Trade. */
    WONDER_TRADE,
    /** Days played and their rewards. */
    DAILY_REWARDS,
    /** Admins sending Mystery Gifts (/gift, the gift picker). Gifts already queued are still delivered. */
    MYSTERY_GIFTS,
    /** The Pibs' shared Pokédex (/dex). */
    GROUP_DEX,
    /** The Sunday report. */
    WEEKLY_REPORT,
    /** The weekly report by email for those who opt in (Settings › Other). */
    WEEKLY_EMAIL,
    /** The Konami code's opera and its gift. */
    KONAMI,
    /** Oak's rewritten new-game speech (pppp.rom.oak: greeting, name, nickname, aside). */
    INTRO,
    /** Oak's picture with another face (pppp.rom.oak.face; the bundled one is TOM's head). */
    OAK_FACE,
    /** The ready-made player names and the rival's default name (pppp.rom.names, pppp.rom.rival). */
    NAMES,
    /** Crystal's third answer to "Are you a boy?": Apache Helicopter (walks as the Sailor). */
    HELICOPTER,
    /** The end credits naming one person (pppp.rom.credits). */
    CREDITS,
    /** AAAA: his phone calls, his mail and his team as Red on Mt. Silver. */
    AAAA,
    /** The shortened nurse, save, field move and box change texts. */
    SHORT_TEXTS;

    /** As written in config and sent to the browser: "wonder-trade". */
    public String key() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
