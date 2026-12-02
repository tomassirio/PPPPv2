# Console workers: spreading the Game Boys over the Turing Pi

2026-12-01, link cable revised 2026-12-02 after the experiment below. Status: approved, planned in
`docs/superpowers/plans/2026-12-02-console-workers.md`.

## Why

One backend pod on turing-02 runs every console. Ten at once made it slow for everyone, and the 2026-11-30 SIGSEGV
took every running console down with it. SameBoy runs about 3x on a Pi core, so 4 cores hold about 10 consoles at 1x
before PNG encoding, hooks and GC take their share; a player on Fast takes about 4 slots. All 5 nodes can hold a worker.

## Goal

- Consoles run on **worker** pods, one per node, each with its own cap. A **brain** pod keeps the web side.
- A worker crashing takes only its own players down. A brain restart no longer stops anyone's game.
- Frontend, nginx, Redis keys, save files and the browser protocols do not change.
- `pppp.role=all` (the default) is today's single process: local runs and tests keep working unchanged.

## Not in this

- The SIGSEGV's cause. Workers shrink its blast radius; finding it is its own job.
- Autoscaling, moving consoles to balance load while they play.

## Why the cut is above `EmulatorHost`

About 20 services drive consoles through `withBus` / `afterFrame`: ~130 single-byte `getByte`/`setByte` calls and
per-frame hooks (patient receptionist, AAAA's battle hook, the helicopter, replays, ghosts). Over a network each would
be a round trip at 60-240 frames a second. So a worker runs the emulator **and** every service that touches its memory;
the brain only ever makes coarse calls.

## Roles

`pppp.role`: `all` | `brain` | `worker`. Same jar, same image.

**Worker** (StatefulSet `ppppv2-worker`, 5 replicas, required pod anti-affinity by hostname, cpu limit 4):
- `PlayerConsoles`, `EmulatorHost`, the lifecycle (`sweep`, `snapshot`, battery saves), ROM patches at boot (`Intro`,
  `Credits`, `PlayerPic`, `PokecenterDig.patch`, `AaaaCalls`, `V1Red`).
- Every job that walks `consoles.running()`/`awake()`: `ProgressTracker.poll` (the write side), `MysteryGifts`
  delivery, `AaaaCalls`, `AaaaMail`, `Bloodstains`, `Replays`, `Printouts`, Wonder Trade arrivals. Each only sees its
  own consoles, so the work splits by itself.
- Services the brain asks to act on a console: `Dance`, `WonderTrade` (the swap), `PokecenterDig` (check, dig,
  `atReceptionist`, `blocker`, `map`, `openCableClub`), the dev warp/faint/call.
- `ActivityService` / `DailyRewards` on `onActive`: Redis only, so they stay next to the console.
- Writes Redis directly, as today.

**Brain** (StatefulSet `ppppv2-backend`, 1 replica, small, no `nodeSelector`; it shares a node with a worker):
- Controllers, security, the browser WebSockets, `EventPublisher` / `LiveEventRelay`, `ChatService`, `LinkService`
  (lobby, challenges, sessions; room readings and the dig become remote calls), the admin pages, `NoteService`,
  `GroupDex`, `WeeklyReport`, `GameMetrics`, the gift queue, the read side of `ProgressTracker` (scoreboard, profiles,
  `summary`, `icon`, leaders).
- **Placement**: which worker runs whose console.

With `all`, one process is both and every remote call is a plain method call.

## The worker socket

Each worker dials `ws://ppppv2-backend:8080/internal/worker` with `X-Worker-Secret` (`PPPP_WORKER_SECRET`, secret.yaml).
nginx only proxies `/api`, `/ws`, `/oauth2`, `/login/oauth2`, so `/internal` never leaves the cluster.

Hello (worker -> brain): `{name: pod name, cap: pppp.consoles.max, running: [userId...]}`. The brain rebuilds its
placement from the hellos; nothing about placement is stored in Redis.

Text frames (JSON):
- brain -> worker: `{id, op, user, args}`. The ops are the `PlayerConsoles` and service calls brain code makes today:
  `open`, `leave`, `touch`, `hold`, `releaseAll`, `press`, `pin`, `reset`, `discard`, `close`, `idle`, `setSpeed`,
  `pickSprite`, `link`, `unlink`, `readBytes`, `sessions`, `history`, `dance`, `wonderTrade`, the dig ops, dev ops,
  `watching {on}`, `forget` (drop cached state after a brain-side write: reset, cable club mode, sprite pick).
- worker -> brain: `{id, ok, value | error {status, detail}}` replies (the brain rethrows them as the same exception
  types, so `ApiExceptionHandler` answers as today); `event` (a `LiveEvent`, into `LiveEventRelay`); the console
  callbacks `away`, `idle`, `battle`, `active`; `spots` and `seen` (below); `load` every 5 s (awake consoles, measured
  speeds, `EmulatorHost.Timing` sums) for placement and metrics.
- Replies time out after 5 s (409 "Game Boy not answering").

Binary frames: `[kind: 1 byte][user id length: 1 byte][user id][payload]`, kind `frame` (the PNG `FrameEncoder.Last`
already made) or `audio`. The brain hands them to `/ws/screen`, `/ws/watch`, `/ws/audio` as they do now. 10 consoles at
~3 KB x 60/s is ~2 MB/s.

On the brain, `ConsoleRouter` is what brain code calls instead of `PlayerConsoles`: same method names, it looks up the
placement and either calls the local `PlayerConsoles` (`all`) or sends the op.

## Ghosts across workers

`Ghosts.frame` draws other players into the pixels on the console thread, so a worker needs everyone's position.
- Each worker sends its players' changed `Spot`s (map, x, y, and the sprite *key*: cartridge, sprite id, palette,
  direction, step; not pixels) at most every 33 ms. The brain keeps the full table and forwards each batch to the other
  workers, which rebuild the pixels from their own copy of the ROM (NFS) into the same `spots` map.
- Each worker sends the `onScreen` / `radar` lists it computed when they change (`seen`). The brain's `Ghosts` keeps
  them for the name tags, `ChatService.wave`, `NoteService` and `Bloodstains`' `where`.
- Ghosts from another worker move at up to 30 steps per second instead of 60. Name tags may trail a frame or two.

## In-memory state, and where it lives now

| State | Home |
|---|---|
| `PlayerConsoles` (hosts, speeds, pins, watching, last active) | the worker running the console |
| `ProgressTracker` samples, confirmed readings, read-once caches | the worker; the brain's copy is dropped per user on any event about that user from a worker, and `summaries` is filled from `GAME_STATE` |
| `ProgressTracker.clubModes`, sprite choices | written on the brain, then `forget` to the worker |
| `Ghosts` spots / onScreen | both, as above |
| `Replays` buffers, `Printouts` paper, `AaaaCalls` state | the worker |
| `LinkService` sessions, challenges, lobby | the brain (unchanged) |
| browser sockets, presence | the brain (unchanged) |

A console moving to another worker leaves its caches behind: the old worker drops them on `close`, the new one reads
Redis fresh, as after a restart today.

## Placement

- Opening a console that is not running: the worker with the fewest awake consoles that is under its cap, ties to the
  best measured speed. None: `ConsolesFullException`, /ws/screen closes 4429 as today.
- A console stays where it is until it shuts down (`grace`) or is reset. A link never moves anyone.
- `pppp.consoles.max` becomes per worker. Starting value 6, raised per node once Grafana shows room.

## Link cable

Two consoles on one worker keep today's cable: `runLinkedFrame`, bit by bit in lockstep with `DRIFT_PPM`, proven in
prod. Two consoles on different workers use a **network cable**: bytes, not bits, carried over the worker sockets
through the brain. A link never moves a console.

### Why bytes, and why not a time-skewed lockstep

Measured on branch `console-workers-link-experiment` with `LinkTradeExperimentTest`: two real parked Crystal games,
stepped frame by frame on one thread (no wall clock, so a busy machine cannot change the result), linked, dug to the
Cable Club, seated, and traded (Chikorita for Feraligatr), checked in WRAM (wOTPartyCount, wPartyCount).

- **Skewed lockstep** (each console allowed K ticks ahead of the other, time slices over the socket): the handshake
  tolerates skew, the party exchange does not. 1024 ticks (one serial bit) traded; 4096 and above never did. A
  network hop is ~8000 ticks per ms, so this is ruled out.
- **Byte cable** (BGB's model): traded at every one-way latency up to 10 ms, in all three phases tried (where b is in
  its frame at the plug), and failed only at 20 ms, in the handshake.

| One-way latency | Trade | Party exchange took |
|---|---|---|
| 0 - 1 ms | yes x3 | ~7 s, as today |
| 2 ms | yes x3 | ~9 s |
| 5 ms | yes x3 | ~15 s |
| 10 ms | yes x3 | ~26 s |
| 20 ms | no: handshake never connects | |

Pi to Pi on the switch is 0.2 - 0.5 ms; two hops through the brain plus the JVM and WebSocket should stay under 2 ms.

Link battles (0, 1 and 2 ms) ran to the end in step: each side saw the other's fighter and HP as the other had it
(never more than 5 s apart, the HP bar animating), and one side won while the other lost. Across versions at 1 ms
(an early Silver save given a second Pokémon and an open Cable Club; Gold booted from a Silver save the receptionist
wrote, both games share the SRAM layout): Crystal x Silver and Gold x Silver both traded (each party holding the
other's Pokémon by species, item, moves, OT ID, exp and DVs) and battled to a win and a loss.

### The three rules

Gen 2 never uses CGB fast serial; once the handshake settles, one side clocks every byte. A console *sends* when it
writes SC = 0x81 (internal clock, start); its peer *listens* with SC = 0x80 (external clock, waiting).

1. **The sender freezes** from the transfer's first bit until the peer's REPLY arrives, then shifts the reply byte in
   over its 8 bit edges (`GB_set_serial_transfer_bit_end_callback` returns its bits).
2. **The receiver answers from the moment it was sent.** TRANSFER carries `t0`, the sender's ticks since the plug.
   The receiver keeps its last 64 SC/SB writes with their times and answers from its state at `min(t0, now)`: off
   0x00, internal clock 0xFF, listening: its SB. It completes its own transfer (8 `GB_serial_set_data_bit`, which
   raises the interrupt) only if it was listening at `t0`, still is, and wrote nothing to SC/SB after `t0`.
3. **The listener never outruns the sender.** Once a console has received a TRANSFER while not stalled itself it
   *follows*: it runs only up to the peer's last known time. Every message carries the sender's time, and a running
   console sends a TIME (only its time) every 4096 ticks, coalesced in the outgoing queue.

Without rule 3 the listener ran ~0.7 s ahead while the sender sat frozen and every byte came too late. Two consoles
sending at once both stall and neither follows, so neither waits for the other.

### Where it runs

- `sameboy_jni.c`: a console's cable is local (today's lockstep pair) or network. Network: the serial callbacks above,
  an inbox (filled by `SameBoy.cableReceive(handle, byte[])` from the socket thread, under a mutex, signalling a
  condition variable) and an outbox handed to Java by an upcall on the console thread (`CableSink.send(byte[])`). The
  console thread blocks on the condition variable while stalled or at the peer's time, at most 5 s: then the peer is
  gone, the cable reads 0xFF and the console reports it unplugged.
- `EmulatorHost.plugNetwork(sink)` / `cableReceive(bytes)` / `unlink()`; time is ticks since its own plug, so the two
  ends need no shared clock.
- Messages: `[type 1 byte][byte][t0 8 bytes]`, type TRANSFER, REPLY or TIME, batched: a binary worker-socket frame of
  kind `cable` carries every message the console queued since the last one (TIMEs coalesced to the newest). The
  brain looks up the peer of a linked user in `LinkService`'s session and forwards the frame to the peer's worker
  unchanged.
- `PlayerConsoles.link(a, b)`: same worker, `EmulatorHost.link` as today; else both workers get `plugNetwork` with
  the peer's user id. The dig, patient receptionist, friend sprites and every room reading stay as they are.
- The sending console freezes for a round trip per byte: ~2 ms per byte through the brain, so a party exchange takes
  ~9 s instead of ~7 s and the screen stutters during it. Linked consoles already run at 1x.

## Failures

- **A worker's socket drops** (crash, deploy): its players are unplaced; their screens show "Game Boy restarting…"
  (`/ws/screen` close 4503, the browser retries as for 4429) and the next open boots them on a live worker from the
  last `.state` (snapshot, at most 5 min old) through `loadStateIfCurrent`, as after the crash today. A link session
  on it ends; the peer's console stops waiting after 5 s (rule 3's timeout) and is unplugged.
- **The brain restarts**: workers keep running and reconnect with backoff; their consoles count as unwatched, so after
  `unwatched` (2 min) they pause and park as today. A brain deploy no longer drops anyone's game.
- **The same player on two workers** (a hello listing a console already placed elsewhere): the brain closes the newer
  one with `close` (it parks first).

## Deploy

- One chart (`backend/chart`), two StatefulSets from the same image: `ppppv2-backend` (`pppp.role=brain`) and
  `ppppv2-worker` (`pppp.role=worker`, `worker.replicas: 5`). Both mount `ppppv2-data-pvc` (NFS).
- The ConfigMap gets `pppp.role` and the worker's brain URL. The secret gets `PPPP_WORKER_SECRET`. As for every
  setting: the record, the template, values.yaml.
- Prometheus keeps scraping the brain only; `GameMetrics` builds the console gauges from the workers' `load`, with a new
  `pppp_workers{state}` and `pppp_consoles{worker}`.

## Phases

1. **Split, one worker.** `pppp.role`, `ConsoleRouter`, the socket, the Ghosts relay, role-gated jobs; prod runs a brain
   and one worker on turing-02. Same behaviour as today, proves the split. Deployable on its own.
2. **Network cable.** The byte cable in `sameboy_jni.c` and `EmulatorHost`, the `cable` frames and the brain's relay.
   Proven in one JVM (two worker contexts) before any second pod exists.
3. **Five workers.** Anti-affinity, the per-worker cap, placement by load, the failure paths.

## Testing

- Every existing test runs with `all`: unchanged.
- `WorkerSocketTest`: a brain context and a worker context in one JVM over a real socket: open a console, press a
  button, a frame reaches a /ws/screen client, an event reaches /ws/events, a reply error becomes the right status.
- `GhostsRelayTest`: two worker contexts, a player on each on the same map; each sees the other's ghost and `onScreen`.
- `NetworkCableTest` (data/'s ROMs and parked games, skipped without them): the experiment's frame-stepped trade and
  battle over the network cable with simulated latency 0, 1, 2 and 5 ms, three phases each. Kept as the regression
  test for the native cable.
- `CrossWorkerLinkTest`: two worker contexts over real sockets, a player on each, accept: both reach the Cable Club
  and the parties cross.
- `PlacementTest`: least loaded wins, the cap, 4429, a worker leaving unplaces its players.

## Risks

- **The split itself.** About 25 classes use `PlayerConsoles`; anything that keeps state in memory and is read on the
  other side has to be in the table above. The `all` role and the tests catch regressions in one process; only phase 1
  in prod shows what was missed.
- **ProgressTracker's caches on the brain** going stale. The rule (drop a user's cache on any event about them) is
  simple but has to hold for every brain-side read.
- **The network cable off the bench.** Proven frame-stepped with simulated latency, not yet with two threads pacing
  themselves against the wall clock on two Pis. The handshake needed `DRIFT_PPM` in lockstep; real threads jitter on
  their own, but `CrossWorkerLinkTest` and a first prod link are the proof. Over 10 ms one way it does not connect.
  Update 2026-12-02: on real threads at 1x (one Mac, no drift added) `NetworkCableTest` traded Crystal x Crystal at 0
  and 5 ms, Crystal x Silver and Gold x Silver at 2 ms, and battled in step (Crystal x Crystal 2 ms, x Silver 5 ms);
  `CrossWorkerLinkTest` met in the Trade Center across two worker contexts through the brain's relay. Still to see:
  two Pis over the LAN.
- **CPU on shared nodes.** v1, Redis, Prometheus and the frontend share the 5 nodes; worker requests and caps stay low
  until measured.
