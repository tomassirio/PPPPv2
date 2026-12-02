package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;

import dev.pppp.config.PpppProperties;
import java.util.List;
import org.junit.jupiter.api.Test;

class GhostsTest {

    /** A real step left in Gold's Pokémon Center 2F: wXCoord 5 -> 4 while hSCX runs 0, 254, ..., 240. */
    @Test
    void worldFollowsTheScrollThroughAStep() {
        int anchor = 0 - 16 * 5; // standing on x 5 with the scroll at 0
        assertThat(Ghosts.world(5, 0, anchor)).isEqualTo(80);
        assertThat(Ghosts.world(5, 254, anchor)).isEqualTo(78);
        assertThat(Ghosts.world(4, 242, anchor)).isEqualTo(66); // wXCoord flips before the scroll is done
        assertThat(Ghosts.world(4, 240, anchor)).isEqualTo(64);
        assertThat(Ghosts.world(6, 16, anchor)).isEqualTo(96); // and a step right
    }

    /** Crystal swaps WRAM banks many times a second: a frame that cannot be read shows the last frame's ghosts. */
    @Test
    void anUnreadableFrameKeepsTheLastGhosts() {
        var ghosts = new Ghosts(null, PpppProperties.defaults(List.of(), null));
        int[] sprite = new int[16 * 16];
        sprite[0] = 0xFFFFFFFF;
        ghosts.drawAll("me", new int[160 * 144], List.of(new Ghosts.Drawn(sprite, 40, 20)));
        int[] next = new int[160 * 144];
        ghosts.drawLast("me", next);
        assertThat(next[20 * 160 + 40]).isNotZero();
        int[] other = new int[160 * 144];
        ghosts.drawLast("someone-else", other); // nothing drawn for them yet
        assertThat(other).containsOnly(0);
        ghosts.leave("me");
        int[] after = new int[160 * 144];
        ghosts.drawLast("me", after);
        assertThat(after).containsOnly(0);
    }

    @Test
    void drawBlendsAndClipsAtTheEdge() {
        int[] screen = new int[160 * 144], sprite = new int[16 * 16];
        sprite[0] = 0xFFFFFFFF; // top left opaque white, the rest see-through
        sprite[15] = 0xFFFFFFFF;
        Ghosts.draw(screen, sprite, 150, 0); // columns 10-15 fall off the right edge
        assertThat(screen[150]).isNotZero().isLessThan(0xFFFFFF);
        assertThat(screen[151]).isZero();
        Ghosts.draw(screen, sprite, -15, 5); // only its last column shows, at x 0
        assertThat(screen[5 * 160]).isNotZero();
    }

    /** Two console workers and the brain: each worker tells the others where its players stand. */
    @Test
    void playersOnOtherWorkersShowUp() {
        var props = PpppProperties.defaults(List.of(), null);
        var a = new Ghosts(null, props);
        var b = new Ghosts(null, props);
        var brain = new Ghosts(null, props);
        a.stand(new Ghosts.Mark("ann", "ROUTE_29", 160, 80, "gold", 1, 0, 0, true), new int[256]);
        b.stand(new Ghosts.Mark("bob", "ROUTE_29", 208, 80, "silver", 1, 0, 0, true), new int[256]); // 3 steps right
        var fromA = a.changed();
        assertThat(a.changed()).as("nothing new").isEmpty();
        b.apply(fromA);
        brain.apply(fromA);
        brain.apply(b.changed());
        assertThat(b.onScreen("bob")).extracting(Ghosts.OnScreen::user).containsExactly("bob", "ann");
        assertThat(brain.onScreen("ann")).extracting(Ghosts.OnScreen::user).containsExactly("ann", "bob");
        assertThat(brain.where("bob")).isEqualTo(new Ghosts.Where("ROUTE_29", 208, 80));
        a.leave("ann");
        brain.apply(a.changed()); // a gone mark
        assertThat(brain.onScreen("bob")).extracting(Ghosts.OnScreen::user).containsExactly("bob");
        assertThat(brain.where("ann")).isNull();
    }
}
