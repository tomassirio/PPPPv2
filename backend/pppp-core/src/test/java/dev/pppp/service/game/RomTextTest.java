package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;

import dev.pppp.config.PpppProperties;
import dev.pppp.config.PpppProperties.Brand;
import dev.pppp.config.PpppProperties.Oak;
import dev.pppp.model.Achievement;
import java.util.List;
import org.junit.jupiter.api.Test;

/** pppp.brand's words in ROM text and achievements: the defaults change nothing, other words fit the boxes. */
class RomTextTest {
    static final PpppProperties DEFAULTS = PpppProperties.defaults(List.of(), null);
    static final Brand TRAINERS = new Brand("Poke Party!", "Trainer", "Trainers", "Poke Party", "", "", "", "");

    @Test
    void wordsKeepOnlyWhatTheRomCanWrite() {
        assertThat(RomText.name(TRAINERS)).isEqualTo("Poke Party");
        assertThat(RomText.word("Ünï €", 12, "Pib")).isEqualTo("n");
        assertThat(RomText.word("!!!", 12, "Pib")).isEqualTo("Pib");
        assertThat(RomText.word("A very long brand name", 11, "")).isEqualTo("A very long");
    }

    @Test
    void aParagraphThatFitsIsKeptAndALongerOneWrapped() {
        String oak = "Wait, which Pib\nare you again?";
        assertThat(RomText.wrap(oak, 18)).isEqualTo(oak);
        String longer = RomText.wrap("This world is in-\nhabited by Trainers~and creatures we~call #MON.@", 18);
        for (String line : longer.split("[\n~\f]")) assertThat(RomText.width(line)).isLessThanOrEqualTo(18);
        assertThat(longer).isEqualTo("This world is in-\nhabited by~Trainers and~creatures we call~#MON.@");
        assertThat(RomText.wrap("a\fWait, which Trainers\nare you again?", 18)).isEqualTo("a\fWait, which\nTrainers are you~again?");
    }

    @Test
    void oaksTextsFitWithAnyBrand() {
        var longest = new Brand("Twelve Chars", "Superplayer1", "Superplayers", "", "", "", "", "");
        var oak = new Oak("Hey there, welcome to the best place", "Professor Willow", "Night Owl Supreme", "with many more", "");
        for (Brand b : new Brand[] {TRAINERS, longest}) {
            for (String text : Intro.texts(b, oak)) {
                for (String line : text.split("[\n~\f]")) assertThat(RomText.width(line)).as(line).isLessThanOrEqualTo(18);
            }
        }
        assertThat(String.join("|", Intro.texts(TRAINERS, DEFAULTS.rom().oak()))).contains("world of Poke~Party!", "Trainers")
                .doesNotContain("Pib");
    }

    @Test
    void theDefaultsWriteExactlyTheTextsAsBefore() {
        assertThat(Intro.texts()).startsWith(
                "QUE HACES TITAN?\fWelcome to the\nworld of PPPPv2!\fMy name is TOM.\fPeople call me the\nEGG.",
                "This world is in-\nhabited by Pibs~and creatures we~call #MON.@",
                "Pibs and #MON\nlive together by\fsupporting each\nother.\fSome pibs play\nwith #MON, some~battle with them.",
                "But we don't know\neverything about~#MON yet.\fThere are still\nmany mysteries to~"
                        + "solve (not Riemann~anymore).\fThat's why I study\n#MON every day.",
                "Wait, which Pib\nare you again?");
        assertThat(Credits.line("Tomás Sirio")).isEqualTo("    TOMÁS SIRIO@");
        assertThat(new V1Red().record()).isEqualTo(V1Red.RECORD);
        assertThat(AaaaCalls.parts("Come and get me,\nPib.")).containsExactly("Come and get me,", 0x4F, "Pib.");
    }

    @Test
    void everyCallWrittenAsTheChartHasItIsTheCallItself() {
        for (AaaaCalls.Call c : AaaaCalls.CALLS) {
            StringBuilder text = new StringBuilder();
            for (Object p : c.text()) text.append(p instanceof String str ? str : p.equals(0x4F) ? "\n" : "~");
            assertThat(AaaaCalls.parts(text.toString())).as(c.id()).containsExactly(c.text());
        }
    }

    @Test
    void emptyOakWordsAreLeftOut() {
        String first = Intro.texts(DEFAULTS.brand(), new Oak("", "", "", "", ""))[0];
        assertThat(first).isEqualTo("Welcome to the\nworld of PPPPv2!");
        assertThat(Intro.texts(DEFAULTS.brand(), new Oak("", "", "", "", ""))[3]).contains("solve.");
    }

    @Test
    void creditsCallsAndRedTakeOtherNames() {
        assertThat(Credits.line("Ada Lovelace-King")).isEqualTo(" ADA LOVELACEKING@");
        assertThat(Credits.line("€€")).isNull();
        assertThat(AaaaCalls.parts("Hello there from the far mountain!")).containsExactly("Hello there from", 0x4F, "the far mountain!");
        byte[] bob = new V1Red("Bob").record();
        assertThat(bob[0] & 0xFF).isEqualTo(0x81); // B
        assertThat(bob[3] & 0xFF).isEqualTo(0x50);
        assertThat(bob.length).isEqualTo(V1Red.RECORD.length - 1);
    }

    @Test
    void aaaasMailThanksFitsItsLine() {
        assertThat(AaaaMail.thanks("Thank you, Pib!", "Pib")).isEqualTo("Thank you, Pib!");
        assertThat(AaaaMail.thanks("Thank you, Pib!", "Trainer")).isEqualTo("Thanks, Trainer!");
        assertThat(AaaaMail.thanks("Thank you, Pib!", "Superplayer")).isEqualTo("Thank you!");
    }

    @Test
    void achievementsSayTheBrandsWord() {
        var a = Achievement.of("x", "Link", "Social Butterfly", "Link up with 5 different Pibs", 10, "another Pib's Pokémon");
        var w = a.worded("Trainer", "Trainers");
        assertThat(w.description()).isEqualTo("Link up with 5 different Trainers");
        assertThat(w.note()).isEqualTo("another Trainer's Pokémon");
        assertThat(a.worded("Pib", "Pibs")).isEqualTo(a);
    }
}
