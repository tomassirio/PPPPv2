package dev.pppp.service.worker;

import dev.pppp.emulator.EmulatorHost;

/** One console as the brain sees it (from its worker): null fields when it is not in memory. */
public record ConsoleStatus(boolean awake, String linkedWith, Double speed, Double measuredSpeed,
                            EmulatorHost.Timing timing, long serialBits) {}
