# Console Workers Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Run the Game Boys on one worker pod per Turing Pi node, the web side on one brain pod, and a link cable between consoles on different workers.

**Architecture:** One jar, `pppp.workers.role = all | brain | worker`. Workers run `PlayerConsoles` and every service that touches the Bus; the brain keeps controllers, browser sockets and `LinkService`, and reaches consoles through `ConsoleRouter` over one WebSocket per worker (`/internal/worker`). Consoles on different workers link through a byte-level network cable (BGB's model), relayed by the brain.

**Tech Stack:** Java 21, Spring Boot 3.5 (spring-websocket server side), `java.net.http.WebSocket` (worker side, stdlib), SameBoy 1.0.5 via JNI (`sameboy_jni.c`), Helm.

**Spec:** `docs/superpowers/specs/2026-12-01-console-workers-design.md`. Read it first; this plan does not repeat its reasons.

## Global Constraints

- `pppp.workers.role` defaults to `all`: today's single process. Every existing test runs unchanged with `all`.
- Every new setting goes in three places: the `PpppProperties` record (`@DefaultValue` = today's behaviour), `backend/chart/templates/configmap.yaml`, `backend/chart/values.yaml` (`application`, camelCase). Secrets in `secret.yaml`.
- Java: import classes, never write qualified names inline (`java.util.HashMap` etc.).
- No interfaces with one implementation; no speculative config.
- Redis keys, save files, the browser protocols and the frontend do not change.
- Services throw domain exceptions; `ApiExceptionHandler` maps them. A remote error carries `{status, detail}` and is rethrown on the brain as the same exception type.
- Never rebuild `pppp-app`'s jar while a local backend runs from it: stop, build, restart.
- Native: rebuild with `cd backend/pppp-emulator/native && ./build.sh` (or `BOOT_ROM=<copy of cgb_boot.bin outside resources> ./build.sh`).
- Tests that need `data/`'s ROMs and parked saves skip without them (`assumeTrue`).
- Commit after every task; push only when the user asks.

## File Map

Phase 1, the split:
- Modify `backend/pppp-core/src/main/java/dev/pppp/config/PpppProperties.java`: section `Workers` {role, brain, secret, replyTimeout, name}.
- Create `backend/pppp-core/src/main/java/dev/pppp/service/worker/Op.java`: the op names and their argument shapes.
- Create `backend/pppp-core/src/main/java/dev/pppp/service/worker/Wire.java`: JSON text frames, binary frame codec.
- Create `backend/pppp-core/src/main/java/dev/pppp/service/worker/ConsoleRouter.java`: what brain code calls instead of `PlayerConsoles`.
- Create `backend/pppp-core/src/main/java/dev/pppp/service/worker/WorkerOps.java`: on a worker, runs one op against the local services.
- Create `backend/pppp-app/src/main/java/dev/pppp/realtime/WorkerHub.java`: brain side of `/internal/worker`.
- Create `backend/pppp-app/src/main/java/dev/pppp/realtime/WorkerClient.java`: worker side, dials the brain.
- Move `backend/pppp-app/src/main/java/dev/pppp/realtime/FrameEncoder.java` to `backend/pppp-core/src/main/java/dev/pppp/service/FrameEncoder.java` (the worker encodes once per console).
- Modify the brain-side callers listed in Task 6.
- Modify `backend/pppp-core/src/main/java/dev/pppp/service/game/Ghosts.java`: `apply(spots)` / `seen(user, onScreen, radar)` for the relay.
- Modify `backend/chart/templates/statefulset.yaml`, `configmap.yaml`, `secret.yaml`, `values.yaml`; create `backend/chart/templates/worker.yaml`.

Phase 2, the network cable:
- Modify `backend/pppp-emulator/native/sameboy_jni.c`: the byte cable (from the experiment, without its simulated wall clock).
- Modify `backend/pppp-emulator/src/main/java/dev/pppp/emulator/SameBoy.java`, `EmulatorHost.java`.
- Create `backend/pppp-core/src/test/java/dev/pppp/service/game/NetworkCableTest.java` (replaces `LinkTradeExperimentTest`).
- Modify `PlayerConsoles.java`, `WorkerOps.java`, `WorkerHub.java`, `ConsoleRouter.java`.
- Create `backend/pppp-app/src/test/java/dev/pppp/realtime/CrossWorkerLinkTest.java`.

Phase 3, five workers:
- Modify `ConsoleRouter.java` (placement), `WorkerHub.java` (hello, load, drop), `ScreenWebSocketHandler.java` (4503), `GameMetrics.java`, `worker.yaml` (replicas, anti-affinity).

---

## Phase 0: leave the experiment branch clean

### Task 0: Record the experiment, reset the native code

**Files:**
- Modify: `backend/pppp-emulator/native/sameboy_jni.c` (back to `main`)
- Modify: `backend/pppp-emulator/src/main/java/dev/pppp/emulator/EmulatorHost.java` (back to `main`)
- Delete: `backend/pppp-core/src/test/java/dev/pppp/service/game/LinkTradeExperimentTest.java`
- Keep: `docs/superpowers/specs/2026-12-01-console-workers-design.md`, this plan

- [ ] **Step 1: Save the experiment for Phase 2**

```bash
cd backend
mkdir -p ../docs/superpowers/experiments
git diff pppp-emulator/native/sameboy_jni.c > ../docs/superpowers/experiments/byte-cable-sameboy_jni.diff
cp pppp-core/src/test/java/dev/pppp/service/game/LinkTradeExperimentTest.java ../docs/superpowers/experiments/LinkTradeExperimentTest.java.txt
```

- [ ] **Step 2: Restore main's emulator, rebuild, run the emulator tests**

```bash
git checkout main -- pppp-emulator/native/sameboy_jni.c pppp-emulator/src/main/java/dev/pppp/emulator/EmulatorHost.java
rm pppp-core/src/test/java/dev/pppp/service/game/LinkTradeExperimentTest.java
(cd pppp-emulator/native && ./build.sh)
mvn -q -pl pppp-emulator test
```
Expected: BUILD SUCCESS (`LinkCableTest` passes).

- [ ] **Step 3: Commit**

```bash
git add -A ../docs/superpowers pppp-emulator pppp-core/src/test
git commit -m "Console workers: spec, plan and the byte cable experiment's record"
```

---

## Phase 1: the split, one worker

### Task 1: The `pppp.workers` settings

**Files:**
- Modify: `backend/pppp-core/src/main/java/dev/pppp/config/PpppProperties.java`
- Modify: `backend/chart/templates/configmap.yaml`, `backend/chart/templates/secret.yaml`, `backend/chart/values.yaml`
- Test: `backend/pppp-core/src/test/java/dev/pppp/config/PpppPropertiesTest.java` (add a case; create the file if absent)

**Interfaces:**
- Produces: `PpppProperties.workers()` returning `Workers(Role role, URI brain, String secret, Duration replyTimeout, String name)`; `enum Role { ALL, BRAIN, WORKER }` with `boolean runsConsoles()` (ALL, WORKER) and `boolean servesWeb()` (ALL, BRAIN).

- [ ] **Step 1: Failing test**

```java
@Test
void workersDefaultToOneProcess() {
    PpppProperties p = PpppProperties.defaults(List.of(), Path.of("data"));
    assertThat(p.workers().role()).isEqualTo(PpppProperties.Role.ALL);
    assertThat(p.workers().role().runsConsoles()).isTrue();
    assertThat(p.workers().role().servesWeb()).isTrue();
    assertThat(p.workers().replyTimeout()).isEqualTo(Duration.ofSeconds(5));
    assertThat(p.workers().brain()).isEqualTo(URI.create("ws://ppppv2-backend:8080/internal/worker"));
}
```

- [ ] **Step 2: Run it**

Run: `cd backend && mvn -q -pl pppp-core test -Dtest=PpppPropertiesTest`
Expected: compile error, `workers()` undefined.

- [ ] **Step 3: Implement**

Add `@DefaultValue Workers workers` as the record's last component, pass `d.workers` in `defaults(...)`, and:

```java
/** Where consoles run (docs/superpowers/specs/2026-12-01-console-workers-design.md). */
public enum Role {
    ALL, BRAIN, WORKER;

    public boolean runsConsoles() { return this != BRAIN; }

    public boolean servesWeb() { return this != WORKER; }
}

/**
 * role: all (one process, today), brain (web side, no consoles) or worker (consoles, no browsers); brain: the URL a
 * worker dials; secret: shared by brain and workers (PPPP_WORKER_SECRET); replyTimeout: how long the brain waits for a
 * worker's answer; name: the worker's name in placement and metrics (the pod name).
 */
public record Workers(@DefaultValue("all") Role role,
                      @DefaultValue("ws://ppppv2-backend:8080/internal/worker") URI brain,
                      @DefaultValue("") String secret, @DefaultValue("5s") Duration replyTimeout,
                      @DefaultValue("${HOSTNAME:local}") String name) {}
```

`configmap.yaml`, under `pppp:`:

```yaml
      workers:
        role: {{ .Values.application.workers.role | quote }}
        brain: {{ .Values.application.workers.brain | quote }}
        reply-timeout: {{ .Values.application.workers.replyTimeout | quote }}
```

`values.yaml`, under `application:`:

```yaml
  workers:
    role: all
    brain: ws://ppppv2-backend:8080/internal/worker
    replyTimeout: 5s
```

`secret.yaml`: `PPPP_WORKERS_SECRET: {{ .Values.secrets.workerSecret | b64enc | quote }}` and `values.yaml` `secrets.workerSecret: ""` (Spring binds `PPPP_WORKERS_SECRET` to `pppp.workers.secret`). The name comes from the pod's `HOSTNAME`.

- [ ] **Step 4: Run it**

Run: `mvn -q -pl pppp-core test -Dtest=PpppPropertiesTest` then `helm template backend/chart | grep -A4 workers:`
Expected: PASS; the ConfigMap shows the three keys.

- [ ] **Step 5: Commit** — `git commit -am "pppp.workers: role, brain URL, secret, reply timeout"`

### Task 2: The wire format

**Files:**
- Create: `backend/pppp-core/src/main/java/dev/pppp/service/worker/Wire.java`
- Test: `backend/pppp-core/src/test/java/dev/pppp/service/worker/WireTest.java`

**Interfaces:**
- Produces:
  - `record Call(long id, String op, String user, Map<String, Object> args)` brain -> worker.
  - `record Reply(long id, boolean ok, Object value, int status, String detail)` worker -> brain.
  - `record Note(String kind, String user, Object data)` worker -> brain, unasked: `event`, `away`, `idle`, `spots`, `seen`, `load`, `hello`.
  - `static byte[] binary(byte kind, String user, byte[] payload)`, `static Binary binary(ByteBuffer frame)` with `record Binary(byte kind, String user, byte[] payload)`.
  - Kinds: `FRAME = 1` (PNG), `AUDIO = 2` (16-bit mono samples, little-endian), `CABLE = 3` (Phase 2).
  - Text frames: `{"t":"call"|"reply"|"note", ...the record's fields}` with Jackson (`ObjectMapper` is on core's classpath through spring-boot-starter-json; check with `mvn dependency:tree -pl pppp-core | grep jackson`, else use pppp-app's).

- [ ] **Step 1: Failing test**

```java
class WireTest {
    @Test
    void binaryRoundTrip() {
        byte[] f = Wire.binary(Wire.FRAME, "pib@x.y", new byte[] {1, 2, 3});
        Wire.Binary b = Wire.binary(ByteBuffer.wrap(f));
        assertThat(b.kind()).isEqualTo(Wire.FRAME);
        assertThat(b.user()).isEqualTo("pib@x.y");
        assertThat(b.payload()).containsExactly(1, 2, 3);
    }

    @Test
    void textRoundTrip() throws Exception {
        Wire wire = new Wire(new ObjectMapper());
        String s = wire.text(new Wire.Call(7, "hold", "pib@x.y", Map.of("button", "A", "down", true)));
        assertThat(wire.read(s)).isEqualTo(new Wire.Call(7, "hold", "pib@x.y", Map.of("button", "A", "down", true)));
        Wire.Reply r = new Wire.Reply(7, false, null, 409, "Both consoles must be open to link");
        assertThat(wire.read(wire.text(r))).isEqualTo(r);
    }
}
```

- [ ] **Step 2: Run** — `mvn -q -pl pppp-core test -Dtest=WireTest`; Expected: compile error.

- [ ] **Step 3: Implement**

```java
package dev.pppp.service.worker;

/** The /internal/worker frames (spec: "The worker socket"). Text: JSON {t, ...}; binary: [kind][user length][user][payload]. */
public final class Wire {
    public static final byte FRAME = 1, AUDIO = 2, CABLE = 3;

    public record Call(long id, String op, String user, Map<String, Object> args) {}

    public record Reply(long id, boolean ok, Object value, int status, String detail) {}

    public record Note(String kind, String user, Object data) {}

    public record Binary(byte kind, String user, byte[] payload) {}

    private final ObjectMapper json;

    public Wire(ObjectMapper json) {
        this.json = json;
    }

    public String text(Object message) throws JsonProcessingException {
        ObjectNode n = json.valueToTree(message);
        n.put("t", message instanceof Call ? "call" : message instanceof Reply ? "reply" : "note");
        return json.writeValueAsString(n);
    }

    public Object read(String text) throws JsonProcessingException {
        ObjectNode n = (ObjectNode) json.readTree(text);
        String t = n.remove("t").asText();
        return json.treeToValue(n, switch (t) {
            case "call" -> Call.class;
            case "reply" -> Reply.class;
            default -> Note.class;
        });
    }

    public static byte[] binary(byte kind, String user, byte[] payload) {
        byte[] u = user.getBytes(StandardCharsets.UTF_8);
        if (u.length > 255) throw new IllegalArgumentException("user id too long");
        return ByteBuffer.allocate(2 + u.length + payload.length).put(kind).put((byte) u.length).put(u).put(payload).array();
    }

    public static Binary binary(ByteBuffer f) {
        byte kind = f.get();
        byte[] u = new byte[f.get() & 0xFF];
        f.get(u);
        byte[] p = new byte[f.remaining()];
        f.get(p);
        return new Binary(kind, new String(u, StandardCharsets.UTF_8), p);
    }
}
```

- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -am "Worker socket wire format"` (add the new files first).

### Task 3: `WorkerOps`, one op against the local services

**Files:**
- Create: `backend/pppp-core/src/main/java/dev/pppp/service/worker/WorkerOps.java`
- Test: `backend/pppp-core/src/test/java/dev/pppp/service/worker/WorkerOpsTest.java`

**Interfaces:**
- Consumes: `Wire.Call`, `Wire.Reply`.
- Produces: `Wire.Reply WorkerOps.run(Wire.Call call)`; never throws: `IllegalArgumentException` -> 400, `ForbiddenException` -> 403, `NotFoundException` -> 404, `IllegalStateException` (and `ConsolesFullException`) -> 409, anything else -> 500.

The ops, each exactly the method of today's code (args by name):

| op | runs | args | value |
|---|---|---|---|
| `open` | `consoles.open(user)` | | |
| `leave` / `touch` / `releaseAll` / `discard` / `reset` / `idle` | `consoles.<op>(user)` | | |
| `close` | `consoles.close(user)` | | boolean |
| `hold` | `consoles.hold(user, Button.valueOf(button), down)` | button, down | |
| `press` | `consoles.press(user, command, repeat)` | command, repeat | |
| `pin` | `consoles.pin(user, on)` | on | |
| `setSpeed` | `consoles.setSpeed(user, speed)` | speed | |
| `pickSprite` | `consoles.pickSprite(user, key, color)` | key, color | |
| `link` | `consoles.link(user, peer)` (same worker) | peer | |
| `unlink` | `consoles.unlink(user)` | | peer or null |
| `readBytes` | `consoles.readBytes(user, address, length)` | address, length | base64 or null |
| `sessions` | `consoles.sessions()` (user null) | | list |
| `history` | `consoles.history()` | | int |
| `status` | `{awake: isAwake, game, linkedWith, speed, measuredSpeed, timing, serialBits}` of `user` | | map |
| `dance` | `dance.start(user)` | | reply text |
| `wonderTrade` | `wonder.trade(user, slot, species)` | slot, species | the result record |
| `dig.check` / `dig.queue` / `dig.atReceptionist` / `dig.map` / `dig.blocker` / `dig.openCableClub` | the `PokecenterDig` statics through `consoles.withBus(user, ...)` exactly as `LinkService` calls them today | kind (queue) | as today |
| `dev.warp` / `dev.faint` / `dev.call` | the dev controller's bodies | as today | |
| `watching` | `watching.put(user, on)` (the `screens` predicate's set) | on | |
| `forget` | `progress.forget(user)` | | |

Read each body in `LinkService.java` and the dev controller before writing its case; copy the call, do not rewrite it.

- [ ] **Step 1: Failing test** (mock `PlayerConsoles` with Mockito, as the other core service tests do)

```java
@Test
void runsTheOpAndMapsErrors() {
    PlayerConsoles consoles = mock(PlayerConsoles.class);
    WorkerOps ops = new WorkerOps(consoles, null, null, null);
    assertThat(ops.run(new Wire.Call(1, "hold", "u", Map.of("button", "A", "down", true))).ok()).isTrue();
    verify(consoles).hold("u", Button.A, true);

    doThrow(new IllegalStateException("Both consoles must be open to link")).when(consoles).link("u", "v");
    Wire.Reply r = ops.run(new Wire.Call(2, "link", "u", Map.of("peer", "v")));
    assertThat(r).isEqualTo(new Wire.Reply(2, false, null, 409, "Both consoles must be open to link"));

    assertThat(ops.run(new Wire.Call(3, "nope", "u", Map.of())).status()).isEqualTo(400);
}
```

- [ ] **Step 2: Run** — `mvn -q -pl pppp-core test -Dtest=WorkerOpsTest`; Expected: compile error.

- [ ] **Step 3: Implement**: a `@Service` with constructor `(PlayerConsoles consoles, Dance dance, WonderTrade wonder, ProgressTracker progress)` and one `switch (call.op())` over the table, wrapped:

```java
public Wire.Reply run(Wire.Call call) {
    try {
        return new Wire.Reply(call.id(), true, value(call), 0, null);
    } catch (IllegalArgumentException e) {
        return fail(call, 400, e);
    } catch (ForbiddenException e) {
        return fail(call, 403, e);
    } catch (NotFoundException e) {
        return fail(call, 404, e);
    } catch (IllegalStateException e) { // ConsolesFullException extends it
        return fail(call, 409, e);
    } catch (RuntimeException e) {
        log.warn("Worker op {} failed", call.op(), e);
        return fail(call, 500, e);
    }
}
```

`value(call)` ends with `default -> throw new IllegalArgumentException("Unknown op " + call.op());`. Check `ConsolesFullException`'s superclass first; if it is not `IllegalStateException`, add its own catch with 409.

- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "WorkerOps: brain calls run against a worker's consoles"`

### Task 4: `ConsoleRouter` and `WorkerHub` (brain) with `WorkerClient` (worker)

**Files:**
- Create: `backend/pppp-core/src/main/java/dev/pppp/service/worker/ConsoleRouter.java`
- Create: `backend/pppp-app/src/main/java/dev/pppp/realtime/WorkerHub.java`
- Create: `backend/pppp-app/src/main/java/dev/pppp/realtime/WorkerClient.java`
- Modify: `backend/pppp-app/src/main/java/dev/pppp/realtime/WebSocketConfig.java` (register `/internal/worker` when `role().servesWeb()`)
- Modify: `backend/pppp-app/src/main/java/dev/pppp/security/*` (permit `/internal/worker`; the secret header is checked in `WorkerHub.afterConnectionEstablished`)
- Test: `backend/pppp-app/src/test/java/dev/pppp/realtime/WorkerSocketTest.java`

**Interfaces:**
- Consumes: `Wire`, `WorkerOps`.
- Produces:
  - `ConsoleRouter.call(String user, String op, Map<String, Object> args)` -> `Object` value; rethrows a failed reply as the exception its status maps to (400 IllegalArgumentException, 403 ForbiddenException, 404 NotFoundException, 409 IllegalStateException, else IllegalStateException "Game Boy not answering" on timeout).
  - `ConsoleRouter.worker(String user)` -> the worker name holding that console, or null.
  - `ConsoleRouter.transport(BiFunction<String, Wire.Call, CompletableFuture<Wire.Reply>> send)`, set by `WorkerHub` on the brain; null with role `all`, where `call` runs `WorkerOps.run` in-process (same code path, no socket).
  - `ConsoleRouter.place(String user, String worker)` / `unplace(String user)` / `placed()` (Phase 1: every console on the one worker).
  - `ConsoleRouter.onFrame(BiConsumer<String, byte[]> png)`, `onAudio(BiConsumer<String, short[]>)`, `onAway(Consumer<String>)`, `onIdle(Consumer<String>)` (Task 5 fills them).
  - Typed helpers for the callers in Task 6: `open(user)`, `leave(user)`, `touch(user)`, `hold(user, Button, boolean)`, `releaseAll(user)`, `press(user, command, repeat)`, `pin(user, on)`, `reset(user)`, `discard(user)`, `close(user)`, `setSpeed(user, speed)`, `pickSprite(user, key, color)`, `link(a, b)`, `unlink(user)`, `readBytes(user, address, length)`, `status(user)` -> `ConsoleStatus(boolean awake, String game, String linkedWith, Double speed, Double measuredSpeed, EmulatorHost.Timing timing, long serialBits)` (null when not placed), `sessions()` (merged over workers), `running()` / `awake()` (from placement and the last `load` notes).

- [ ] **Step 1: Failing test**: a `@SpringBootTest` with role `brain` on a random port plus a second Spring context (`new SpringApplicationBuilder(PpppApplication.class).properties("pppp.workers.role=worker", "pppp.workers.brain=ws://localhost:" + port + "/internal/worker", "pppp.workers.secret=s", "server.port=0", ...)`) sharing Testcontainers Redis (`TestRedis`) and `data/`:

```java
@Test
void brainOpensAConsoleOnTheWorker() throws Exception {
    await().atMost(Duration.ofSeconds(10)).until(() -> hub.workers().contains("w1"));
    router.call("pib@x.y", "open", Map.of()); // a player with a picked game, set up in @BeforeEach
    await().atMost(Duration.ofSeconds(10)).until(() -> router.status("pib@x.y") != null && router.status("pib@x.y").awake());
    assertThatThrownBy(() -> router.link("pib@x.y", "nobody@x.y"))
            .isInstanceOf(IllegalStateException.class).hasMessage("Both consoles must be open to link");
}

@Test
void aWorkerWithTheWrongSecretIsRefused() { /* dial with secret "x": the socket closes with 4403 */ }
```

(Skip with `assumeTrue` when `data/roms` has no Crystal ROM, as `PokecenterDigTest` does.)

- [ ] **Step 2: Run** — `mvn -q -pl pppp-app -am test -Dtest=WorkerSocketTest`; Expected: compile error.

- [ ] **Step 3: Implement**

`WorkerHub` (brain, a `TextWebSocketHandler`/`BinaryWebSocketHandler` pair through `AbstractWebSocketHandler`):
- `afterConnectionEstablished`: header `X-Worker-Secret` must equal `props.workers().secret()` and the secret must not be empty, else close `new CloseStatus(4403)`. Wrap the session in `ConcurrentWebSocketSessionDecorator(session, 5000, 4 * 1024 * 1024)` (frames come from many threads).
- Text `note hello` {name, cap, running}: `workers.put(name, session)`; `router.place(user, name)` for each running user.
- Text `reply`: complete `pending.remove(id)`.
- Text `note event`: `publisher.publishEvent(new LiveEvent(type, data))` (the existing relay sends it to browsers).
- Text `note away` / `idle`: the router's listeners.
- Binary `FRAME` / `AUDIO`: the router's listeners.
- `send(worker, call)`: `pending.put(id, future)`, send text, `future.orTimeout(replyTimeout)`.
- `afterConnectionClosed`: remove the worker, `router.unplace` its users, fail its pending futures.

`WorkerClient` (worker, `@Component`, only when `role() == WORKER`; `@ConditionalOnProperty(name = "pppp.workers.role", havingValue = "worker")`):
- `HttpClient.newHttpClient().newWebSocketBuilder().header("X-Worker-Secret", secret).buildAsync(brain, listener)`; on close or failure retry after 1, 2, 4 ... 30 s.
- On open: send `note hello` {name, cap: `props.consoles().max()`, running: `consoles.running()`}.
- On text `call`: `ops.run(call)` on a virtual thread (`Thread.ofVirtual().start`), send the reply. Text messages arrive in parts: buffer until `last`.
- `@EventListener LiveEvent`: send `note event` {type, data}.
- `consoles.onAway` / `onIdle`: send `note away` / `idle`.
- `java.net.http.WebSocket` allows one outstanding send: put every outgoing message on a `LinkedBlockingQueue` drained by one virtual thread that waits on each `sendText`/`sendBinary` future.

`ConsoleRouter` (core, `@Service`): role `all` calls `ops.run(call)` directly; `brain` calls `transport.apply(worker(user), call).get()`; a user not placed: `open` places it on the only worker (Phase 1) and sends; any other op answers as `PlayerConsoles` does for a console not in memory (null / false / no-op: read each method's current behaviour and copy it).

- [ ] **Step 4: Run** — Expected: PASS. Then `mvn -q test` from `backend/`: every existing test still passes (role `all`).
- [ ] **Step 5: Commit** — `git commit -m "Worker socket: brain hub, worker client, ConsoleRouter"`

### Task 5: Frames, audio and console callbacks over the socket

**Files:**
- Move: `backend/pppp-app/src/main/java/dev/pppp/realtime/FrameEncoder.java` -> `backend/pppp-core/src/main/java/dev/pppp/service/FrameEncoder.java` (package `dev.pppp.service`; fix imports in its tests and users)
- Modify: `ConsoleRouter.java`, `WorkerClient.java`, `ScreenWebSocketHandler.java`, `WatchWebSocketHandler.java`, `AudioWebSocketHandler.java`
- Test: extend `WorkerSocketTest`

**Interfaces:**
- Produces: `ConsoleRouter.onFrame(BiConsumer<String, byte[]> png)` fires with a PNG only when the picture changed (`FrameEncoder.Last` per console, on the console's side: in-process for `all`, on the worker for `brain`). `ScreenWebSocketHandler` and `WatchWebSocketHandler` send that PNG as the binary message they send today, and build their text message (ghosts, radar, notes, stains) on the brain as today.
- Worker sends only for users the brain says are watched (`watching` op from `ScreenWebSocketHandler.watching` / `/ws/watch` / admin player page), so unwatched consoles cost no bandwidth.

- [ ] **Step 1: Failing test** (in `WorkerSocketTest`): open a `/ws/screen` client on the brain as the player (`StandardWebSocketClient` with a session cookie from `/dev/login`, as `ScreenWebSocketHandler`'s existing test does if it exists; else `oidcLogin` is not usable over a socket: use `PPPP_DEV_LOGIN=true` in the brain context and its cookie) and assert a binary message starting with the PNG signature `0x89 'P' 'N' 'G'` arrives within 5 s.
- [ ] **Step 2: Run** — Expected: FAIL (no frame reaches the brain).
- [ ] **Step 3: Implement**: on the worker `consoles.onFrame((user, pixels) -> { if (watched(user)) { byte[] png = last(user).encode(pixels); if (png != null) client.sendBinary(Wire.binary(Wire.FRAME, user, png)); } })` — check `FrameEncoder.Last`'s current method name and copy its use from `ScreenWebSocketHandler` lines ~100-110; audio likewise as little-endian shorts. On the brain `WorkerHub` hands them to `router.frame(user, png)` / `router.audio(user, samples)`, which call the listeners. Change the three handlers to take `ConsoleRouter` and the PNG; their per-viewer encoder thread goes (encoding happens once per console now).
- [ ] **Step 4: Run** — `mvn -q -pl pppp-app -am test`; Expected: PASS, including the existing realtime tests.
- [ ] **Step 5: Commit** — `git commit -am "Frames and audio from the worker, encoded once per console"`

### Task 6: Brain callers go through `ConsoleRouter`

**Files (modify; each swaps its `PlayerConsoles` field for `ConsoleRouter`):**

| Class | Calls today | Becomes |
|---|---|---|
| `controller/PlayerController` | game, isAwake, linkedWith, measuredSpeed, pick, pickSprite, press, reset, setSpeed, speed, sprite, spriteChoices, spriteColor, spriteSheet, timing | console state from `router.status(user)`; `pick`, `sprite*`, `spriteChoices`, `spriteSheet` stay on the local `PlayerConsoles` (Redis + ROM files, no console needed: check each body, move only what touches `consoles.get`); `pickSprite` also sends `pickSprite` so a running console repaints |
| `controller/PublicController` | sprite, spriteSheetOf | unchanged (no console) |
| `realtime/InputWebSocketHandler` | hold, releaseAll, touch | router |
| `realtime/ScreenWebSocketHandler` | isAwake, leave, linkedWith, onAway, onFrame, open | router (Task 5 did onFrame) |
| `realtime/WatchWebSocketHandler` | isAwake, linkedWith, onAway, onFrame | router |
| `realtime/AudioWebSocketHandler` | onAudio | router |
| `realtime/WebSocketConfig` | screens | `router.watching(...)`: forwards changes as the `watching` op |
| `config/GameMetrics` | measuredSpeed, sessions, speed | `router.sessions()`, `router.status` |
| `service/PlayerSessionsService` | close, history, running, sessions | router |
| `service/PlayerResetService` | discard | router |
| `service/LinkService` | game, isAwake, link, measuredSpeed, onIdle, open, pin, press, reset, running, serialBits, unlink, and every `PokecenterDig` call | router; each `PokecenterDig.x(consoles, user, ...)` becomes `router.call(user, "dig.x", args)` |
| `controller` for Dance (`ChatCommandController` / `ChatService` path), WonderTrade's controller, the dev controller | dance, wonderTrade, dev ops | `router.call(user, "dance"|"wonderTrade"|"dev.*", args)` |

Worker-side classes keep `PlayerConsoles` (they run where the console is): `ActivityService`, `DailyRewards`, `MysteryGifts`, `AaaaCalls`, `AaaaMail`, `Bloodstains`, `Replays`, `Printouts`, `ProgressTracker` (its jobs), `Dance`, `WonderTrade`, `PokecenterDig`, `Intro`. Their `@Scheduled` jobs find no consoles on the brain and do nothing, so they need no role check.

- [ ] **Step 1**: For each row, change the field and calls; compile after each class: `mvn -q -pl pppp-app -am compile`.
- [ ] **Step 2**: Run the whole suite in `all`: `cd backend && mvn -q test`. Expected: PASS (in `all`, `ConsoleRouter` runs `WorkerOps` in-process, so behaviour is unchanged).
- [ ] **Step 3**: Add to `WorkerSocketTest` (two contexts): `POST /api/v1/me/inputs` on the brain presses a button on the worker's console (read `wJoypadDown` or simply `status.awake` after `open` plus no error); `POST /api/v1/link/...` challenge + accept between two players on the one worker reaches `LINK_SESSION` on the brain's `/ws/events`.
- [ ] **Step 4: Commit** — `git commit -am "Brain code reaches consoles through ConsoleRouter"`

### Task 7: Ghosts across processes

**Files:**
- Modify: `backend/pppp-core/src/main/java/dev/pppp/service/game/Ghosts.java`, `WorkerClient.java`, `WorkerHub.java`
- Test: `backend/pppp-core/src/test/java/dev/pppp/service/game/GhostsTest.java` (add cases)

**Interfaces:**
- Produces:
  - `Ghosts.changed()` -> `List<Spot>` the local consoles' spots changed since the last call (map, x, y, sprite key: cartridge, sprite id, palette, direction, step; no pixels).
  - `Ghosts.apply(List<Spot> spots)`: puts other workers' spots into the same map `frame` draws from, building pixels from this process's copy of the ROM (NFS).
  - `Ghosts.seen(String user, List<OnScreen> onScreen, List<OnScreen> radar)`: the brain's copy, read by `onScreen`, `radar`, `where`, `lastStood`.
- Worker: every 33 ms, `changed()` non-empty -> `note spots`; `onScreen`/`radar` per user when they change -> `note seen`. Brain: `spots` -> `ghosts.apply` locally and forwarded to every other worker as a call `spots` (no reply needed: `id` 0 means none); `seen` -> `ghosts.seen`.

- [ ] **Step 1: Failing test**: two `Ghosts` instances (one per "worker"), a player in each on the same map 3 tiles apart: after `b.apply(a.changed())`, `b.onScreen(userB)` lists `userA`.
- [ ] **Step 2: Run** — Expected: FAIL (`changed`/`apply` undefined).
- [ ] **Step 3: Implement**: read `Ghosts.frame` (lines ~101-155) first: split its "record where this console's player stands" from "draw the others"; `changed()` returns the recorded ones whose value differs from the last sent; `apply` stores them in the same map as local ones, marked with their origin so `leave` from a `spots` batch (a spot with map null) removes them.
- [ ] **Step 4: Run** — Expected: PASS; then `mvn -q test`.
- [ ] **Step 5: Commit** — `git commit -am "Ghosts relay between workers"`

### Task 8: Brain-side caches of `ProgressTracker`

**Files:**
- Modify: `backend/pppp-core/src/main/java/dev/pppp/service/game/ProgressTracker.java`
- Test: `ProgressTrackerTest` (add a case)

**Interfaces:**
- Produces: `ProgressTracker.forget(String user)` (drop every per-user cache: samples, summaries, clubModes, read-once caches). On the brain, an `@EventListener LiveEvent` whose payload names a user calls `forget(user)`; `GAME_STATE` fills `summaries` from its payload instead.

- [ ] **Step 1: Failing test**: set `cableClubMode` LOCKED through the brain-side method, assert `forget` was sent (`router.call(user, "forget", ...)`) and the next brain read comes from Redis.
- [ ] **Step 2–4**: implement, run `mvn -q test`, PASS.
- [ ] **Step 5: Commit** — `git commit -am "ProgressTracker: forget per user across processes"`

### Task 9: Deploy a brain and one worker

**Files:**
- Modify: `backend/chart/templates/statefulset.yaml` (brain: env `PPPP_WORKERS_ROLE=brain` when `.Values.workers.enabled`)
- Create: `backend/chart/templates/worker.yaml` (StatefulSet `ppppv2-worker`, same image, `PPPP_WORKERS_ROLE=worker`, mounts `ppppv2-data-pvc`, `replicas: {{ .Values.workers.replicas }}`, cpu limit `{{ .Values.workers.cpu }}`, `nodeSelector` from values)
- Modify: `backend/chart/values.yaml`: `workers: {enabled: false, replicas: 1, cpu: "4", nodeSelector: {kubernetes.io/hostname: turing-02}}`

- [ ] **Step 1**: `helm template backend/chart --set workers.enabled=true | kubectl apply --dry-run=client -f -` — Expected: two StatefulSets, no errors. With `workers.enabled=false` the output equals today's (`diff` against `helm template` on `main`).
- [ ] **Step 2**: Local two-process run: brain `SERVER_PORT=8082 PPPP_WORKERS_ROLE=brain PPPP_WORKERS_SECRET=s ...` and worker `SERVER_PORT=8083 PPPP_WORKERS_ROLE=worker PPPP_WORKERS_BRAIN=ws://127.0.0.1:8082/internal/worker PPPP_WORKERS_SECRET=s ...` (other env as CLAUDE.md's local run); play, link two browsers, trade. Expected: as today.
- [ ] **Step 3: Commit** — `git commit -am "Chart: brain and worker StatefulSets (workers.enabled, off by default)"`. Rolling it out (`workers.enabled=true` in prod values) is the user's call, when nobody is playing.

---

## Phase 2: the network cable

### Task 10: The byte cable in `sameboy_jni.c`

**Files:**
- Modify: `backend/pppp-emulator/native/sameboy_jni.c`
- Modify: `backend/pppp-emulator/src/main/java/dev/pppp/emulator/SameBoy.java`

**Interfaces:**
- Produces (all on the console's own thread):
  - `static native void cablePlug(long h)`: network cable in (serial callbacks, empty history/inbox/outbox, time 0 = now).
  - `static native void cablePut(long h, byte[] messages)`: queue arrived messages (10 bytes each: type, byte, t0 big-endian int64; type 1 TRANSFER, 2 REPLY, 3 TIME; a TIME replaces a TIME at the tail).
  - `static native boolean cableRunFrame(long h)`: run until vblank or a frame of ticks since this frame began (true), or until blocked (false): stalled waiting for a REPLY, or following at the peer's last known time. Called again, it continues the same frame.
  - `static native byte[] cableTake(long h)`: messages to send since the last call (TIMEs coalesced), or null.
  - `static native void cableCut(long h)`: peer gone: a stalled transfer reads 0xFF, the printer goes back in.
  - `SameBoy.unlink(h)` also unplugs a network cable.

The logic is the experiment's (`docs/superpowers/experiments/byte-cable-sameboy_jni.diff`) with three changes: no simulated wall clock (a message is handled when it is put, TRANSFER still waits for the receiver's time to reach `t0`), no scaling (`now = ticks - linkedAt`), and messages go to an outbox instead of the peer's inbox.

- [ ] **Step 1: Write the code.** Add to `Console`:

```c
    /* Network cable (spec "Link cable"): bytes, not bits. */
    bool network;
    struct Msg { uint8_t type, byte; long long t0; } inbox[1024], outbox[1024];
    int inHead, inCount, outCount;
    struct Serial { long long t; uint8_t sc, sb; } hist[64];
    int histHead, histCount;
    bool starting, stalled, follows;
    int bitsIn;
    uint8_t reply;
    long long peerTime, timeSent, frameStart;
    bool inFrame;
```

Then the functions:

```c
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
    if (type == MSG_TIME && c->outCount && c->outbox[c->outCount - 1].type == MSG_TIME) {
        c->outbox[c->outCount - 1].t0 = t;
        return;
    }
    if (c->outCount == 1024) return; /* Java takes the outbox every frame and whenever blocked: cannot fill */
    c->outbox[c->outCount++] = (struct Msg) {type, byte, t};
    c->timeSent = t;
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
    send(c, MSG_TRANSFER, GB_safe_read_memory(gb, 0xFF01));
}

static bool cableBitEnd(GB_gameboy_t *gb) {
    Console *c = GB_get_user_data(gb);
    bool bit = c->reply >> (7 - c->bitsIn) & 1;
    if (++c->bitsIn == 8) remember(c, GB_safe_read_memory(gb, 0xFF02) & 0x83, GB_safe_read_memory(gb, 0xFF01));
    return bit;
}

/* Rule 2: a TRANSFER is answered from the receiver's state at t0. Returns false to wait (its time is before t0). */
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

JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_cablePlug(JNIEnv *env, jclass cls, jlong h) {
    Console *c = of(h);
    GB_set_write_memory_callback(c->gb, cableWrite);
    GB_set_serial_transfer_bit_start_callback(c->gb, cableBitStart);
    GB_set_serial_transfer_bit_end_callback(c->gb, cableBitEnd);
    c->network = true;
    c->linkedAt = c->ticks;
    c->inHead = c->inCount = c->outCount = c->histHead = c->histCount = 0;
    c->starting = c->stalled = c->follows = c->inFrame = false;
    c->peerTime = c->timeSent = 0;
    remember(c, GB_safe_read_memory(c->gb, 0xFF02) & 0x83, GB_safe_read_memory(c->gb, 0xFF01));
}

JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_cablePut(JNIEnv *env, jclass cls, jlong h, jbyteArray messages) {
    Console *c = of(h);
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

/* Rule 3: a follower runs only up to the peer's last known time. */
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

JNIEXPORT jbyteArray JNICALL Java_dev_pppp_emulator_SameBoy_cableTake(JNIEnv *env, jclass cls, jlong h) {
    Console *c = of(h);
    if (!c->outCount) return NULL;
    jbyteArray out = (*env)->NewByteArray(env, c->outCount * 10);
    jbyte buf[10];
    for (int i = 0; i < c->outCount; i++) {
        struct Msg m = c->outbox[i];
        buf[0] = m.type;
        buf[1] = m.byte;
        for (int k = 0; k < 8; k++) buf[2 + k] = (jbyte) (m.t0 >> (56 - 8 * k));
        (*env)->SetByteArrayRegion(env, out, i * 10, 10, buf);
    }
    c->outCount = 0;
    return out;
}

JNIEXPORT void JNICALL Java_dev_pppp_emulator_SameBoy_cableCut(JNIEnv *env, jclass cls, jlong h) {
    Console *c = of(h);
    if (c->stalled) {
        c->reply = 0xFF; /* no Game Boy at the other end */
        c->stalled = false;
    }
    c->network = false;
    c->follows = false;
    printerIn(c);
}
```

`printerIn` must also clear the write callback the cable set: check that it calls `GB_set_write_memory_callback(c->gb, onWrite)`; if not, add it. In `Java_dev_pppp_emulator_SameBoy_unlink`, when `c->network`, call the body of `cableCut`. `SameBoy.java`:

```java
    /** Network link cable (bytes over the worker sockets, sameboy_jni.c "Network cable"). Console thread only. */
    static native void cablePlug(long h);

    static native void cablePut(long h, byte[] messages);

    /** Runs the current frame on; false when blocked waiting for the peer (call again after cablePut). */
    static native boolean cableRunFrame(long h);

    static native byte[] cableTake(long h);

    static native void cableCut(long h);
```

- [ ] **Step 2: Build** — `cd backend/pppp-emulator/native && ./build.sh`; Expected: no warnings from our file (`-Wall` output empty for sameboy_jni.c).
- [ ] **Step 3: Commit** — `git commit -am "sameboy_jni: network link cable (bytes, BGB's model)"` (tested in Task 11).

### Task 11: `EmulatorHost` drives the network cable; `NetworkCableTest`

**Files:**
- Modify: `backend/pppp-emulator/src/main/java/dev/pppp/emulator/EmulatorHost.java`
- Create: `backend/pppp-core/src/test/java/dev/pppp/service/game/NetworkCableTest.java`

**Interfaces:**
- Consumes: Task 10's natives.
- Produces:
  - `void plugNetwork(Consumer<byte[]> out, Runnable cut)`: speed 1x, `cablePlug`; `out` gets each batch of messages to send (on the console thread: must not block); `cut` runs once when the peer has been silent for `CABLE_TIMEOUT` (5 s) while this console waited.
  - `void cableReceive(byte[] messages)`: any thread; queued, put on the console thread.
  - `isLinked()` true while a network cable is in; `unlink(host)` pulls it.

- [ ] **Step 1: Failing test.** Port `docs/superpowers/experiments/LinkTradeExperimentTest.java.txt` to real threads: `powerOn` instead of `powerOnManual`, time in sleeps (`tap`: hold 100 ms, release 400 ms; "advance(n)" becomes `Thread.sleep(n * 17)`), and instead of `EmulatorHost.link(a, b)`:

```java
/** A cable between a and b with this one-way delay (ms), as two workers and the brain would carry it. */
private static ScheduledExecutorService wire(EmulatorHost a, EmulatorHost b, long delayMs) {
    ScheduledExecutorService net = Executors.newSingleThreadScheduledExecutor(); // one thread: order kept
    a.plugNetwork(m -> net.schedule(() -> b.cableReceive(m), delayMs, TimeUnit.MILLISECONDS), () -> {});
    b.plugNetwork(m -> net.schedule(() -> a.cableReceive(m), delayMs, TimeUnit.MILLISECONDS), () -> {});
    return net;
}
```

Keep the experiment's `-Dusers` pairs as cases: Crystal x Crystal, Crystal x Silver, Gold x Silver (`user:cartridge[:sav]`, the lone-Pokémon gift, the opened Cable Club, the identity check `has`). Parameterise with `@ParameterizedTest @ValueSource(longs = {0, 1, 2, 5})` for both `trade` and `battle` (the experiment's battle case: each sees the other's fighter as the other has it, never out of step for 10 s, HP changes seen in step, results complementary). Keep its `pret` addresses and comments.

Add the timeout case:

```java
@Test
void aSilentPeerUnplugsTheCable() throws Exception {
    EmulatorHost a = bootTo("TRADE"); // the experiment's boot(), parked at the Center
    AtomicBoolean cut = new AtomicBoolean();
    a.plugNetwork(m -> {}, () -> cut.set(true)); // nothing ever answers
    // walk in and talk to the receptionist as the experiment does until a transfer starts, then:
    await().atMost(Duration.ofSeconds(15)).untilTrue(cut);
    assertThat(a.isLinked()).isFalse();
    assertThat(a.status().paused()).isFalse(); // the console runs on
}
```

- [ ] **Step 2: Run** — `mvn -q -pl pppp-core -am test -Dtest=NetworkCableTest`; Expected: compile error (`plugNetwork` undefined).
- [ ] **Step 3: Implement** in `EmulatorHost`:

```java
    // Network cable: messages to and from a peer on another worker (sameboy_jni.c "Network cable").
    private static final long CABLE_TIMEOUT = 5_000_000_000L;
    private volatile Consumer<byte[]> cableOut;
    private Runnable cableCut;
    private final BlockingQueue<byte[]> cableIn = new LinkedBlockingQueue<>();

    /** Plugs a network cable: out sends each batch of messages to the peer; cut runs if the peer goes silent. */
    public void plugNetwork(Consumer<byte[]> out, Runnable cut) {
        call(() -> {
            if (peer != null || cableOut != null) throw new IllegalStateException("Console is already linked");
            speed = 1.0;
            cableIn.clear();
            SameBoy.cablePlug(h);
            cableCut = cut;
            cableOut = out;
            return null;
        });
    }

    /** Messages from the peer, from any thread. */
    public void cableReceive(byte[] messages) {
        if (cableOut != null) cableIn.add(messages);
    }

    /** One frame on the network cable: waits (running tasks) while the peer is behind or a byte is on its way. */
    private void cabledFrame() throws InterruptedException {
        long waitingSince = 0;
        for (;;) {
            for (byte[] m; (m = cableIn.poll()) != null; ) SameBoy.cablePut(h, m);
            boolean done = SameBoy.cableRunFrame(h);
            byte[] out = SameBoy.cableTake(h);
            if (out != null) cableOut.accept(out);
            if (done) return;
            if (waitingSince == 0) waitingSince = System.nanoTime();
            if (System.nanoTime() - waitingSince > CABLE_TIMEOUT) {
                log.warn("Network cable: the peer went silent, unplugging");
                dropNetwork();
                return;
            }
            byte[] m = cableIn.poll(5, TimeUnit.MILLISECONDS);
            if (m != null) {
                SameBoy.cablePut(h, m);
                waitingSince = 0;
            }
            for (Runnable task; (task = tasks.poll()) != null; ) task.run();
        }
    }

    private void dropNetwork() {
        SameBoy.cableCut(h);
        cableOut = null;
        Runnable cut = cableCut;
        cableCut = null;
        if (cut != null) cut.run();
    }
```

In `step()`: `if (cableOut != null) { beginFrame(); cabledFrame(); } else if (f == null) { ... }` (declare `throws InterruptedException`; `loop()` already catches it). In `unlink(host)`: `if (host.cableOut != null) { host.call(() -> { SameBoy.cableCut(host.h); host.cableOut = null; host.cableCut = null; return null; }); return; }` before the lockstep path (`cut` is not run on a deliberate unlink). `isLinked()`: `return peer != null || cableOut != null;`.

- [ ] **Step 4: Run** — Expected: PASS at 0, 1, 2 and 5 ms (trade and battle), and the timeout case. Also `mvn -q -pl pppp-emulator test` (`LinkCableTest`, lockstep, unchanged).
- [ ] **Step 5: Handshake without drift.** The lockstep cable needed `DRIFT_PPM` for the handshake; this cable has none. If any trade case above times out in the room before the exchange, rerun that case 3 times: real threads jitter and should connect; if it fails consistently, add a per-console pacing offset (b's frame time 1000 ppm longer: `deadline += FRAME_NANOS * 1.001` for the second plugged end) and note it in the spec.
- [ ] **Step 6: Commit** — `git add -A && git commit -m "EmulatorHost: network link cable; NetworkCableTest (trade and battle, 0-5 ms)"`

### Task 12: Link across workers

**Files:**
- Modify: `PlayerConsoles.java`, `WorkerOps.java`, `WorkerClient.java`, `WorkerHub.java`, `ConsoleRouter.java`
- Create: `backend/pppp-app/src/test/java/dev/pppp/realtime/CrossWorkerLinkTest.java`

**Interfaces:**
- Produces:
  - `PlayerConsoles.cableEnd(String user)` -> `CableEnd(String sprite, String color, String cartridgeId)`: what the other end needs to draw this player (today's `cableSprite(user, c)` and `players.spriteColor(user)`).
  - `PlayerConsoles.plugNetwork(String user, String peer, CableEnd peerEnd, Consumer<byte[]> out)`: the half of today's `link` for one end: patch the friend (`PlayerSprites.cableFriend`, `PlayerPic.linkOpponent` with `peerEnd`), `host.plugNetwork(out, () -> cut.accept(user))`, `links.put(user, peer)`, `speeds.remove(user)`. `unlink(user)` on a network end unplugs only this end and parks it.
  - `PlayerConsoles.cableReceive(String user, byte[] messages)`.
  - `PlayerConsoles.onCut(Consumer<String> listener)`: the peer went silent.
  - Ops `cableEnd`, `plugNetwork {peer, sprite, color, cartridge}`; note `cut`; binary kind `CABLE`.
  - `ConsoleRouter.link(a, b)`: same worker (or role `all`): op `link` as today. Different workers: `cableEnd` from each, then `plugNetwork` on each with the other's end; `links` (brain-side map user -> peer) for the relay. `unlink(user)`: op `unlink` on both ends' workers.
  - `WorkerHub` on binary `CABLE` from user u: `peer = router.peerOf(u)`; forward `Wire.binary(CABLE, peer, payload)` to `router.worker(peer)`'s session unchanged. On the worker, binary `CABLE` for user p: `consoles.cableReceive(p, payload)`.
  - `note cut` on the brain: `LinkService` ends that session as when a console goes away (find the method `LinkService` uses for "a player with no tab open for 60 s leaves" and call it with the reason "The cable was cut").

- [ ] **Step 1: Failing test**: brain + two worker contexts (`w1`, `w2`) as in `WorkerSocketTest`; two players with Crystal saves from `data/` (as `PokecenterDigTest` picks them); place player A on w1 and B on w2 (`router.place` before `open`); challenge and accept through `LinkService`; then the same walk as `NetworkCableTest.trade` driven by `router.call(user, "hold", ...)`; assert both reach `TRADE_CENTER` (`router.call(user, "dig.map", ...)`) and each sees the other's party (`readBytes` 0xD280 on each = the other's 0xDCD7, as the experiment checks).
- [ ] **Step 2: Run** — `mvn -q -pl pppp-app -am test -Dtest=CrossWorkerLinkTest`; Expected: FAIL at accept ("Both consoles must be open to link": `link` looks only at one worker).
- [ ] **Step 3: Implement** the interfaces above. Refactor `PlayerConsoles.link(a, b)` to call the same per-end patch helper `plugNetwork` uses, so the friend sprite code exists once.
- [ ] **Step 4: Run** — Expected: PASS; then `mvn -q test`.
- [ ] **Step 5: Commit** — `git commit -am "Link cable across workers: the network cable relayed by the brain"`

---

## Phase 3: five workers

### Task 13: Placement by load, the per-worker cap

**Files:**
- Modify: `ConsoleRouter.java`, `WorkerHub.java`, `WorkerClient.java`
- Test: `backend/pppp-core/src/test/java/dev/pppp/service/worker/PlacementTest.java`

**Interfaces:**
- Produces: `ConsoleRouter.choose()` -> worker name: among workers with `awake < cap`, fewest awake, ties to the higher mean measured speed; none -> `ConsolesFullException`. `note load` every 5 s from each worker: `{awake: [users], speeds: {user: measured}, timing: Timing sums}`. `note hello` with a user already placed on another live worker: send `close` for that user to the newer worker.

- [ ] **Step 1: Failing test** (pure, no sockets: feed `router.hello(...)` and `router.load(...)` directly):

```java
@Test
void leastLoadedWorkerUnderItsCapWins() {
    ConsoleRouter r = routerWithTransport(); // a transport that records calls and answers ok
    r.hello("w1", 6, List.of("a", "b"));
    r.hello("w2", 6, List.of("c"));
    r.open("d");
    assertThat(r.worker("d")).isEqualTo("w2");
}

@Test
void fullEverywhereIs4429() {
    ConsoleRouter r = routerWithTransport();
    r.hello("w1", 1, List.of("a"));
    assertThatThrownBy(() -> r.open("b")).isInstanceOf(ConsolesFullException.class);
}

@Test
void aWorkerLeavingUnplacesItsPlayers() {
    ConsoleRouter r = routerWithTransport();
    r.hello("w1", 6, List.of("a"));
    r.gone("w1");
    assertThat(r.worker("a")).isNull();
}
```

- [ ] **Step 2–4**: implement, run `mvn -q -pl pppp-core test -Dtest=PlacementTest`, PASS.
- [ ] **Step 5: Commit** — `git commit -am "Placement: least loaded worker under its cap"`

### Task 14: Failure paths

**Files:**
- Modify: `WorkerHub.java`, `ScreenWebSocketHandler.java`, `WatchWebSocketHandler.java`, `frontend/src/lib/components/GameScreen.svelte` (only the close-code branch: 4503 behaves as 4429, text "Game Boy restarting…")
- Test: `WorkerSocketTest` (add)

- [ ] **Step 1: Failing test**: stop the worker context while a `/ws/screen` client is open; assert the client gets close code 4503 within 5 s, and a link session with a player on that worker ends (`LINK_SESSION` status ENDED on `/ws/events`).
- [ ] **Step 2–4**: `WorkerHub.afterConnectionClosed` -> `router.gone(name)` -> for each of its users the router's `away` listeners with reason `restarting` -> screen handlers close 4503; `LinkService` ends their sessions. Frontend: in GameScreen's close handler, treat 4503 like 4429 with its own message. Run `mvn -q test` and `cd frontend && npm run check && npm test`.
- [ ] **Step 5: Commit** — `git commit -am "A worker going away: 4503, link sessions end, the next open boots elsewhere"`

### Task 15: Five workers in the chart, metrics

**Files:**
- Modify: `backend/chart/templates/worker.yaml`, `backend/chart/values.yaml`, `backend/pppp-app/src/main/java/dev/pppp/config/GameMetrics.java`

- [ ] **Step 1**: `worker.yaml`: replace the `nodeSelector` with required pod anti-affinity on `kubernetes.io/hostname` (`labelSelector: app: ppppv2-worker`); `values.yaml` `workers.replicas: 5`, `consoles.max: 6`.
- [ ] **Step 2**: `GameMetrics`: `pppp_workers{state="up"}` (= `hub.workers().size()`), `pppp_consoles{worker}` from the router's load; the existing console gauges from the merged `load` notes. Test: the existing `GameMetricsTest` (if present) plus one assertion for `pppp_workers`.
- [ ] **Step 3**: `helm template backend/chart --set workers.enabled=true | grep -A3 podAntiAffinity` shows the rule; `mvn -q test` passes.
- [ ] **Step 4**: Update CLAUDE.md's Status (a "Done: console workers" bullet: roles, the socket, the network cable and its three rules, placement) and the Local run section (the two-process run from Task 9).
- [ ] **Step 5: Commit** — `git commit -am "Five workers: anti-affinity, per-worker cap, worker metrics"`

---

## Self-Review

- Spec coverage: roles (T1, T4), worker socket incl. binary frames and timeouts (T2, T4, T5), Ghosts (T7), state table: PlayerConsoles (T4/T6), ProgressTracker caches (T8), Replays/Printouts/AaaaCalls stay on the worker (T6 note); placement (T13); link cable: same worker lockstep (T6 `link` op), network cable rules 1-3 (T10), where it runs (T11, T12); failures: worker drop (T14), brain restart (T4 reconnect backoff; consoles count as unwatched through the existing `unwatched` sweep, since `watching` is cleared on reconnect: add `watching` reset in `WorkerClient` on open), duplicate placement (T13); deploy (T9, T15); tests: WorkerSocketTest (T4-T6, T14), GhostsRelayTest as GhostsTest cases (T7), NetworkCableTest (T11), CrossWorkerLinkTest (T12), PlacementTest (T13).
- Names used across tasks: `ConsoleRouter.call/status/link/unlink/worker/place/unplace/gone/hello/load/choose/peerOf`, `Wire.Call/Reply/Note/Binary/FRAME/AUDIO/CABLE`, `EmulatorHost.plugNetwork/cableReceive`, `PlayerConsoles.cableEnd/plugNetwork/cableReceive/onCut`, `SameBoy.cablePlug/cablePut/cableRunFrame/cableTake/cableCut`.
