package dev.pppp.service.game;

import dev.pppp.config.Feature;
import dev.pppp.config.PpppProperties;
import dev.pppp.config.PpppProperties.Aaaa;
import dev.pppp.config.PpppProperties.Brand;
import dev.pppp.emulator.Bus;
import dev.pppp.model.LiveEvent;
import dev.pppp.repository.PlayerRepository;
import dev.pppp.service.CartridgeService;
import dev.pppp.service.PlayerConsoles;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * AAAA phones: real Pokégear calls in Gold, Silver and Crystal. "???" rings at story moments with static on the line,
 * gets into the phone at the first one, and is AAAA from the moment he wins on Mt. Silver (as Red: V1Red) until the
 * player beats him. Each call goes once per player, only when its moment happens (an achievement unlocking, or a
 * battle ending as {@link #battles} sees it), queued in pibs:player:{userId} fields "call:{id}" ("pending", then the
 * time it rang) and rung, oldest story first, while the player is free in the overworld with a tab open.
 * <p>
 * ROM ({@link #patch}, at insert; pret engine/phone/phone.asm, data/phone/*.asm, addresses from pokecrystal11.sym and
 * pokegold.sym, the same in pokesilver.sym):
 * <ul>
 *   <li>PhoneContacts entry 8 (one of the three unused TRAINER_NONE, PHONE_00 rows in all three games) becomes the
 *   caller: TRAINER_NONE with name index 6 ("???") or 7 ("AAAA"), map N_A, callee script ANYTIME (the Pokégear's
 *   call), no caller script time (so never a random call).</li>
 *   <li>NonTrainerCallerNames (5 names in Gold/Silver, 6 in Crystal) is copied with those two into the free tail of
 *   the phone bank ($24:7fc0) and GetCallerName.NotTrainer's {@code ld hl, NonTrainerCallerNames} pointed at it. Name
 *   index 0 ("----------") stays: the Pokégear shows it for empty slots. Crystal's names carry their ':', Gold's code
 *   adds it.</li>
 *   <li>The texts and scripts go into the free tail of bank 3 ($7b00-$7eff; PokecenterDig has $7f00 on).</li>
 * </ul>
 * Ringing ({@link #ring}): the console's wCurCaller is set to 8 and wCallerContact's caller script to the call's, then
 * the map re-entry script queue (as PokecenterDig) runs {@code pause 30; farsjump Script_ReceivePhoneCall}: the same
 * rings, caller ID box, {@code memcall} of the caller script, "Click!" and hang-up as any call (CheckSpecialPhoneCall
 * does the same with a SpecialPhoneCallList entry, which would mean patching that table and saving its id).
 * <p>
 * Calling ??? back counts in event flags 2046 and 2047 (unused in all three: pret constants/event_flags.asm, "Unused:
 * next 48/116 events" before 2048), so it lives in the save: "......" twice, "so many commands at once" the third
 * time, round again. AAAA answers "AY LMAOCHAMP" until beaten, then thanks for playing.
 */
@Component
public class AaaaCalls {
    private static final Logger log = LoggerFactory.getLogger(AaaaCalls.class);

    private static final Object LINE = 0x4F, CONT = 0x55, DONE = 0x57;

    /** One call: its id (Redis field "call:{id}"), whether it is AAAA's (it reveals him), the text in phone lines of 18. */
    record Call(String id, boolean aaaa, Object... text) {}

    /** In story order: a backlog rings in this order. */
    static final List<Call> CALLS = List.of(
            new Call("badge", false, "............", LINE, "............"),
            new Call("rocket", false, "........ROCKET", LINE, ".........."),
            new Call("blackout", false, "....B....B....", LINE, "..START......"),
            new Call("birb", false, "....a new birb?", LINE, "........."),
            new Call("champion", false, "...... A new", LINE, "champion, huh?"),
            new Call("kanto", false, "Come and get me,", LINE, "Pib."),
            new Call("lost", true, "AY LMAOCHAMP"),
            new Call("beaten", true, "GG champ! Thanks", LINE, "for playing", CONT, "PPPPv2!"));
    /** The call ids, in story order (GameMetrics). */
    public static final List<String> IDS = CALLS.stream().map(Call::id).toList();

    /** What ??? says when the player calls: twice the first, then the second. */
    static final Object[] DOTS = {"............", LINE, "............"},
            COMMANDS = {"........ so many", LINE, "commands at", CONT, "once........"};

    /** The achievements that ring a call (Achievements ids). */
    static final Map<String, String> ACHIEVEMENTS = Map.of("zephyr-badge", "badge", "rocket-bust", "rocket",
            "tin-tower-guardian", "birb", "whirl-islands-guardian", "birb", "champion-of-johto", "champion",
            "back-to-kanto", "kanto");

    /** Who answers the Pokégear: ??? (nobody beat or met him yet), AAAA laughing, AAAA beaten. */
    enum Stage { UNKNOWN, REVEALED, BEATEN }

    /**
     * Per game: PhoneContacts, GetCallerName.NotTrainer's {@code ld hl} (+4), NonTrainerCallerNames and its length,
     * Script_ReceivePhoneCall (all bank $24); WRAM wCurCaller, wCallerContact, wMapReentryScriptQueueFlag, wBattleMode
     * (wOtherTrainerClass +2, wBattleType +3), wLinkMode, wBattleResult, wInBattleTowerBattle (Crystal only); script
     * opcodes pause and end (the others are the same in both: macros/scripts/events.asm). For Dr. Egg's box-full call:
     * Script_SpecialBillCall.LoadBillScript (bank $24, its {@code ld e, PHONE_BILL}), wCurBox, wScriptVar,
     * wGameLogicPaused, OpenSRAM, CloseSRAM (bank 0), SaveGameData, AskOverwriteSaveFile, SaveBox, LoadBox (bank 5).
     */
    record Layout(boolean crystal, int contacts, int namesLd, int names, int nameCount, int receiveCall, int curCaller,
                  int callerContact, int reentry, int battleMode, int linkMode, int battleResult, int towerBattle,
                  int pause, int end, int loadBill, int curBox, int scriptVar, int paused, int openSram, int closeSram,
                  int saveGameData, int askOverwrite, int saveBox, int loadBox) {}

    static final Layout CRYSTAL = new Layout(true, 0x445F, 0x43C9, 0x43D6, 6, 0x4241, 0xDBF9, 0xD03F, 0xD45C,
            0xD22D, 0xC2DC, 0xD0EE, 0xCFC0, 0x8B, 0x91, 0x425C, 0xDB72, 0xC2DD, 0xC2CD, 0x2FCB, 0x2FE1,
            0x4B85, 0x4B89, 0x4E0C, 0x5021),
            GOLD_SILVER = new Layout(false, 0x443A, 0x43BD, 0x43CD, 5, 0x4249, 0xD943, 0xCF2A, 0xD183,
                    0xD116, 0xD042, 0xCFE9, -1, 0x8A, 0x90, 0x4264, 0xD8BC, 0xD173, 0xC1CC, 0x30E1, 0x30F1,
                    0x4C23, 0x4C27, 0x4DF6, 0x5065);

    private static final int PHONE_BANK = 0x24, SCRIPT_BANK = 3, SCRIPTS = 0x7B00, SCRIPTS_END = 0x7F00,
            NAMES = 0x7FC0, NAMES_END = 0x8000, CONTACT = 8, CONTACT_SIZE = 12, SCRIPT2_BANK = 9, ANYTIME = 7,
            UNKNOWN_NAME = 6, AAAA_NAME = 7, EGG_NAME = 8, EGG_CONTACT = 9, PHONE_BILL = 3, SAVE_BANK = 5,
            FLAG_1 = 2046, FLAG_2 = 2047;
    private static final int CALLASM = 0x0E, IFEQUAL = 0x06, SJUMP_FAR = 0x04, IFTRUE = 0x09, ADDCELLNUM = 0x28, CHECKEVENT = 0x31, CLEAREVENT = 0x32,
            SETEVENT = 0x33, WRITETEXT = 0x4C, LD_HL = 0x21, TERMINATOR = 0x50;
    /** pret: RED is trainer class $3f; WIN 0, LOSE 1 (wBattleResult, under BATTLERESULT_BITMASK); BATTLETYPE_CANLOSE 1. */
    private static final int RED = 0x3F, WIN = 0, LOSE = 1, CANLOSE = 1, RESULT_MASK = 0x3F;

    /** Where things went in bank 3: each call's caller script, the ring script, the three callee scripts. */
    record Built(Layout at, byte[] rom, Map<String, Integer> callers, int ring, Map<Stage, Integer> callees, int boxFull) {}

    private final PlayerConsoles consoles;
    private final PlayerRepository players;
    private final PokecenterDig dig;
    private final CartridgeService cartridges;
    private final Map<String, Optional<Built>> built = new ConcurrentHashMap<>(); // by cartridge id

    private final PpppProperties.Features features;
    /** pppp.brand (the "Pib." and "PPPPv2!" in the calls) and pppp.rom.aaaa (his name and what the calls say). */
    private final Brand brand;
    private final Aaaa aaaa;

    public AaaaCalls(PlayerConsoles consoles, PlayerRepository players, PokecenterDig dig, CartridgeService cartridges,
                     PpppProperties props) {
        this.features = props.flags();
        this.brand = props.brand();
        this.aaaa = props.rom().aaaa();
        this.consoles = consoles;
        this.players = players;
        this.dig = dig;
        this.cartridges = cartridges;
        consoles.onBattle((userId, outcome) -> Thread.ofVirtual().start(() -> battle(userId, outcome)));
    }

    @EventListener
    public void onAchievement(LiveEvent event) {
        if (!features.on(Feature.AAAA) || !"ACHIEVEMENT_UNLOCKED".equals(event.type()) || !(event.payload() instanceof Map<?, ?> m)) return;
        String call = ACHIEVEMENTS.get(m.get("id"));
        if (call != null) queue((String) m.get("user"), call);
    }

    /** A battle ended (see {@link #battles}): AAAA laughs at a loss to him, until he is beaten. */
    void battle(String userId, String outcome) {
        if (!features.on(Feature.AAAA)) return;
        if ("lost".equals(outcome) && players.aaaaCalls(userId).containsKey("beaten")) return;
        queue(userId, outcome);
    }

    /** Dev only: queues call again (or "forget": every call). Returns what happened. */
    public String redo(String userId, String call) {
        if ("forget".equals(call)) {
            players.aaaaCalls(userId).keySet().forEach(c -> players.forgetAaaaCall(userId, c));
            return "forgotten";
        }
        if (CALLS.stream().noneMatch(c -> c.id().equals(call))) return "no call " + call;
        players.forgetAaaaCall(userId, call);
        queue(userId, call);
        return "queued";
    }

    void queue(String userId, String call) {
        if (players.queueAaaaCall(userId, call)) log.info("AAAA's {} call queued for {}", call, userId);
    }

    /** Every 5 s: each awake Gen 2 console with a call waiting, free in the overworld, rings with the oldest. */
    @Scheduled(fixedDelayString = "${pppp.jobs.aaaa-calls:5s}")
    public void deliver() {
        if (!features.on(Feature.AAAA)) return;
        for (String id : consoles.running()) {
            if (!consoles.isAwake(id) || consoles.linkedWith(id) != null) continue;
            Map<String, String> calls = players.aaaaCalls(id);
            Call next = CALLS.stream().filter(c -> "pending".equals(calls.get(c.id()))).findFirst().orElse(null);
            if (next == null) continue;
            PokecenterDig.Game game = dig.game(id);
            Built b = built(id);
            if (game == null || b == null) continue;
            if (next.aaaa()) { // his name on the caller ID, and his answer on the Pokégear, from this call on
                Map<String, String> after = new HashMap<>(calls);
                after.put(next.id(), "now");
                consoles.patchRom(id, contact(b, stage(after)));
            }
            Boolean rang = consoles.withBus(id, bus -> PokecenterDig.busy(game, bus) == null && ring(b, bus, b.callers().get(next.id())));
            if (Boolean.TRUE.equals(rang)) {
                players.madeAaaaCall(id, next.id());
                log.info("AAAA's {} call rings for {}", next.id(), id);
            }
        }
    }

    /** Who answers the Pokégear, by the calls that rang (Redis "call:" fields; "pending" ones have not). */
    public static Stage stage(Map<String, String> calls) {
        boolean beaten = calls.containsKey("beaten") && !"pending".equals(calls.get("beaten"));
        boolean lost = calls.containsKey("lost") && !"pending".equals(calls.get("lost"));
        return beaten ? Stage.BEATEN : lost ? Stage.REVEALED : Stage.UNKNOWN;
    }

    /** Arms a call running script (bank 3) as the caller's; the console must be free (PokecenterDig.busy). */
    static boolean ring(Built b, Bus bus, int script) {
        Layout at = b.at();
        bus.setByte(at.curCaller(), CONTACT);
        bus.setByte(at.callerContact() + SCRIPT2_BANK, SCRIPT_BANK);
        bus.setByte(at.callerContact() + SCRIPT2_BANK + 1, script & 0xFF);
        bus.setByte(at.callerContact() + SCRIPT2_BANK + 2, script >> 8);
        bus.setByte(at.reentry() + 1, SCRIPT_BANK);
        bus.setByte(at.reentry() + 2, b.ring() & 0xFF);
        bus.setByte(at.reentry() + 3, b.ring() >> 8);
        bus.setByte(at.reentry(), 1); // last: the flag arms it
        return true;
    }

    private Built built(String userId) {
        String cartridge = consoles.game(userId);
        return cartridge == null ? null : built.computeIfAbsent(cartridge, c -> {
            try {
                return Optional.ofNullable(build(Files.readAllBytes(cartridges.require(c)), brand, aaaa));
            } catch (IOException | RuntimeException e) {
                log.warn("No AAAA calls in {}: {}", c, e.getMessage());
                return Optional.empty();
            }
        }).orElse(null);
    }

    /** The ROM with the calls in it, ??? or AAAA answering as stage says; untouched when not as pret has it. */
    public static byte[] patch(byte[] rom, Stage stage) {
        PpppProperties d = PpppProperties.defaults(List.of(), null);
        return patch(rom, stage, d.brand(), d.rom().aaaa());
    }

    /** As patch(rom, stage), in brand's and aaaa's words (the running console's ring must use the same: build). */
    public static byte[] patch(byte[] rom, Stage stage, Brand brand, Aaaa aaaa) {
        Built b = build(rom, brand, aaaa);
        if (b == null) return rom;
        contact(b, stage).forEach((offset, value) -> b.rom()[offset] = (byte) (int) value);
        return b.rom();
    }

    /** PhoneContacts entry 8 for the stage: name index, ANYTIME, callee script (bank 3); as ROM offset -> byte. */
    static Map<Integer, Integer> contact(Built b, Stage stage) {
        int at = offset(PHONE_BANK, b.at().contacts()) + CONTACT * CONTACT_SIZE, callee = b.callees().get(stage);
        return Map.of(at + 1, stage == Stage.UNKNOWN ? UNKNOWN_NAME : AAAA_NAME, at + 4, ANYTIME, at + 5, SCRIPT_BANK,
                at + 6, callee & 0xFF, at + 7, callee >> 8);
    }

    static Built build(byte[] rom) {
        PpppProperties d = PpppProperties.defaults(List.of(), null);
        return build(rom, d.brand(), d.rom().aaaa());
    }

    /**
     * Gold, Silver or Crystal laid out as pret has it, with the space free: a patched copy, the calls in brand's
     * words ("Pib." and "PPPPv2!"; RomText), his name and each call's text as aaaa says; else null.
     */
    static Built build(byte[] rom, Brand brand, Aaaa aaaa) {
        Boolean crystal = PokemonGen2.crystal(rom);
        if (crystal == null) return null;
        Layout at = crystal ? CRYSTAL : GOLD_SILVER;
        int contact = offset(PHONE_BANK, at.contacts()) + CONTACT * CONTACT_SIZE, ld = offset(PHONE_BANK, at.namesLd());
        int[] unused = {0, 0, 0xFF, 0xFF, 0}; // TRAINER_NONE, PHONE_00, N_A, no callee time
        for (int i = 0; i < unused.length; i++) {
            if ((rom[contact + i] & 0xFF) != unused[i] || (rom[contact + CONTACT_SIZE + i] & 0xFF) != unused[i]) return null;
        }
        int loadBill = offset(PHONE_BANK, at.loadBill()), saveGameData = offset(SAVE_BANK, at.saveGameData());
        if ((rom[loadBill] & 0xFF) != 0x1E || rom[loadBill + 1] != PHONE_BILL || (rom[loadBill + 2] & 0xFF) != 0xC3
                || (rom[saveGameData] & 0xFF) != 0xCD || (rom[saveGameData + 3] & 0xFF) != 0xC9) return null;
        if ((rom[ld] & 0xFF) != LD_HL || u16(rom, ld + 1) != at.names()) return null;
        if (!zero(rom, offset(SCRIPT_BANK, SCRIPTS), offset(SCRIPT_BANK, SCRIPTS_END))
                || !zero(rom, offset(PHONE_BANK, NAMES), offset(PHONE_BANK, NAMES_END))) return null;
        byte[] out = rom.clone();

        // Names: the game's, padded with "----------" (index 0) up to 6, then ???, AAAA and Dr. Egg.
        int table = offset(PHONE_BANK, NAMES), strings = NAMES + 2 * (EGG_NAME + 1);
        for (int i = 0; i < UNKNOWN_NAME; i++) put16(out, table + 2 * i, u16(rom, offset(PHONE_BANK, at.names()) + 2 * (i < at.nameCount() ? i : 0)));
        String colon = crystal ? ":" : "";
        String[] ours = {"???" + colon, RomText.word(aaaa.name(), 7, "AAAA") + colon, "DR.EGG" + colon};
        for (int i = 0; i < ours.length; i++) {
            byte[] s = name(ours[i]);
            put16(out, table + 2 * (UNKNOWN_NAME + i), strings);
            System.arraycopy(s, 0, out, offset(PHONE_BANK, strings), s.length);
            strings += s.length;
        }
        put16(out, ld + 1, NAMES);

        // Bank 3: texts, then scripts.
        var asm = new Object() {
            int pc = SCRIPTS;

            int put(byte[] bytes) {
                System.arraycopy(bytes, 0, out, offset(SCRIPT_BANK, pc), bytes.length);
                pc += bytes.length;
                return pc - bytes.length;
            }

            int put(int... bytes) {
                byte[] b = new byte[bytes.length];
                for (int i = 0; i < bytes.length; i++) b[i] = (byte) bytes[i];
                return put(b);
            }
        };
        Map<String, Integer> texts = new LinkedHashMap<>(), callers = new LinkedHashMap<>();
        for (Call c : CALLS) {
            String own = aaaa.calls().get(c.id());
            texts.put(c.id(), asm.put(PokecenterDig.text(text(worded(own == null ? c.text() : parts(own), brand)))));
        }
        int dots = asm.put(PokecenterDig.text(text(DOTS))), commands = asm.put(PokecenterDig.text(text(COMMANDS)));
        for (Call c : CALLS) {
            int t = texts.get(c.id());
            callers.put(c.id(), "badge".equals(c.id())
                    ? asm.put(WRITETEXT, t & 0xFF, t >> 8, ADDCELLNUM, CONTACT, at.end())
                    : asm.put(WRITETEXT, t & 0xFF, t >> 8, at.end()));
        }
        int ring = asm.put(at.pause(), 30, SJUMP_FAR, PHONE_BANK, at.receiveCall() & 0xFF, at.receiveCall() >> 8);
        // ??? on the Pokégear: flag 1 clear: set it, dots. Flag 2 clear: set it, dots. Else clear both, commands.
        int unknown = asm.pc, second = unknown + 13, third = second + 13;
        asm.put(CHECKEVENT, FLAG_1 & 0xFF, FLAG_1 >> 8, IFTRUE, second & 0xFF, second >> 8,
                SETEVENT, FLAG_1 & 0xFF, FLAG_1 >> 8, WRITETEXT, dots & 0xFF, dots >> 8, at.end());
        asm.put(CHECKEVENT, FLAG_2 & 0xFF, FLAG_2 >> 8, IFTRUE, third & 0xFF, third >> 8,
                SETEVENT, FLAG_2 & 0xFF, FLAG_2 >> 8, WRITETEXT, dots & 0xFF, dots >> 8, at.end());
        asm.put(CLEAREVENT, FLAG_1 & 0xFF, FLAG_1 >> 8, CLEAREVENT, FLAG_2 & 0xFF, FLAG_2 >> 8,
                WRITETEXT, commands & 0xFF, commands >> 8, at.end());
        int lost = texts.get("lost"), beaten = texts.get("beaten");
        int laughing = asm.put(WRITETEXT, lost & 0xFF, lost >> 8, at.end());
        int thanks = asm.put(WRITETEXT, beaten & 0xFF, beaten >> 8, at.end());
        int boxFull = boxFull(asm::put, () -> asm.pc, at);
        // Contact 9 is Dr. Egg (name 8, never on the Pokégear) calling with it; the box-full call loads him, not Bill.
        int egg = contact + CONTACT_SIZE;
        out[egg + 1] = EGG_NAME;
        out[egg + 9] = SCRIPT_BANK;
        put16(out, egg + 10, boxFull);
        out[loadBill + 1] = EGG_CONTACT;
        if (asm.pc > SCRIPTS_END) throw new IllegalStateException("AAAA's calls outgrew bank 3's free space");
        return new Built(at, out, callers, ring, Map.of(Stage.UNKNOWN, unknown, Stage.REVEALED, laughing, Stage.BEATEN, thanks),
                boxFull);
    }

    /** Dr. Egg's words: the box he changed to (wScriptVar, 1-based), every box full, the save refused. */
    static final Object[] CHANGED = {"Your box is full,", LINE, "I changed it to", CONT, "Box "},
            ALL_FULL = {"Chimwenwencha", LINE, "tenes todas las", CONT, "cajas chenas"},
            REFUSED = {"Your box is full,", LINE, "but I could not", CONT, "save the game."};

    /**
     * Dr. Egg's box-full call, in place of Bill's (Script_reloadmapafterbattle rings Script_SpecialBillCall when a wild
     * catch filled the box: BATTLERESULT_BOX_FULL). Its caller script (bank 3) runs {@code callasm} of the routine below,
     * then says which box he changed to, or that every box is full, or that the save was refused. The routine (bank 3,
     * GB code) finds the next box after wCurBox with room (count byte of sBoxN: bank 2 $a000 + $450 per box for 1-7, bank 3
     * for 8-14; wrapping from 14 to 1; the current box is the one full), then does what ChangeBoxSaveGame does after its
     * Yes/No, silently: AskOverwriteSaveFile (asks only over another player's file), SaveBox, wCurBox, LoadBox,
     * SaveGameData (bank 5, by FarCall). wScriptVar: the new box 1-14, 0 none with room, $FF refused. Returns the script.
     */
    static int boxFull(Function<int[], Integer> put, IntSupplier pc, Layout at) {
        int changed = put.apply(bytes(concat(PokecenterDig.text(CHANGED), new byte[] {0x50, 0x09, (byte) at.scriptVar(),
                (byte) (at.scriptVar() >> 8), 0x12, 0x00, (byte) 0xE8, (byte) 0x57}))); // text_decimal, "." done
        int full = put.apply(bytes(PokecenterDig.text(text(ALL_FULL))));
        int refused = put.apply(bytes(PokecenterDig.text(text(REFUSED))));
        int cb = at.curBox(), sv = at.scriptVar(), pz = at.paused();
        int code = put.apply(new int[] {
                0xFA, cb & 0xFF, cb >> 8,     //      ld a, [wCurBox]
                0x47, 0x4F,                   //      ld b, a; ld c, a
                0x0C, 0x79, 0xFE, 14,         // next: inc c; ld a, c; cp NUM_BOXES
                0x38, 0x02, 0xAF, 0x4F,       //      jr c, .in; xor a; ld c, a
                0xB8, 0x28, 0x55,             // in:  cp b; jr z, .none (back at the full one)
                0xC5,                         //      push bc
                0x21, 0x00, 0xA0,             //      ld hl, sBox1
                0x11, 0x50, 0x04,             //      ld de, $450
                0x06, 0x02, 0xFE, 0x07,       //      ld b, BANK(sBox1); cp 7
                0x38, 0x03, 0xD6, 0x07, 0x04, //      jr c, .mul; sub 7; inc b (sBox8 on in bank 3)
                0xA7, 0x28, 0x04,             // mul: and a; jr z, .read
                0x19, 0x3D, 0x18, 0xF9,       //      add hl, de; dec a; jr .mul
                0x78, 0xCD, at.openSram() & 0xFF, at.openSram() >> 8, // read: ld a, b; call OpenSRAM
                0x7E, 0xCD, at.closeSram() & 0xFF, at.closeSram() >> 8, // ld a, [hl] (the count); call CloseSRAM (keeps af)
                0xC1, 0xFE, 20, 0x30, 0xD1,   //      pop bc; cp MONS_PER_BOX; jr nc, .next
                0xC5, 0x3E, SAVE_BANK, 0x21, at.askOverwrite() & 0xFF, at.askOverwrite() >> 8, 0xCF, // farcall AskOverwriteSaveFile
                0xC1, 0x38, 0x2A,             //      pop bc; jr c, .refused (FarCall keeps f and bc)
                0x3E, 0x01, 0xEA, pz & 0xFF, pz >> 8, // ld [wGameLogicPaused], TRUE
                0xC5, 0x3E, SAVE_BANK, 0x21, at.saveBox() & 0xFF, at.saveBox() >> 8, 0xCF, // farcall SaveBox
                0xC1, 0x79, 0xEA, cb & 0xFF, cb >> 8, // pop bc; ld [wCurBox], c
                0x3E, SAVE_BANK, 0x21, at.loadBox() & 0xFF, at.loadBox() >> 8, 0xCF, // farcall LoadBox
                0x3E, SAVE_BANK, 0x21, at.saveGameData() & 0xFF, at.saveGameData() >> 8, 0xCF, // farcall SaveGameData
                0xAF, 0xEA, pz & 0xFF, pz >> 8, // ld [wGameLogicPaused], FALSE
                0xFA, cb & 0xFF, cb >> 8, 0x3C, // ld a, [wCurBox]; inc a
                0x18, 0x05,                   //      jr .store
                0xAF, 0x18, 0x02,             // none: xor a; jr .store
                0x3E, 0xFF,                   // refused: ld a, $FF
                0xEA, sv & 0xFF, sv >> 8, 0xC9}); // store: ld [wScriptVar], a; ret
        int script = pc.getAsInt(), none = script + 16, no = none + 4;
        put.apply(new int[] {CALLASM, SCRIPT_BANK, code & 0xFF, code >> 8, IFEQUAL, 0, none & 0xFF, none >> 8,
                IFEQUAL, 0xFF, no & 0xFF, no >> 8, WRITETEXT, changed & 0xFF, changed >> 8, at.end(),
                WRITETEXT, full & 0xFF, full >> 8, at.end(), WRITETEXT, refused & 0xFF, refused >> 8, at.end()});
        return script;
    }

    private static int[] bytes(byte[] b) {
        int[] out = new int[b.length];
        for (int i = 0; i < b.length; i++) out[i] = b[i] & 0xFF;
        return out;
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /**
     * A frame hook for a console (one each): tells outcome how each battle ended, once: "beaten" (won against Red's
     * class, AAAA: V1Red), "lost" (lost to him) or "blackout" (lost one that blacks out: not BATTLETYPE_CANLOSE, a
     * link or a Battle Tower battle). wBattleResult stays after CleanUpBattleRAM clears wBattleMode, class and type
     * (pret engine/battle/core.asm), so those are kept from the battle's last frame. Not Gold/Silver/Crystal: nothing.
     */
    public static Consumer<Bus> battles(Consumer<String> outcome) {
        return new Consumer<>() {
            Layout at;
            boolean known, inBattle, noBlackout;
            int trainerClass, type;

            @Override
            public void accept(Bus bus) {
                if (!known) {
                    known = true;
                    Boolean crystal = PokecenterDig.crystal(bus);
                    at = crystal == null ? null : crystal ? CRYSTAL : GOLD_SILVER;
                }
                if (at == null || bus.wramBank() != 1) return;
                if (u8(bus, at.battleMode()) != 0) {
                    inBattle = true;
                    trainerClass = u8(bus, at.battleMode() + 2);
                    type = u8(bus, at.battleMode() + 3);
                    // from the battle's last frame, as the class: a console resumed mid-battle runs a few frames of
                    // power-on noise first, which once read as a Tower battle and lost a win over AAAA+
                    noBlackout = u8(bus, at.linkMode()) != 0 || at.towerBattle() >= 0 && (u8(bus, at.towerBattle()) & 1) != 0;
                    return;
                }
                if (!inBattle) return;
                boolean skip = noBlackout;
                inBattle = noBlackout = false;
                if (skip) return;
                int result = u8(bus, at.battleResult()) & RESULT_MASK;
                if (trainerClass == RED && result == WIN) outcome.accept("beaten");
                else if (result == LOSE && type != CANLOSE) outcome.accept(trainerClass == RED ? "lost" : "blackout");
            }
        };
    }

    /** Phone text: strings and control bytes, ended by done. */
    /**
     * A call's text from pppp.rom.aaaa.calls ('\n' a new line, '~' a scrolling one): what the phone's charmap has
     * (letters, digits, space . , ? ! :), wrapped again where a line passes 18, as the text's parts.
     */
    static Object[] parts(String text) {
        String t = RomText.wrap(text.replaceAll("[^A-Za-z0-9 .,?!:\n~]", ""), 18);
        List<Object> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (char c : t.toCharArray()) {
            if (c != '\n' && c != '~') {
                line.append(c);
                continue;
            }
            out.add(line.toString());
            out.add(c == '\n' ? LINE : CONT);
            line.setLength(0);
        }
        out.add(line.toString());
        return out.toArray();
    }

    /** The call's strings with "Pib" and "PPPPv2" in brand's words. */
    private static Object[] worded(Object[] parts, Brand brand) {
        Object[] out = parts.clone();
        for (int i = 0; i < out.length; i++) {
            if (out[i] instanceof String s) out[i] = s.replace("PPPPv2", RomText.name(brand)).replace("Pib", RomText.player(brand));
        }
        return out;
    }

    private static Object[] text(Object... parts) {
        Object[] out = java.util.Arrays.copyOf(parts, parts.length + 1);
        out[parts.length] = DONE;
        return out;
    }

    /** A name in pret's charmap, '@'-ended. */
    private static byte[] name(String s) {
        byte[] t = PokecenterDig.text(s); // TX_START first
        byte[] out = java.util.Arrays.copyOfRange(t, 1, t.length + 1);
        out[out.length - 1] = TERMINATOR;
        return out;
    }

    private static boolean zero(byte[] rom, int from, int to) {
        for (int i = from; i < to; i++) if (rom[i] != 0) return false;
        return true;
    }

    private static int offset(int bank, int address) {
        return bank * 0x4000 + address - 0x4000;
    }

    private static int u16(byte[] rom, int at) {
        return rom[at] & 0xFF | (rom[at + 1] & 0xFF) << 8;
    }

    private static void put16(byte[] rom, int at, int value) {
        rom[at] = (byte) value;
        rom[at + 1] = (byte) (value >> 8);
    }

    private static int u8(Bus bus, int address) {
        return bus.getByte(address) & 0xFF;
    }
}
