package dev.pppp.emulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EmulatorHostTest {
    @TempDir Path dir;
    final EmulatorHost host = new EmulatorHost();

    @AfterEach
    void off() {
        host.shutdown();
    }

    @Test
    void powerTransitions() throws Exception {
        assertThatThrownBy(host::powerOn).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> host.press(Button.A, 1, 1)).isInstanceOf(IllegalStateException.class);
        host.flushBattery(); // no-op when off

        host.insert("test", TestRom.write(dir), dir.resolve("test.sav"));
        host.powerOn();
        assertThat(host.status()).isEqualTo(new EmulatorHost.Status(EmulatorHost.Power.ON, "test", false, 1.0));
        assertThatThrownBy(host::powerOn).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(host::eject).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> host.insert("x", dir.resolve("test.gb"), null)).isInstanceOf(IllegalStateException.class);

        host.powerOff();
        assertThat(host.status().power()).isEqualTo(EmulatorHost.Power.OFF);
        assertThatThrownBy(host::powerOff).isInstanceOf(IllegalStateException.class);
        host.eject();
        assertThat(host.status().cartridgeId()).isNull();
    }

    /** Frame listeners may read memory (the ghosts do); a power off waiting for the emulator thread must not deadlock. */
    @Test
    void powerOffWhileAFrameListenerReadsMemory() throws Exception {
        host.insert("test", TestRom.write(dir), dir.resolve("test.sav"));
        var inListener = new java.util.concurrent.CountDownLatch(1);
        var once = new java.util.concurrent.atomic.AtomicBoolean();
        host.onFrame(pixels -> {
            if (!once.compareAndSet(false, true)) return;
            inListener.countDown();
            try {
                Thread.sleep(300); // the power off takes the console's lock meanwhile
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            host.readByte(0xC001);
        });
        host.powerOn();
        assertThat(inListener.await(5, TimeUnit.SECONDS)).isTrue();
        var off = new Thread(host::powerOff);
        off.start();
        off.join(5_000);
        assertThat(off.isAlive()).as("powerOff deadlocked").isFalse();
        assertThat(host.status().power()).isEqualTo(EmulatorHost.Power.OFF);
    }

    /**
     * The server died after the game saved again (the .sav is newer than the parked state): resuming that state would
     * bring back its older save RAM and write it over the .sav, so the newer save wins and the state is not loaded.
     */
    @Test
    void aStateOlderThanTheBatterySaveIsNotResumed() throws Exception {
        Path sav = dir.resolve("test.sav");
        host.insert("test", TestRom.write(dir), sav);
        host.powerOn();
        host.setSpeed(4.0);
        host.press(Button.WAIT, 30, 0);
        host.press(Button.A, 6, 6);
        byte[] parked = host.saveState();
        host.flushBattery();
        assertThat(host.loadStateIfCurrent(parked)).as("the same save RAM: resumed").isTrue();

        host.press(Button.A, 6, 6); // the game saves again (the counter in cartridge RAM)
        int saved = host.readByte(0xA000);
        host.powerOff(); // the newer .sav on disk; the parked state is older (a crash never parked again)

        host.powerOn();
        assertThat(host.loadStateIfCurrent(parked)).isFalse();
        host.press(Button.WAIT, 30, 0);
        assertThat(host.readByte(0xA000)).as("still the newer save").isEqualTo(saved);
        host.powerOff();
        assertThat(Files.readAllBytes(sav)[0] & 0xFF).isEqualTo(saved);
    }

    @Test
    void pressSaveStateAndBattery() throws Exception {
        Path sav = dir.resolve("test.sav");
        host.insert("test", TestRom.write(dir), sav);
        host.powerOn();
        host.setSpeed(4.0);
        host.press(Button.WAIT, 30, 0); // past the boot ROM

        int before = host.readByte(0xC001);
        host.press(Button.A, 6, 6);
        assertThat(host.readByte(0xC001)).isEqualTo((before + 1) & 0xFF);
        host.press(Button.WAIT, 2, 2); // presses nothing
        assertThat(host.readByte(0xC001)).isEqualTo((before + 1) & 0xFF);

        byte[] state = host.saveState();
        host.press(Button.A, 6, 6);
        assertThat(host.readByte(0xC001)).isEqualTo((before + 2) & 0xFF);
        host.loadState(state);
        assertThat(host.readByte(0xC001)).isEqualTo((before + 1) & 0xFF);

        host.press(Button.A, 6, 6);
        int counter = host.readByte(0xA000);
        host.powerOff();
        assertThat(Files.readAllBytes(sav)[0] & 0xFF).isEqualTo(counter);

        host.powerOn(); // battery loaded on power-on
        host.press(Button.WAIT, 30, 0); // past the boot ROM: let the ROM enable cartridge RAM
        assertThat(host.readByte(0xA000)).isEqualTo(counter);
    }

    @Test
    void readsWramBankOneOrNothing() throws Exception {
        host.insert("bank2", TestRom.write(dir, "bank2.gbc", TestRom.wramBanks(2), true), dir.resolve("bank2.sav"));
        host.powerOn();
        host.press(Button.WAIT, 30, 0); // past the boot ROM
        assertThat(host.readBytes(0xD000, 1)).isNull(); // bank 2 is switched in
        assertThat(host.readBytes(0xCFFF, 2)).isNull(); // any range touching D000-DFFF
        assertThat(host.readBytes(0xC000, 1)).isNotNull(); // bank 0 is fixed
        host.powerOff();
        host.eject();

        // SVBK reads FF with bank 7 in, as it does in DMG mode: still not bank 1 (Crystal's menus live there).
        host.insert("bank7", TestRom.write(dir, "bank7.gbc", TestRom.wramBanks(7), true), dir.resolve("bank7.sav"));
        host.powerOn();
        host.press(Button.WAIT, 30, 0); // past the boot ROM
        assertThat(host.readBytes(0xD000, 1)).isNull();
        host.powerOff();
        host.eject();

        host.insert("bank0", TestRom.write(dir, "bank0.gbc", TestRom.wramBanks(0), true), dir.resolve("bank0.sav"));
        host.powerOn();
        host.press(Button.WAIT, 30, 0); // past the boot ROM
        assertThat(host.readBytes(0xD000, 1)).containsExactly(0x11); // SVBK 0 selects bank 1
    }

    @Test
    void aHeldButtonStaysDownUntilReleasedAndAQuickTapStillCounts() throws Exception {
        host.insert("test", TestRom.write(dir), dir.resolve("test.sav"));
        host.powerOn();
        host.setSpeed(4.0);
        host.press(Button.WAIT, 30, 0); // past the boot ROM
        int before = host.readByte(0xC001);

        host.hold(Button.A, true);
        host.press(Button.WAIT, 20, 0);
        assertThat(host.readByte(0xC000)).isEqualTo(1); // still held after 20 frames
        assertThat(host.readByte(0xC001)).isEqualTo((before + 1) & 0xFF); // one press, not a stutter of them
        host.hold(Button.A, false);
        host.press(Button.WAIT, 6, 0);
        assertThat(host.readByte(0xC000)).isZero();

        host.hold(Button.A, true); // down and up before any frame ran
        host.hold(Button.A, false);
        host.press(Button.WAIT, 8, 0);
        assertThat(host.readByte(0xC001)).isEqualTo((before + 2) & 0xFF);

        host.hold(Button.A, true);
        host.releaseAll();
        host.press(Button.WAIT, 8, 0);
        assertThat(host.readByte(0xC000)).isZero();
    }

    @Test
    void measuresHowFastItReallyRuns() throws Exception {
        host.insert("test", TestRom.write(dir), dir.resolve("test.sav"));
        host.powerOn();
        Thread.sleep(2200);
        assertThat(host.measuredSpeed()).isBetween(0.85, 1.15);
        host.setSpeed(4);
        Thread.sleep(2200);
        assertThat(host.measuredSpeed()).isBetween(3.4, 4.6);
        host.pause();
        assertThat(host.measuredSpeed()).isZero();
    }

    @Test
    void producesFramesUnlessPaused() throws Exception {
        var frames = new ArrayBlockingQueue<int[]>(100);
        host.onFrame(frames::offer);
        host.insert("test", TestRom.write(dir), dir.resolve("test.sav"));
        host.powerOn();
        int[] px = frames.poll(2, TimeUnit.SECONDS);
        assertThat(px).hasSize(160 * 144);

        host.pause();
        Thread.sleep(100); // let an in-flight frame land
        frames.clear();
        assertThat(frames.poll(200, TimeUnit.MILLISECONDS)).isNull();
        host.resume();
        assertThat(frames.poll(2, TimeUnit.SECONDS)).isNotNull();
    }

    @Test
    void playsAboutOneSecondOfAudioPerSecondAtNormalSpeedOnly() throws Exception {
        var samples = new java.util.concurrent.atomic.AtomicInteger();
        var peak = new java.util.concurrent.atomic.AtomicInteger();
        host.onAudio(chunk -> {
            samples.addAndGet(chunk.length);
            for (short s : chunk) peak.accumulateAndGet(Math.abs(s), Math::max);
        });
        host.insert("test", TestRom.write(dir), dir.resolve("test.sav"));
        host.powerOn();
        Thread.sleep(300); // past start-up jitter
        samples.set(0);
        long t0 = System.nanoTime();
        Thread.sleep(1000);
        double perSecond = samples.get() * 1e9 / (System.nanoTime() - t0);
        assertThat(perSecond).isBetween(host.audioSampleRate() * 0.8, host.audioSampleRate() * 1.2); // wall-clock: loose on a busy machine
        assertThat(peak.get()).as("the ROM's square wave is audible").isGreaterThan(1000);

        host.setSpeed(2.0);
        Thread.sleep(100);
        samples.set(0);
        Thread.sleep(300);
        assertThat(samples.get()).isZero();
    }
}
