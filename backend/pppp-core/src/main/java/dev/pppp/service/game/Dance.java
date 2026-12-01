package dev.pppp.service.game;

import dev.pppp.config.Feature;
import dev.pppp.config.PpppProperties;

import dev.pppp.emulator.Bus;
import dev.pppp.service.PlayerConsoles;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * /dance: the player's trainer spins in place in their own game (Gold, Silver, Crystal), turning down, left, up, right
 * a few rounds and back to where they looked, by writing the facing into wPlayerDirection. The standing player's
 * sprite follows it every frame, and other Pibs see the spin too (Ghosts read the same byte). Only while they stand
 * free in the overworld (PokecenterDig.busy); it stops the moment they are not.
 */
@Service
public class Dance {
    /** wPlayerDirection (pokegold.sym / pokecrystal11.sym): the facing in bits 2-3, OW_DOWN, OW_UP, OW_LEFT, OW_RIGHT. */
    static final int GOLD_SILVER_DIRECTION = 0xD205, CRYSTAL_DIRECTION = 0xD4DE, FACING_BITS = 0b1100;
    /** Down, left, up, right: a turn to the left each step (the facing values: down 0, up 1, left 2, right 3). */
    static final int[] SPIN = {0, 2, 1, 3};
    static final int ROUNDS = 3, STEP_MS = 140;
    private static final Logger log = LoggerFactory.getLogger(Dance.class);

    private final PlayerConsoles consoles;
    private final PokecenterDig dig;
    private final Set<String> dancing = ConcurrentHashMap.newKeySet();

    private final PpppProperties.Features features;

    public Dance(PlayerConsoles consoles, PokecenterDig dig, PpppProperties props) {
        this.features = props.features();
        this.consoles = consoles;
        this.dig = dig;
    }

    /** IllegalStateException (409) when their Game Boy is off, the game has no dance, or they are not free to. */
    public void dance(String userId) {
        features.require(Feature.DANCE);
        if (!consoles.running().contains(userId)) throw new IllegalStateException("Your Game Boy is off");
        PokecenterDig.Game game = dig.game(userId);
        if (game == null) throw new IllegalStateException("Dancing needs Gold, Silver or Crystal");
        String why = consoles.withBus(userId, bus -> {
            String busy = PokecenterDig.busy(game, bus);
            return busy == null ? "" : busy;
        });
        if (why == null) throw new IllegalStateException("Your Game Boy is off");
        if (!why.isEmpty()) throw new IllegalStateException("Not now: you are " + why);
        if (!dancing.add(userId)) return; // already spinning
        Thread.ofVirtual().start(() -> {
            try {
                spin(userId, game);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                log.warn("{}'s dance stopped", userId, e);
            } finally {
                dancing.remove(userId);
            }
        });
    }

    private void spin(String userId, PokecenterDig.Game game) throws InterruptedException {
        Integer start = consoles.withBus(userId, bus -> facing(bus));
        if (start == null) return;
        for (int i = 0; i < ROUNDS * SPIN.length; i++) {
            if (!turn(userId, game, SPIN[i % SPIN.length])) return;
            Thread.sleep(STEP_MS);
        }
        turn(userId, game, start);
    }

    /** Faces the player that way if they are still free; false once they are not (or the console is gone). */
    private boolean turn(String userId, PokecenterDig.Game game, int facing) {
        return Boolean.TRUE.equals(consoles.withBus(userId, bus -> {
            if (PokecenterDig.busy(game, bus) != null) return false;
            face(bus, facing);
            return true;
        }));
    }

    static int facing(Bus bus) {
        return (bus.getByte(direction(bus)) & FACING_BITS) >> 2;
    }

    static void face(Bus bus, int facing) {
        int at = direction(bus);
        bus.setByte(at, (bus.getByte(at) & 0xFF & ~FACING_BITS) | facing << 2);
    }

    private static int direction(Bus bus) {
        return Boolean.TRUE.equals(PokecenterDig.crystal(bus)) ? CRYSTAL_DIRECTION : GOLD_SILVER_DIRECTION;
    }
}
