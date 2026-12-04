// JNI glue between dev.pppp.emulator.SameBoy and SameBoy's core (Core/gb.h). One Console per Game Boy, its address
// as the Java handle. Everything here runs on the console's own emulator thread (EmulatorHost), never concurrently.
#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "Core/gb.h"

#define WIDTH 160
#define HEIGHT 144
#define AUDIO_CAPACITY 8192 /* mono samples between two drains (one frame is ~369 at 22050 Hz) */
#define TICKS_PER_FRAME 140448 /* 70224 cycles of the 4 MHz clock, in GB_run's 8 MHz ticks */

typedef struct Console {
    GB_gameboy_t *gb;
    uint32_t pixels[256 * 224]; /* SameBoy draws here line by line; sized for an SGB border (off: 160x144 used) */
    uint32_t frame[WIDTH * HEIGHT]; /* the last whole picture, copied at vblank: what pixels() hands out */
    bool rendering;
    int16_t audio[AUDIO_CAPACITY];
    int audioCount;
    bool vblank;
    struct Console *peer; /* the other end of the link cable, or NULL */
    bool bitOut;          /* the bit this console put on the cable */
    long long ticks;      /* 8 MHz ticks run, for lockstep */
    long long linkedAt;   /* ticks when the cable went in */
    long long bits;       /* link cable bits this console clocked, for diagnostics */
    int sampleRate;
    uint32_t *paper;      /* Game Boy Printer output not yet taken: rows of 160 pixels, margins as white rows */
    int paperRows;
    bool printing;        /* a print command came and the printer has not finished it yet */
    long long transfers;  /* serial transfers the game started (SC written with bit 7) while the printer is in */
    /* Network cable ("Network cable" below): bytes to and from a peer on another worker. */
    bool network;
    struct Msg { uint8_t type, byte; long long t0; } inbox[1024], outbox[1024];
    int inHead, inCount, outCount;
    struct Serial { long long t; uint8_t sc, sb; } hist[64];
    int histHead, histCount;
    bool starting, stalled, follows, inFrame;
    int bitsIn;
    uint8_t reply;
    long long peerTime, timeSent, frameStart;
} Console;

static Console *of(jlong handle) { return (Console *) (intptr_t) handle; }

/* SameBoy's debugger reads commands from stdin (every GB_run polls it): never, a server's stdin is not a console.
 * Under surefire it is the test JVM's command pipe, which consoles stole bytes from and then blocked on. */
static char *noInput(GB_gameboy_t *gb) { return NULL; }

static uint32_t rgb(GB_gameboy_t *gb, uint8_t r, uint8_t g, uint8_t b) { return (uint32_t) r << 16 | g << 8 | b; }

// A linked console may run past its vblank while its peer catches up, so the live buffer can be half a frame: only
// a picture finished with rendering on is kept.
static void onVblank(GB_gameboy_t *gb, GB_vblank_type_t type) {
    Console *c = GB_get_user_data(gb);
    c->vblank = true;
    if (c->rendering) memcpy(c->frame, c->pixels, sizeof c->frame);
}

static void onSample(GB_gameboy_t *gb, GB_sample_t *s) {
    Console *c = GB_get_user_data(gb);
    if (c->audioCount < AUDIO_CAPACITY) c->audio[c->audioCount++] = (int16_t) ((s->left + s->right) / 2);
}

// The link cable, as SameBoy's own frontends wire two consoles: a console starting a bit puts it on the cable; at
// the bit's end it takes the peer's bit and hands over its own.
static void bitStart(GB_gameboy_t *gb, bool bit) { ((Console *) GB_get_user_data(gb))->bitOut = bit; }

static bool bitEnd(GB_gameboy_t *gb) {
    Console *c = GB_get_user_data(gb);
    c->bits++;
    if (!c->peer) return true; /* no cable: the line idles high */
    bool in = GB_serial_get_data_bit(c->peer->gb);
    GB_serial_set_data_bit(c->peer->gb, c->bitOut);
    return in;
}

// The Game Boy Printer, SameBoy's own, plugged in whenever no link cable is: each print command's image (with its
// margins as white rows) is appended to the console's paper until pixels are taken (paper()).
static void printed(GB_gameboy_t *gb, uint32_t *image, uint8_t height, uint8_t top, uint8_t bottom, uint8_t exposure) {
    Console *c = GB_get_user_data(gb);
    int rows = top + height + bottom;
    if (!rows || c->paperRows + rows > 160 * 16) return; /* ~a long receipt at most; anything past is dropped */
    uint32_t *more = realloc(c->paper, sizeof(uint32_t) * WIDTH * (c->paperRows + rows));
    if (!more) return;
    c->paper = more;
    uint32_t *at = more + WIDTH * c->paperRows;
    for (int i = 0; i < WIDTH * rows; i++) at[i] = 0xFFFFFF;
    memcpy(at + WIDTH * top, image, sizeof(uint32_t) * WIDTH * height);
    c->paperRows += rows;
    c->printing = true;
}

static void printDone(GB_gameboy_t *gb) { ((Console *) GB_get_user_data(gb))->printing = false; }

// A job's next print command comes only after its data, sent byte by byte for seconds: a transfer started means
// the game is still talking to the printer.
static bool onWrite(GB_gameboy_t *gb, uint16_t addr, uint8_t data) {
    if (addr == 0xFF02 && (data & 0x80)) ((Console *) GB_get_user_data(gb))->transfers++;
    return true;
}

static void printerIn(Console *c) {
    c->printing = false;
    GB_connect_printer(c->gb, printed, printDone);
    GB_set_write_memory_callback(c->gb, onWrite);
}

static void cableIn(Console *c) {
    GB_set_write_memory_callback(c->gb, NULL);
    GB_disconnect_serial(c->gb);
    GB_set_serial_transfer_bit_start_callback(c->gb, bitStart);
    GB_set_serial_transfer_bit_end_callback(c->gb, bitEnd);
}

/*
 * Network cable: the link cable between consoles on two workers, as BGB's link protocol does it. Only bytes cross,
 * as messages {type, byte, t0} with t0 the sender's ticks since the plug:
 * 1. A console starting a transfer (SC with bit 7 and its own clock) sends TRANSFER{its SB} and stalls until the REPLY;
 *    its 8 bit ends read the reply's bits.
 * 2. The receiver answers from what its end showed at t0 (SB while listening, 0xFF while sending itself, 0x00 off)
 *    and, if it listened then and still does untouched, takes the byte. It handles a TRANSFER once its time reaches t0.
 * 3. A console that got a TRANSFER (the listener) never runs past the sender's last known time (TIME messages).
 * Both sending at once: both stall, neither follows, both get their reply. Messages go to an outbox Java sends on.
 */
#define MSG_TRANSFER 1
#define MSG_REPLY 2
#define MSG_TIME 3
#define TIME_EVERY 4096 /* ticks between two TIME messages from a running console (half a serial byte) */

static long long nowOf(Console *c) { return c->ticks - c->linkedAt; }

static void remember(Console *c, uint8_t sc, uint8_t sb) {
    int i = (c->histHead + c->histCount) % 64;
    if (c->histCount == 64) c->histHead = (c->histHead + 1) % 64; else c->histCount++;
    c->hist[i] = (struct Serial) {nowOf(c), sc, sb};
}

/** SC and SB at time t: the newest change at or before it. */
static struct Serial serialAt(Console *c, long long t) {
    struct Serial s = c->hist[c->histHead];
    for (int k = 0; k < c->histCount; k++) {
        struct Serial h = c->hist[(c->histHead + k) % 64];
        if (h.t <= t) s = h;
    }
    return s;
}

static void send(Console *c, uint8_t type, uint8_t byte) {
    long long t = nowOf(c);
    c->timeSent = t;
    if (type == MSG_TIME && c->outCount && c->outbox[c->outCount - 1].type == MSG_TIME) {
        c->outbox[c->outCount - 1].t0 = t;
        return;
    }
    if (c->outCount == 1024) return; /* Java takes the outbox after every run: cannot fill */
    c->outbox[c->outCount++] = (struct Msg) {type, byte, t};
}

static bool cableWrite(GB_gameboy_t *gb, uint16_t addr, uint8_t data) {
    Console *c = GB_get_user_data(gb);
    if (addr == 0xFF02) {
        if ((data & 0x81) == 0x81) c->starting = true;
        remember(c, data & 0x83, GB_safe_read_memory(gb, 0xFF01));
    } else if (addr == 0xFF01) {
        remember(c, GB_safe_read_memory(gb, 0xFF02) & 0x83, data);
    }
    return true;
}

/* Rule 1: the sender freezes from its first bit until the REPLY. */
static void cableBitStart(GB_gameboy_t *gb, bool bit) {
    Console *c = GB_get_user_data(gb);
    if (!c->starting) return;
    c->starting = false;
    c->follows = false;
    c->bitsIn = 0;
    c->stalled = true;
    c->bits += 8;
    send(c, MSG_TRANSFER, GB_safe_read_memory(gb, 0xFF01));
}

static bool cableBitEnd(GB_gameboy_t *gb) {
    Console *c = GB_get_user_data(gb);
    if (c->bitsIn >= 8) return true;
    bool bit = c->reply >> (7 - c->bitsIn) & 1;
    if (++c->bitsIn == 8) remember(c, GB_safe_read_memory(gb, 0xFF02) & 0x83, GB_safe_read_memory(gb, 0xFF01));
    return bit;
}

/* Rule 2: a TRANSFER is answered from the receiver's state at t0. False: wait (the receiver is not at t0 yet). */
static bool handle(Console *c, struct Msg *m) {
    if (m->t0 > c->peerTime) c->peerTime = m->t0;
    if (m->type == MSG_REPLY) {
        c->reply = m->byte;
        c->stalled = false;
    } else if (m->type == MSG_TRANSFER) {
        if (!c->stalled) c->follows = true; /* both sent at once: the stalled one does not listen */
        if (!c->stalled && nowOf(c) < m->t0) return false;
        long long t = m->t0 < nowOf(c) ? m->t0 : nowOf(c);
        struct Serial then = serialAt(c, t), last = c->hist[(c->histHead + c->histCount - 1) % 64];
        uint8_t sc = GB_safe_read_memory(c->gb, 0xFF02) & 0x83;
        bool listened = (then.sc & 0x81) == 0x80, listening = (sc & 0x81) == 0x80;
        uint8_t answer = !(then.sc & 0x80) ? 0x00 : (then.sc & 1) ? 0xFF : then.sb;
        if (listened && listening && last.t <= m->t0) {
            for (int i = 0; i < 8; i++) GB_serial_set_data_bit(c->gb, m->byte >> (7 - i) & 1);
            remember(c, GB_safe_read_memory(c->gb, 0xFF02) & 0x83, m->byte);
            c->bits += 8;
        }
        send(c, MSG_REPLY, answer);
    }
    return true;
}

static void deliver(Console *c) {
    while (c->inCount && handle(c, &c->inbox[c->inHead])) {
        c->inHead = (c->inHead + 1) % 1024;
        c->inCount--;
    }
}

/** The peer is gone (or the cable pulled): a stalled transfer reads 0xFF, as with nothing plugged in; the printer goes back. */
static void cableOut(Console *c) {
    if (c->stalled) {
        c->reply = 0xFF;
        c->stalled = false;
    }
    c->network = c->follows = c->inFrame = false;
    printerIn(c);
}

JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_cablePlug(JNIEnv *env, jclass cls, jlong h) {
    Console *c = of(h);
    GB_disconnect_serial(c->gb);
    GB_set_write_memory_callback(c->gb, cableWrite);
    GB_set_serial_transfer_bit_start_callback(c->gb, cableBitStart);
    GB_set_serial_transfer_bit_end_callback(c->gb, cableBitEnd);
    c->network = true;
    c->linkedAt = c->ticks;
    c->inHead = c->inCount = c->outCount = c->histHead = c->histCount = 0;
    c->starting = c->stalled = c->follows = c->inFrame = false;
    c->bitsIn = 8;
    c->reply = 0xFF;
    c->peerTime = c->timeSent = 0;
    remember(c, GB_safe_read_memory(c->gb, 0xFF02) & 0x83, GB_safe_read_memory(c->gb, 0xFF01));
}

/** Messages from the peer, 10 bytes each: type, byte, t0 (big-endian). A TIME replaces a TIME at the inbox's tail. */
JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_cablePut(JNIEnv *env, jclass cls, jlong h, jbyteArray messages) {
    Console *c = of(h);
    if (!c->network) return;
    jsize n = (*env)->GetArrayLength(env, messages);
    jbyte *b = (*env)->GetByteArrayElements(env, messages, NULL);
    for (jsize i = 0; i + 10 <= n; i += 10) {
        long long t0 = 0;
        for (int k = 0; k < 8; k++) t0 = t0 << 8 | (uint8_t) b[i + 2 + k];
        struct Msg m = {(uint8_t) b[i], (uint8_t) b[i + 1], t0};
        struct Msg *tail = c->inCount ? &c->inbox[(c->inHead + c->inCount - 1) % 1024] : NULL;
        if (m.type == MSG_TIME && tail && tail->type == MSG_TIME) tail->t0 = t0;
        else if (c->inCount < 1024) c->inbox[(c->inHead + c->inCount++) % 1024] = m;
    }
    (*env)->ReleaseByteArrayElements(env, messages, b, JNI_ABORT);
    deliver(c);
}

/* Rule 3. Runs the frame on until vblank or a frame of ticks (true), or until blocked (false): stalled for a REPLY, or
   listening and at the sender's last known time. Called again, it carries on with the same frame. */
JNIEXPORT jboolean JNICALL Java_dev_pppp_emulator_SameBoy_cableRunFrame(JNIEnv *env, jclass cls, jlong h) {
    Console *c = of(h);
    if (!c->inFrame) {
        c->vblank = false;
        c->frameStart = c->ticks;
        c->inFrame = true;
    }
    while (!c->vblank && c->ticks - c->frameStart < TICKS_PER_FRAME) {
        if (c->stalled || (c->follows && nowOf(c) >= c->peerTime)) return false;
        c->ticks += GB_run(c->gb);
        if (c->inCount) deliver(c);
        if (nowOf(c) - c->timeSent >= TIME_EVERY) send(c, MSG_TIME, 0);
    }
    c->inFrame = false;
    return true;
}

/** The messages to send since the last call, or null. */
JNIEXPORT jbyteArray JNICALL Java_dev_pppp_emulator_SameBoy_cableTake(JNIEnv *env, jclass cls, jlong h) {
    Console *c = of(h);
    if (!c->outCount) return NULL;
    jbyteArray out = (*env)->NewByteArray(env, c->outCount * 10);
    jbyte buf[10];
    for (int i = 0; i < c->outCount; i++) {
        struct Msg m = c->outbox[i];
        buf[0] = (jbyte) m.type;
        buf[1] = (jbyte) m.byte;
        for (int k = 0; k < 8; k++) buf[2 + k] = (jbyte) (m.t0 >> (56 - 8 * k));
        (*env)->SetByteArrayRegion(env, out, i * 10, 10, buf);
    }
    c->outCount = 0;
    return out;
}

JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_cableCut(JNIEnv *env, jclass cls, jlong h) {
    cableOut(of(h));
}

JNIEXPORT jlong JNICALL Java_dev_pppp_emulator_SameBoy_create(JNIEnv *env, jclass cls, jbyteArray bootRom, jbyteArray rom,
                                                             jbyteArray battery, jint sampleRate) {
    Console *c = calloc(1, sizeof(Console));
    if (!c) return 0;
    c->rendering = true;
    c->gb = GB_init(GB_alloc(), GB_MODEL_CGB_E);
    GB_set_user_data(c->gb, c);
    GB_set_input_callback(c->gb, noInput);
    GB_set_async_input_callback(c->gb, NULL);
    jsize n = (*env)->GetArrayLength(env, bootRom);
    jbyte *b = (*env)->GetByteArrayElements(env, bootRom, NULL);
    GB_load_boot_rom_from_buffer(c->gb, (const unsigned char *) b, n);
    (*env)->ReleaseByteArrayElements(env, bootRom, b, JNI_ABORT);
    n = (*env)->GetArrayLength(env, rom);
    b = (*env)->GetByteArrayElements(env, rom, NULL);
    GB_load_rom_from_buffer(c->gb, (const uint8_t *) b, n);
    (*env)->ReleaseByteArrayElements(env, rom, b, JNI_ABORT);
    if (battery) {
        n = (*env)->GetArrayLength(env, battery);
        b = (*env)->GetByteArrayElements(env, battery, NULL);
        GB_load_battery_from_buffer(c->gb, (const uint8_t *) b, n);
        (*env)->ReleaseByteArrayElements(env, battery, b, JNI_ABORT);
    }
    GB_set_rgb_encode_callback(c->gb, rgb);
    GB_set_pixels_output(c->gb, c->pixels);
    GB_set_border_mode(c->gb, GB_BORDER_NEVER);
    GB_set_color_correction_mode(c->gb, GB_COLOR_CORRECTION_DISABLED);
    GB_set_vblank_callback(c->gb, onVblank);
    c->sampleRate = sampleRate;
    GB_set_sample_rate(c->gb, sampleRate);
    GB_apu_set_sample_callback(c->gb, onSample);
    printerIn(c);
    GB_set_rtc_mode(c->gb, GB_RTC_MODE_SYNC_TO_HOST);
    GB_set_turbo_mode(c->gb, true, true); /* no pacing of its own: EmulatorHost paces */
    GB_set_emulate_joypad_bouncing(c->gb, false); /* a tap is one press, as the game expects from a clean pad */
    return (jlong) (intptr_t) c;
}

JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_destroy(JNIEnv *env, jclass cls, jlong h) {
    Console *c = of(h);
    if (c->peer) c->peer->peer = NULL;
    GB_free(c->gb);
    free(c->gb);
    free(c->paper);
    free(c);
}

/** Runs until the next vblank (one frame). */
JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_runFrame(JNIEnv *env, jclass cls, jlong h) {
    Console *c = of(h);
    c->vblank = false;
    long long start = c->ticks;
    // A frame ends at vblank; with the LCD off there is none, so stop after a frame's worth of ticks.
    while (!c->vblank && c->ticks - start < TICKS_PER_FRAME) c->ticks += GB_run(c->gb);
}

/*
 * Two real Game Boys never tick at exactly the same rate (their crystals differ by a few hundred ppm), so their frames
 * slide past each other. The Gen 2 link handshake (pret's WaitForLinkedFriend) counts on that: each side listens
 * (external clock) for a few microseconds per frame, then sends (internal clock), and they connect once one side's
 * send lands in the other's listening window. Two emulated consoles in perfect lockstep keep the same phase forever
 * and may never connect. So b runs DRIFT_PPM slower than a: about 140 ticks per frame, shorter than the window, so
 * the phase walks through it instead of jumping over it (worst case a full turn, ~17 s at 1000 ppm).
 */
#define DRIFT_PPM 1000

/** Runs a linked pair in lockstep (whoever is behind runs next, b a little slower) until both have reached a vblank. */
JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_runLinkedFrame(JNIEnv *env, jclass cls, jlong ha, jlong hb) {
    Console *a = of(ha), *b = of(hb);
    a->vblank = b->vblank = false;
    long long startA = a->ticks, startB = b->ticks;
    while (!(a->vblank || a->ticks - startA >= TICKS_PER_FRAME) || !(b->vblank || b->ticks - startB >= TICKS_PER_FRAME)) {
        if ((a->ticks - a->linkedAt) * 1000000 <= (b->ticks - b->linkedAt) * (1000000 + DRIFT_PPM)) a->ticks += GB_run(a->gb);
        else b->ticks += GB_run(b->gb);
    }
}

JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_link(JNIEnv *env, jclass cls, jlong ha, jlong hb) {
    Console *a = of(ha), *b = of(hb);
    cableIn(a);
    cableIn(b);
    a->peer = b;
    b->peer = a;
    a->linkedAt = a->ticks; /* lockstep starts level, counted from now */
    b->linkedAt = b->ticks;
}

JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_unlink(JNIEnv *env, jclass cls, jlong h) {
    Console *c = of(h);
    if (c->peer) {
        c->peer->peer = NULL;
        printerIn(c->peer);
    }
    c->peer = NULL;
    if (c->network) cableOut(c);
    else printerIn(c);
}

/** True while the printer is still printing what it was last sent (a job can be several print commands). */
JNIEXPORT jboolean JNICALL Java_dev_pppp_emulator_SameBoy_printing(JNIEnv *env, jclass cls, jlong h) {
    return of(h)->printing;
}

/** Serial transfers the game has started while the printer was plugged in. */
JNIEXPORT jlong JNICALL Java_dev_pppp_emulator_SameBoy_transfers(JNIEnv *env, jclass cls, jlong h) {
    return of(h)->transfers;
}

/** The printer's paper since the last call (160 pixels a row, 0xRRGGBB), emptied; null when nothing printed. */
JNIEXPORT jintArray JNICALL Java_dev_pppp_emulator_SameBoy_paper(JNIEnv *env, jclass cls, jlong h) {
    Console *c = of(h);
    if (!c->paperRows) return NULL;
    jintArray out = (*env)->NewIntArray(env, WIDTH * c->paperRows);
    if (out) (*env)->SetIntArrayRegion(env, out, 0, WIDTH * c->paperRows, (const jint *) c->paper);
    free(c->paper);
    c->paper = NULL;
    c->paperRows = 0;
    return out;
}

/** Off: the PPU still runs, but draws no pixels (a frame nobody will see). */
JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_render(JNIEnv *env, jclass cls, jlong h, jboolean on) {
    of(h)->rendering = on;
    GB_set_rendering_disabled(of(h)->gb, !on);
}

/** Off: the APU still runs, but makes no samples. */
JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_sound(JNIEnv *env, jclass cls, jlong h, jboolean on) {
    Console *c = of(h);
    GB_set_sample_rate(c->gb, on ? c->sampleRate : 0);
    if (!on) c->audioCount = 0;
}

/** Link cable bits this console has clocked since it was created (a plain read: a diagnostic, not synchronised). */
JNIEXPORT jlong JNICALL Java_dev_pppp_emulator_SameBoy_serialBits(JNIEnv *env, jclass cls, jlong h) {
    return of(h)->bits;
}

JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_pixels(JNIEnv *env, jclass cls, jlong h, jintArray out) {
    (*env)->SetIntArrayRegion(env, out, 0, WIDTH * HEIGHT, (const jint *) of(h)->frame);
}

/** Copies the samples since the last call into out (mono); returns how many. */
JNIEXPORT jint JNICALL Java_dev_pppp_emulator_SameBoy_drainAudio(JNIEnv *env, jclass cls, jlong h, jshortArray out) {
    Console *c = of(h);
    int n = c->audioCount;
    jsize cap = (*env)->GetArrayLength(env, out);
    if (n > cap) n = cap;
    (*env)->SetShortArrayRegion(env, out, 0, n, c->audio);
    c->audioCount = 0;
    return n;
}

JNIEXPORT jint JNICALL Java_dev_pppp_emulator_SameBoy_read(JNIEnv *env, jclass cls, jlong h, jint address) {
    return GB_safe_read_memory(of(h)->gb, (uint16_t) address); /* no side effects, unlike the CPU's read */
}

JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_write(JNIEnv *env, jclass cls, jlong h, jint address, jint value) {
    GB_write_memory(of(h)->gb, (uint16_t) address, (uint8_t) value);
}

/** keys: bit i set = SameBoy's GB_key_t i held (right, left, up, down, A, B, select, start). */
JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_keys(JNIEnv *env, jclass cls, jlong h, jint keys) {
    for (int k = 0; k < 8; k++) GB_set_key_state(of(h)->gb, (GB_key_t) k, (keys >> k) & 1);
}

JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_patchRom(JNIEnv *env, jclass cls, jlong h, jint offset, jint value) {
    size_t size;
    uint16_t bank;
    uint8_t *rom = GB_get_direct_access(of(h)->gb, GB_DIRECT_ACCESS_ROM, &size, &bank);
    if (offset >= 0 && (size_t) offset < size) rom[offset] = (uint8_t) value;
}

JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_reset(JNIEnv *env, jclass cls, jlong h) {
    GB_reset(of(h)->gb);
}

JNIEXPORT jbyteArray JNICALL Java_dev_pppp_emulator_SameBoy_battery(JNIEnv *env, jclass cls, jlong h) {
    GB_gameboy_t *gb = of(h)->gb;
    int size = GB_save_battery_size(gb);
    if (size <= 0) return NULL;
    uint8_t *buf = malloc(size);
    GB_save_battery_to_buffer(gb, buf, size);
    jbyteArray out = (*env)->NewByteArray(env, size);
    (*env)->SetByteArrayRegion(env, out, 0, size, (const jbyte *) buf);
    free(buf);
    return out;
}

/** The cartridge RAM alone (no RTC): what the game saved. NULL when the cartridge has none. */
JNIEXPORT jbyteArray JNICALL Java_dev_pppp_emulator_SameBoy_cartRam(JNIEnv *env, jclass cls, jlong h) {
    size_t size = 0;
    void *ram = GB_get_direct_access(of(h)->gb, GB_DIRECT_ACCESS_CART_RAM, &size, NULL);
    if (!ram || size == 0) return NULL;
    jbyteArray out = (*env)->NewByteArray(env, (jsize) size);
    (*env)->SetByteArrayRegion(env, out, 0, (jsize) size, (const jbyte *) ram);
    return out;
}

JNIEXPORT jbyteArray JNICALL Java_dev_pppp_emulator_SameBoy_saveState(JNIEnv *env, jclass cls, jlong h) {
    GB_gameboy_t *gb = of(h)->gb;
    size_t size = GB_get_save_state_size(gb);
    uint8_t *buf = malloc(size);
    GB_save_state_to_buffer(gb, buf);
    jbyteArray out = (*env)->NewByteArray(env, (jsize) size);
    (*env)->SetByteArrayRegion(env, out, 0, (jsize) size, (const jbyte *) buf);
    free(buf);
    return out;
}

/** 0 when loaded (SameBoy's own format or BESS, e.g. Coffee GB's), an error code otherwise. */
JNIEXPORT jint JNICALL Java_dev_pppp_emulator_SameBoy_loadState(JNIEnv *env, jclass cls, jlong h, jbyteArray state) {
    jsize n = (*env)->GetArrayLength(env, state);
    jbyte *b = (*env)->GetByteArrayElements(env, state, NULL);
    int r = GB_load_state_from_buffer(of(h)->gb, (const uint8_t *) b, n);
    (*env)->ReleaseByteArrayElements(env, state, b, JNI_ABORT);
    return r;
}
