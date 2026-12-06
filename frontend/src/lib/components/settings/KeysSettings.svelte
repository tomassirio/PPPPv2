<!-- Settings › Controller: the keyboard (computers only; Arrows, WASD or Custom: click a button's key, press the new
     one; a key already in use swaps over; a little keyboard shows what does what; Escape cancels a change, then
     closes) and gamepads (ControllerSettings, every device). The dialog hands its keydown to handleKey. -->
<script lang="ts">
	import { KEY_BINDINGS, keyName, PRESETS, rebind, RESERVED_KEYS, type Bindings, type KeyBinding } from '#lib/play.ts';
	import { keys, loadKeys, setBindings } from '#lib/keys.svelte.ts';
	import { pad } from '#lib/pad.svelte.ts';
	import ControllerSettings from '../ControllerSettings.svelte';

	let { open }: { open: boolean } = $props();

	const LABELS: Record<KeyBinding, string> = { up: 'Up', down: 'Down', left: 'Left', right: 'Right', a: 'A', b: 'B', start: 'Start', select: 'Select', fast: 'Fast forward', full: 'Full screen', chat: 'Write a message', scores: 'Scoreboard', activity: 'Activity', chatTab: 'Chat' };
	const LAYOUTS: { id: keyof typeof PRESETS; label: string }[] = [
		{ id: 'arrows', label: 'Arrows' },
		{ id: 'wasd', label: 'WASD' }
	];
	/** What each pad button is called on its key in the drawing. */
	const TAGS: Record<KeyBinding, string> = { up: '▲', down: '▼', left: '◀', right: '▶', a: 'A', b: 'B', start: 'START', select: 'SEL', fast: 'FAST', full: 'FULL', chat: 'MSG', scores: 'SCORE', activity: 'FEED', chatTab: 'CHAT' };
	/** The keyboard drawn: rows of [key as stored, label, width in key units]. */
	type Cap = [string, string, number];
	const k = (keys: string): Cap[] => [...keys].map((c) => [c, c.toUpperCase(), 1]);
	const ROWS: Cap[][] = [
		k('1234567890'),
		[['Tab', 'Tab', 1.5], ...k('qwertyuiop')],
		[['CapsLock', 'Caps', 1.75], ...k('asdfghjkl'), ['Enter', 'Enter', 1.75]],
		[['Shift', 'Shift', 2.25], ...k('zxcvbnm,.'), ['/', '/', 1]],
		[['Control', 'Ctrl', 1.5], ['Alt', 'Alt', 1.25], [' ', 'Space', 5.5], ['Backspace', '⌫', 1.75]]
	];
	const ARROWS: [string, string, number, number][] = [
		['ArrowUp', '↑', 2, 1],
		['ArrowLeft', '←', 1, 2],
		['ArrowDown', '↓', 2, 2],
		['ArrowRight', '→', 3, 2]
	];
	const byKey = $derived(Object.fromEntries(KEY_BINDINGS.filter((b) => keys.bindings[b]).map((b) => [keys.bindings[b], b])) as Record<string, KeyBinding>);
	const drawn = new Set([...ROWS.flat().map((c) => c[0]), ...ARROWS.map((a) => a[0])]);
	const offKeyboard = $derived(KEY_BINDINGS.filter((b) => keys.bindings[b] && !drawn.has(keys.bindings[b]!)));
	let custom = $state(false);
	// Keyboard or Controller (computers only; touch screens get the gamepads alone).
	const touch = typeof matchMedia !== 'undefined' && matchMedia('(hover: none) and (pointer: coarse)').matches;
	let inputTab = $state<'keys' | 'pad'>(touch ? 'pad' : 'keys');
	let listening = $state<KeyBinding | null>(null);
	let note = $state('');

	$effect(() => {
		if (open) void loadKeys();
		else {
			listening = null;
			note = '';
			custom = false;
		}
	});

	/** The dialog must not close on Escape while a key or a gamepad button waits to be picked. */
	export const busy = () => !!listening || pad.listening;

	const same = (a: Bindings, b: Bindings) => KEY_BINDINGS.every((k) => (a[k] ?? null) === (b[k] ?? null));
	const preset = $derived(LAYOUTS.find((l) => same(keys.bindings, PRESETS[l.id]))?.id ?? null);
	const layout = $derived(custom || !preset ? 'custom' : preset);

	function usePreset(id: keyof typeof PRESETS) {
		custom = false;
		setBindings({ ...PRESETS[id] });
		listening = null;
		note = '';
	}

	function listen(b: KeyBinding) {
		listening = listening === b ? null : b;
		note = listening ? `Press the key for ${LABELS[b]}. Escape cancels.` : '';
	}

	export function handleKey(e: KeyboardEvent) {
		if (!listening) return;
		if (e.key === 'Escape') {
			e.preventDefault(); // cancel the change, not the dialog
			listening = null;
			note = '';
			return;
		}
		if (RESERVED_KEYS.includes(e.key) || e.ctrlKey || e.metaKey || e.altKey) {
			note = `${e.key} can't be used. Press another key.`;
			e.preventDefault();
			return;
		}
		e.preventDefault();
		const b = listening;
		const { bindings, swapped } = rebind(keys.bindings, b, e.key);
		void setBindings(bindings);
		custom = true;
		listening = null;
		note = swapped
			? `${LABELS[b]} is now ${keyName(bindings[b])}; ${LABELS[swapped]} took ${keyName(bindings[swapped])}.`
			: `${LABELS[b]} is now ${keyName(bindings[b])}.`;
	}
</script>

<div class="input-tabs" role="tablist" aria-label="Controls">
	<button type="button" role="tab" aria-selected={inputTab === 'keys'} onclick={() => (inputTab = 'keys')}>
		<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
			><rect x="2" y="6" width="20" height="12" rx="2" /><path d="M6 10h.01M10 10h.01M14 10h.01M18 10h.01M7 14h10" /></svg
		>Keyboard
	</button>
	<button type="button" role="tab" aria-selected={inputTab === 'pad'} onclick={() => (inputTab = 'pad')}>
		<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
			><path d="M6 11h4M8 9v4M15 12h.01M18 10h.01" /><path d="M17.3 5H6.7a4 4 0 0 0-4 3.6l-.7 6.2A3 3 0 0 0 5 18c1 0 1.5-.5 2-1l1.4-1.4A2 2 0 0 1 9.8 15h4.4a2 2 0 0 1 1.4.6L17 17c.5.5 1 1 2 1a3 3 0 0 0 3-3.2l-.7-6.2A4 4 0 0 0 17.3 5z" /></svg
		>Controller
	</button>
</div>

{#if inputTab === 'pad'}
	<div class="pad-settings"><ControllerSettings {open} labels={LABELS} /></div>
{/if}

<section class="keys-section" class:tab-off={inputTab !== 'keys'} aria-labelledby="keys-h">
	<h3 id="keys-h" class="sr">Keyboard</h3>
	<div class="layouts" role="group" aria-label="Layout">
		{#each LAYOUTS as l (l.id)}
			<button type="button" aria-pressed={layout === l.id} onclick={() => usePreset(l.id)}>{l.label}</button>
		{/each}
		<button type="button" aria-pressed={layout === 'custom'} onclick={() => (custom = true)}>Custom</button>
	</div>

	<!-- The keyboard, the keys in use lit and tagged with their pad button. -->
	<div class="kb" aria-hidden="true">
		<div class="main">
			{#each ROWS as row, r (r)}
				<div class="row">
					{#each row as [key, label, w] (key)}
						{@const b = byKey[key]}
						<span class="cap" class:on={b} class:wait={b && listening === b} style:flex-grow={w}
							>{#if b}<i>{TAGS[b]}</i>{/if}<span>{label}</span></span
						>
					{/each}
				</div>
			{/each}
		</div>
		<div class="arrows">
			{#each ARROWS as [key, label, x, y] (key)}
				{@const b = byKey[key]}
				<span class="cap" class:on={b} class:wait={b && listening === b} style:grid-column={x} style:grid-row={y}
					>{#if b}<i>{TAGS[b]}</i>{/if}<span>{label}</span></span
				>
			{/each}
		</div>
	</div>
	{#if offKeyboard.length}
		<p class="off">Also: {offKeyboard.map((b) => `${TAGS[b]} ${keyName(keys.bindings[b])}`).join(' · ')}</p>
	{/if}

	{#if layout === 'custom'}
		<ul class="binds">
			{#each KEY_BINDINGS as b (b)}
				<li>
					<span>{LABELS[b]}</span>
					<button
						type="button"
						class="key"
						class:listening={listening === b}
						aria-label="{LABELS[b]}: {keyName(keys.bindings[b])}. Change"
						onclick={() => listen(b)}>{listening === b ? 'Press a key…' : keyName(keys.bindings[b])}</button
					>
				</li>
			{/each}
		</ul>
	{:else}
		<p class="sr">
			{KEY_BINDINGS.map((b) => `${LABELS[b]}: ${keyName(keys.bindings[b])}`).join(', ')}
		</p>
	{/if}
	<p class="note" role="status" aria-live="polite">{keys.error || note || layout === 'custom' ? 'Click a key to change it. Saved to your account.' : 'Saved to your account.'}</p>
</section>

<style>
	.keys-section.tab-off {
		display: none;
	}
	.input-tabs {
		display: flex;
		gap: 4px;
		margin: 4px 0 14px;
		padding: 4px;
		border-radius: 12px;
		background: var(--sunk);
		border: 1px solid var(--border);
	}
	.input-tabs button {
		flex: 1;
		display: inline-flex;
		align-items: center;
		justify-content: center;
		gap: 8px;
		height: 36px;
		border: none;
		border-radius: 9px;
		background: none;
		color: var(--muted);
		font: 700 14px var(--body-font, inherit);
		cursor: pointer;
	}
	.input-tabs button[aria-selected='true'] {
		background: var(--panel);
		color: var(--text);
		box-shadow: 0 1px 3px rgb(0 0 0 / 0.25);
	}
	.input-tabs button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	/* Touch screens: the gamepads alone, no tab bar, no keyboard. */
	@media (hover: none) and (pointer: coarse) {
		.keys-section,
		.input-tabs {
			display: none;
		}
	}
	h3 {
		margin: 0 0 10px;
		font-size: 12px;
		font-weight: 600;
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
	}
	button {
		font: inherit;
		color: inherit;
		cursor: pointer;
	}
	button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.layouts {
		display: grid;
		grid-template-columns: 1fr 1fr 1fr;
		gap: 8px;
	}
	.layouts button {
		height: 36px;
		border-radius: 8px;
		border: 1px solid var(--border-strong);
		background: none;
		font-size: 13px;
		font-weight: 600;
	}
	.layouts button[aria-pressed='true'] {
		border-color: var(--accent-text);
		color: var(--accent-text);
		background: var(--accent-tint, var(--sunk));
	}
	/* The keyboard drawing. */
	.kb {
		margin-top: 14px;
		display: flex;
		gap: 10px;
		align-items: flex-end;
		padding: 10px;
		border-radius: 10px;
		background: var(--sunk);
		border: 1px solid var(--border);
	}
	.main {
		flex: 1;
		display: flex;
		flex-direction: column;
		gap: 3px;
		min-width: 0;
	}
	.row {
		display: flex;
		gap: 3px;
	}
	.arrows {
		display: grid;
		grid-template-columns: repeat(3, 26px);
		grid-template-rows: repeat(2, 26px);
		gap: 3px;
	}
	.cap {
		position: relative;
		flex: 1 1 0;
		min-width: 0;
		height: 26px;
		display: flex;
		align-items: flex-end;
		justify-content: center;
		padding-bottom: 3px;
		box-sizing: border-box;
		border-radius: 4px;
		background: var(--panel);
		border: 1px solid var(--border);
		border-bottom-width: 2px;
		font-size: 9px;
		color: var(--muted);
		overflow: hidden;
	}
	.cap.on {
		background: color-mix(in oklab, var(--accent), transparent 25%);
		border-color: var(--accent-text);
		color: #1d1f1c;
		font-weight: 700;
	}
	.cap.wait {
		outline: 2px solid var(--accent-text);
		outline-offset: 1px;
	}
	.cap i {
		position: absolute;
		top: 1px;
		left: 2px;
		font: 700 7px/1 var(--pixel-font);
		font-style: normal;
	}
	.off {
		margin: 8px 0 0;
		font-size: 12px;
		color: var(--muted);
	}
	.sr {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
	}
	.binds {
		margin: 14px 0 0;
		padding: 0;
		list-style: none;
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 6px 16px;
	}
	.binds li {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
		font-size: 14px;
	}
	.key {
		min-width: 64px;
		height: 32px;
		padding: 0 10px;
		border-radius: 6px;
		border: 1px solid var(--border-strong);
		border-bottom-width: 3px;
		background: var(--sunk);
		font-size: 13px;
		font-weight: 700;
	}
	.key.listening {
		border-color: var(--accent-text);
		color: var(--accent-text);
		font-weight: 600;
		font-size: 12px;
	}
	.note {
		margin: 12px 0 0;
		min-height: 18px;
		font-size: 12px;
		color: var(--muted);
	}
	@media (max-width: 480px) {
		.binds {
			grid-template-columns: 1fr;
		}
		.kb {
			flex-direction: column;
			align-items: stretch;
		}
		.arrows {
			align-self: center;
		}
		.cap {
			font-size: 7px;
		}
	}
	@media (prefers-reduced-motion: no-preference) {
		.key {
			transition: border-color 0.15s;
		}
	}
</style>
