<!-- D-pad, A/B, Start/Select. Keys and fingers hold buttons down on the player's own console over /ws/input
     (#lib/input.ts) until let go; a click without a pointer, or a closed socket, sends one press (POST /me/inputs). Keys:
     with the player's own key bindings (Settings in the account menu; arrows + Z/X by default). Controllers (Gamepad
     API, read every animation frame while one is plugged in) with the bindings from Settings (#lib/pad.svelte.ts). -->
<script lang="ts">
	import { buzz } from '#lib/buzz.svelte.ts';
	import { api, ApiError } from '#lib/api.ts';
	import { keyToButton, padButtons, type Binding, type Button } from '#lib/play.ts';
	import { pad } from '#lib/pad.svelte.ts';
	import { sendKey, useInput } from '#lib/input.ts';
	import { SvelteSet } from 'svelte/reactivity';
	import { keys, loadKeys } from '#lib/keys.svelte.ts';
	$effect(() => void loadKeys());
	// aria-keyshortcuts names (KeyboardEvent.key, Space for " ").
	const shortcut = (b: Button) => (keys.bindings[b] === ' ' ? 'Space' : keys.bindings[b]);
	import { shellVars } from '#lib/shells.ts';
	import { currentShell } from '#lib/shell.svelte.ts';
	import ShellPicker from './ShellPicker.svelte';
	import { konamiPress } from '#lib/konami.svelte.ts';
	import { controls, setControlsLow } from '#lib/controls.svelte.ts';
	import { openComposer } from '#lib/notes.svelte.ts';

	// unread: people's chat messages since Chat was last open (or "@" when one tags the player); a quiet bubble in the
	// corner opens it (onchat).
	// onb: B pressed (it still goes to the game, where B does nothing while free in the overworld).
	let { talk, onb, unread = 0, onchat }: { talk: () => boolean; onb?: () => void; unread?: number | string; onchat?: () => void } = $props();

	// The player's controller shell (colours), remembered in this browser.
	const shell = $derived(currentShell.value);
	const vars = $derived(shellVars(shell));

	let status = $state('');

	let statusError = $state(false);
	let statusTimer: ReturnType<typeof setTimeout> | undefined;
	function say(text: string, error = true) {
		status = text;
		statusError = error;
		clearTimeout(statusTimer);
		statusTimer = setTimeout(() => (status = ''), 3000);
	}

	/** One press (held a few frames, then released): the fallback when the input socket is not open. */
	async function send(command: string) {
		try {
			await api('POST', '/me/inputs', { command, repeat: 1 });
		} catch (e) {
			if (!(e instanceof ApiError)) return say('Network error, try again');
			say(e.status === 400 ? e.detail : `Not sent: ${e.detail}`);
		}
	}

	/*
	 * Held buttons: a key or a finger stays down on the Game Boy until it lets go (sendKey over /ws/input), so
	 * holding a direction walks smoothly. Taps that come as clicks without a pointer (Enter or Space on a focused
	 * pad button) go out as a single press instead.
	 */
	const down = new SvelteSet<Button>();
	$effect(() => useInput());

	// Holding A (nobody nearby) for HOLD_MS while free in the overworld: leave a note on this tile (notes.svelte.ts).
	const HOLD_MS = 700;
	let holdTimer: ReturnType<typeof setTimeout> | undefined;

	function press(b: Button) {
		if (down.has(b)) return;
		if (b === 'a' && talk()) {
			releaseAll();
			return;
		}
		if (b === 'b') onb?.();
		if (b === 'a') {
			clearTimeout(holdTimer);
			holdTimer = setTimeout(() => {
				if (down.has('a')) openComposer().then((opened) => opened && releaseAll());
			}, HOLD_MS);
		}
		down.add(b);
		konamiPress(b);
		if (!sendKey(b, true)) send(b); // socket not open yet: at least a tap
	}

	function release(b: Button) {
		if (b === 'a') clearTimeout(holdTimer);
		if (!down.delete(b)) return;
		sendKey(b, false);
	}

	function releaseAll() {
		for (const b of [...down]) release(b);
	}
	$effect(() => releaseAll); // leaving the page

	// Controllers: what they held at the last reading, pressed and let go as it changes (nothing while Settings
	// listens for a new binding). Fast forward and full screen toggle on their press.
	$effect(() => {
		let held = new Set<Binding>(), frame = 0;
		const read = () => {
			const now = new Set<Binding>();
			if (!pad.listening)
				for (const gp of navigator.getGamepads?.() ?? []) if (gp) padButtons(gp, pad.bindings).forEach((b) => now.add(b));
			for (const b of held) if (!now.has(b) && b !== 'fast' && b !== 'full') release(b);
			for (const b of now) if (!held.has(b)) b === 'fast' ? (pad.fastAt = Date.now()) : b === 'full' ? (pad.fullAt = Date.now()) : press(b);
			held = now;
			frame = requestAnimationFrame(read);
		};
		const start = () => {
			if (!frame) frame = requestAnimationFrame(read);
		};
		if (navigator.getGamepads?.().some(Boolean)) start();
		window.addEventListener('gamepadconnected', start);
		return () => {
			window.removeEventListener('gamepadconnected', start);
			cancelAnimationFrame(frame);
		};
	});

	function onkeydown(e: KeyboardEvent) {
		const b = keyToButton({ key: e.key, ctrlKey: e.ctrlKey, metaKey: e.metaKey, altKey: e.altKey, target: e.target }, keys.bindings);
		if (!b) return;
		e.preventDefault(); // no page scroll, also for the browser's auto-repeat of a held key
		if (!e.repeat) press(b);
	}

	function onkeyup(e: KeyboardEvent) {
		// Let go even if focus moved into a text field meanwhile.
		const b = keyToButton({ key: e.key }, keys.bindings);
		if (b) release(b);
	}

	/** A short buzz for touch presses (Android; ignored where unsupported, e.g. iPhone). */
	function touchBuzz(e: Event) {
		if ((e as PointerEvent).pointerType === 'touch') buzz(12);
	}

	/*
	 * Each finger (or mouse) holds the pad button under it, and slides: moving onto another button lets go of the old
	 * one and presses the new one (right, then down without lifting the finger); off the buttons holds nothing. A
	 * button stays down while any finger is on it. Touch keeps a finger's events on the button it started on, so the
	 * button under it is looked up by position.
	 */
	const fingers = new Map<number, Button | null>();

	function pointerDown(e: PointerEvent, b: Button) {
		if (e.button !== 0) return;
		touchBuzz(e);
		fingers.set(e.pointerId, b);
		press(b);
	}

	function slide(e: PointerEvent) {
		if (!fingers.has(e.pointerId)) return;
		const el = document.elementFromPoint(e.clientX, e.clientY)?.closest<HTMLElement>('[data-button]');
		const b = (el?.dataset.button as Button | undefined) ?? null, was = fingers.get(e.pointerId) ?? null;
		if (b === was) return;
		fingers.set(e.pointerId, b);
		if (was && ![...fingers.values()].includes(was)) release(was);
		if (b) {
			touchBuzz(e);
			press(b);
		}
	}

	function lift(e: PointerEvent) {
		if (!fingers.has(e.pointerId)) return;
		const was = fingers.get(e.pointerId) ?? null;
		fingers.delete(e.pointerId);
		if (was && ![...fingers.values()].includes(was)) release(was);
	}

	const dpad: { b: Button; label: string; path: string; area: string; key: string }[] = [
		{ b: 'up', label: 'Up', path: 'M6 15l6-6 6 6', area: 'up', key: 'ArrowUp' },
		{ b: 'left', label: 'Left', path: 'M15 6l-6 6 6 6', area: 'left', key: 'ArrowLeft' },
		{ b: 'right', label: 'Right', path: 'M9 6l6 6-6 6', area: 'right', key: 'ArrowRight' },
		{ b: 'down', label: 'Down', path: 'M6 9l6 6 6-6', area: 'down', key: 'ArrowDown' }
	];
</script>

<svelte:window {onkeydown} {onkeyup} onblur={() => (fingers.clear(), releaseAll())} onpointermove={slide} onpointerup={lift} onpointercancel={lift} />

<div class="shell" style={vars}>
	<div class="picker-corner"><ShellPicker /></div>
	<p class="pib" aria-hidden="true">Pibtendo</p>
	<div class="row">
		<div class="dpad">
			{#each dpad as d (d.b)}
				<button
					type="button"
					class="dir"
					class:held={down.has(d.b)}
					style:grid-area={d.area}
					aria-label={d.label}
					aria-keyshortcuts={shortcut(d.b)}
					data-button={d.b}
					onpointerdown={(e) => pointerDown(e, d.b)}
					oncontextmenu={(e) => e.preventDefault()}
					onclick={(e) => e.detail === 0 && send(d.b)}
				>
					<svg
						width="22"
						height="22"
						viewBox="0 0 24 24"
						fill="none"
						stroke="currentColor"
						stroke-width="2.5"
						stroke-linecap="round"
						stroke-linejoin="round"
						aria-hidden="true"><path d={d.path}></path></svg
					>
				</button>
			{/each}
			<div class="hub"></div>
		</div>
		<div class="ab">
			<button type="button" class="round pixel b" class:held={down.has('b')} aria-label="B button" aria-keyshortcuts={shortcut('b')} data-button="b" onpointerdown={(e) => pointerDown(e, 'b')}
			oncontextmenu={(e) => e.preventDefault()}
			onclick={(e) => { if (e.detail === 0) { onb?.(); send('b'); } }}
				>B</button
			>
			<button type="button" class="round pixel" class:held={down.has('a')} aria-label="A button" aria-keyshortcuts={shortcut('a')} data-button="a" onpointerdown={(e) => pointerDown(e, 'a')}
			oncontextmenu={(e) => e.preventDefault()}
			onclick={(e) => e.detail === 0 && !talk() && send('a')}
				>A</button
			>
		</div>
	</div>
	<div class="meta">
		<button type="button" class="pill" class:held={down.has('select')} aria-label="Select" aria-keyshortcuts={shortcut('select')} data-button="select" onpointerdown={(e) => pointerDown(e, 'select')}
			oncontextmenu={(e) => e.preventDefault()}
			onclick={(e) => e.detail === 0 && send('select')}
			>SELECT</button
		>
		<button type="button" class="pill" class:held={down.has('start')} aria-label="Start" aria-keyshortcuts={shortcut('start')} data-button="start" onpointerdown={(e) => pointerDown(e, 'start')}
			oncontextmenu={(e) => e.preventDefault()}
			onclick={(e) => e.detail === 0 && send('start')}
			>START</button
		>
	</div>
	<div class="corner">
	<!-- Upright phones: a triangle in the corner moves the controller down to the bottom edge, or back up. -->
	<button
		type="button"
		class="move"
		aria-label={controls.low ? 'Move the controller up' : 'Move the controller down'}
		title={controls.low ? 'Move the controller up' : 'Move the controller down'}
		onclick={() => setControlsLow(!controls.low)}
	>
		<svg viewBox="0 0 12 12" width="12" height="12" fill="currentColor" aria-hidden="true"><path d={controls.low ? 'M6 2l5 8H1z' : 'M6 10L1 2h10z'} /></svg>
	</button>
	{#if unread && onchat}
		<button type="button" class="chat-note" aria-label={unread === '@' ? 'You were mentioned in the chat, open Chat' : `${unread} new chat ${unread === 1 ? 'message' : 'messages'}, open Chat`} title="New in chat" onclick={onchat}>
			<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linejoin="round" aria-hidden="true"><path d="M21 12a8 8 0 0 1-11.6 7.1L4 20l1-4.6A8 8 0 1 1 21 12z" /></svg>
			<span>{typeof unread === 'number' && unread > 9 ? '9+' : unread}</span>
		</button>
	{/if}
	</div>
</div>

<!-- Only a failed press says anything here. Key bindings live in Settings (account menu). -->
<p class="last" role="status" aria-live="polite">
	{#if status}<span class:error={statusError} class:muted={!statusError}>{status}</span>{/if}
</p>

<style>
	.shell {
		position: relative;
		isolation: isolate; /* the board and the plastic below sit under the buttons */
		box-shadow: inset 0 0 0 1px var(--pad-edge);
		border-radius: 16px 16px 48px 16px;
		padding: 24px;
		display: flex;
		flex-direction: column;
		gap: 24px;
	}
	/* The plastic (::after) over the board inside (::before): an opaque shell hides the board, an atomic (see-through)
	   one shows its traces, chip, button membranes and screws, as on a Game Boy Color in Atomic Purple. */
	.shell::before,
	.shell::after {
		content: '';
		position: absolute;
		inset: 0;
		border-radius: inherit;
		pointer-events: none;
	}
	.shell::before {
		z-index: -2;
		opacity: 0.6;
		background:
			radial-gradient(circle at 6% 8%, #c9ccd2 0 2px, #2a2d33 2.5px 4.5px, transparent 5px),
			radial-gradient(circle at 94% 8%, #c9ccd2 0 2px, #2a2d33 2.5px 4.5px, transparent 5px),
			radial-gradient(circle at 6% 92%, #c9ccd2 0 2px, #2a2d33 2.5px 4.5px, transparent 5px),
			radial-gradient(circle at 70% 92%, #c9ccd2 0 2px, #2a2d33 2.5px 4.5px, transparent 5px),
			linear-gradient(#1b1d22, #1b1d22) 47% 12% / 16% 13% no-repeat,
			linear-gradient(#25282e, #25282e) 52% 70% / 26% 6% no-repeat,
			linear-gradient(rgb(28 52 40 / 0.5), rgb(28 52 40 / 0.5)) 30% 20% / 1.5px 55% no-repeat,
			linear-gradient(rgb(28 52 40 / 0.5), rgb(28 52 40 / 0.5)) 30% 75% / 40% 1.5px no-repeat,
			linear-gradient(rgb(28 52 40 / 0.5), rgb(28 52 40 / 0.5)) 62% 25% / 1.5px 50% no-repeat,
			linear-gradient(rgb(28 52 40 / 0.5), rgb(28 52 40 / 0.5)) 80% 60% / 22% 1.5px no-repeat,
			linear-gradient(rgb(28 52 40 / 0.5), rgb(28 52 40 / 0.5)) 12% 55% / 18% 1.5px no-repeat,
			repeating-linear-gradient(90deg, rgb(28 52 40 / 0.18) 0 1px, transparent 1px 41px),
			var(--pcb);
	}
	.shell::after {
		z-index: -1;
		background: var(--shell);
	}
	.row {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 16px;
		padding: 0 8px;
	}
	.dpad {
		position: relative;
		display: grid;
		grid-template-columns: repeat(3, 52px);
		grid-template-rows: repeat(3, 52px);
		grid-template-areas: '. up .' 'left hub right' '. down .';
	}
	/* Atomic shells (--guts 1): the rubber membranes under the D-pad and A/B show through the plastic. */
	.dpad::before,
	.round::before {
		content: '';
		position: absolute;
		border-radius: 50%;
		border: 4px solid rgb(20 24 30 / calc(var(--guts, 0) * 0.45));
		z-index: -1;
		pointer-events: none;
	}
	.dpad::before {
		inset: -10px;
	}
	/* A/B sit in their own (rotated) layer, so their rings are drawn over the plastic: fainter to match. */
	.round::before {
		inset: -7px;
		border-color: rgb(20 24 30 / calc(var(--guts, 0) * 0.22));
	}
	.hub {
		grid-area: hub;
		background: var(--dpad);
	}
	button {
		border: none;
		touch-action: none; /* a finger sliding between buttons is ours, not a page pan (that would cancel the press) */
		-webkit-tap-highlight-color: transparent;
		user-select: none;
	}
	button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.dir {
		-webkit-touch-callout: none; /* no long-press menu while holding a direction */
		background: var(--dpad);
		color: var(--dpad-ink);
		border-radius: 6px;
		display: flex;
		align-items: center;
		justify-content: center;
		padding: 0;
	}
	.dir:active,
	.round:active,
	.pill:active,
	.held {
		filter: brightness(0.8);
	}
	.ab {
		display: flex;
		gap: 16px;
		align-items: center;
		transform: rotate(-20deg);
	}
	.round {
		position: relative;
		width: 64px;
		height: 64px;
		border-radius: 50%;
		background: var(--ab);
		color: var(--ab-ink);
		font-size: 14px;
	}
	.round.b {
		margin-top: 28px;
	}
	.meta {
		display: flex;
		gap: 16px;
		justify-content: center;
	}
	.pill {
		min-width: 88px;
		height: 44px;
		border-radius: 22px;
		background: var(--pill);
		color: var(--pill-ink);
		font-size: 12px;
		font-weight: 700;
		letter-spacing: 0.08em;
	}
	/* The Pibtendo oval from the sign-in handheld, embossed in the shell's own colour. */
	/* Floats in the shell's top padding, between the d-pad and A/B: adds no height to the pad. */
	.pib {
		position: absolute;
		top: 8px;
		left: 50%;
		translate: -50% 0;
		margin: 0;
		padding: 2px 10px;
		border-radius: 999px;
		--emboss: color-mix(in oklab, var(--shell), black 28%);
		--emboss-hi: color-mix(in oklab, var(--shell), white 40%);
		border: 2px solid var(--emboss);
		box-shadow:
			0 1px 0 0 var(--emboss-hi),
			inset 0 1px 0 0 var(--emboss-hi);
		font: italic 800 11px/1 var(--body-font);
		letter-spacing: 0.01em;
		color: var(--emboss);
		text-shadow: 0 1px 0 var(--emboss-hi);
		user-select: none;
	}
	@media (orientation: landscape) and (max-height: 520px) {
		.pib {
			display: none; /* the pad is split around the screen there */
		}
	}
	.corner {
		position: absolute;
		left: 10px;
		bottom: 10px;
		z-index: 5;
		display: flex;
		align-items: center;
		gap: 2px;
	}
	/* Moulded into the plastic like the triangle: the shell's own colour, darker, and a small count. */
	.chat-note {
		display: flex;
		align-items: center;
		gap: 3px;
		height: 24px;
		padding: 0 7px;
		border: none;
		border-radius: 12px;
		background: color-mix(in oklab, var(--shell), black 14%);
		box-shadow: inset 0 1px 2px rgb(0 0 0 / 0.25);
		color: color-mix(in oklab, var(--shell), white 70%);
		font: 800 11px/1 var(--body-font);
		cursor: pointer;
		animation: chat-note-in 0.3s ease-out;
	}
	.chat-note:hover {
		background: color-mix(in oklab, var(--shell), black 24%);
	}
	@keyframes chat-note-in {
		from {
			opacity: 0;
			scale: 0.6;
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.chat-note {
			animation: none;
		}
	}
	.move {
		display: none;
		width: 32px;
		height: 32px;
		align-items: center;
		justify-content: center;
		padding: 0;
		border-radius: 50%;
		background: transparent;
		color: color-mix(in oklab, var(--shell), black 32%);
	}
	@media (max-width: 760px) and (orientation: portrait) {
		.move {
			display: flex;
		}
	}
	.picker-corner {
		position: absolute;
		top: 10px;
		right: 12px;
		z-index: 5;
	}
	.last {
		margin: 0;
		min-height: 0;
		text-align: center;
		font-size: 12px;
	}
	.last:empty {
		display: none;
	}
	.muted {
		color: var(--muted);
	}
	.error {
		color: var(--danger);
		font-weight: 600;
	}
	@media (max-width: 400px) {
		.shell {
			padding: 16px 12px;
		}
		.row {
			padding: 0;
			gap: 8px;
		}
		.dpad {
			grid-template-columns: repeat(3, 46px);
			grid-template-rows: repeat(3, 46px);
		}
		.round {
			width: 56px;
			height: 56px;
		}
		.ab {
			gap: 10px;
		}
	}
	/* Short phones: a tighter pad so it fits under the screen without scrolling. */
	@media (max-width: 760px) and (max-height: 760px) {
		.shell {
			padding: 14px 12px;
			gap: 12px;
		}
		.dpad {
			grid-template-columns: repeat(3, 44px);
			grid-template-rows: repeat(3, 44px);
		}
		.round {
			width: 52px;
			height: 52px;
		}
		.pill {
			height: 36px;
		}
	}
</style>
