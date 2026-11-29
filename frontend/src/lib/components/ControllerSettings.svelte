<!-- Settings' Controller tab. Left: a small live picture of the controller (what you press lights up; the buttons that
     do something are tinted). Right: one row per Game Boy button with the controller button(s) on it; hovering a row
     shows that button on the picture, clicking it waits for the controller button to put there (Esc or Cancel stops;
     one already in use moves over). Per browser (#lib/pad.svelte.ts); while waiting, the console gets no controller
     input. Read every animation frame while the tab shows. -->
<script lang="ts">
	import { BINDINGS, PAD_DEFAULT, PAD_NAMES, padRebind, type Binding } from '#lib/play.ts';
	import { pad, setPadBindings } from '#lib/pad.svelte.ts';

	let { open, labels }: { open: boolean; labels: Record<Binding, string> } = $props();

	let name = $state(''); // the first controller plugged in, '' when none
	let down = $state(new Set<number>()); // controller buttons held now
	let stick = $state<[number, number]>([0, 0]);
	let listening = $state<Binding | null>(null);
	let hovered = $state<Binding | null>(null);
	let note = $state('');
	let before = new Set<number>(); // held when listening began: those don't count

	/** The Game Boy side of each row: a small glyph. */
	const GLYPH: Record<Binding, string> = { up: '▲', down: '▼', left: '◀', right: '▶', a: 'A', b: 'B', start: 'START', select: 'SELECT', fast: '»', full: '⛶' };

	// The picture (viewBox 400 x 250), by standard-layout button index.
	type Part = { i: number; kind: 'rect' | 'circle' | 'path'; x: number; y: number; w?: number; h?: number; r?: number; d?: string; flip?: boolean };
	const rect = (i: number, x: number, y: number, w: number, h: number, r: number): Part => ({ i, kind: 'rect', x, y, w, h, r });
	const dot = (i: number, x: number, y: number, r: number): Part => ({ i, kind: 'circle', x, y, r });
	const shape = (i: number, d: string, flip = false): Part => ({ i, kind: 'path', x: 0, y: 0, d, flip });
	// The trigger: a rounded tab whose foot hides behind the bumper; the bumper: a curved band along the body's shoulder.
	const TRIGGER = 'M86 44 C86 24 96 12 114 12 L122 12 C138 12 146 24 146 44 Z';
	const BUMPER = 'M48 98 C54 62 80 36 120 34 C138 33 152 37 160 44 C167 50 164 60 154 59 C142 56 130 55 118 56 C92 58 74 74 66 96 Z';
	const BEHIND = [shape(6, TRIGGER), shape(7, TRIGGER, true), shape(4, BUMPER), shape(5, BUMPER, true)];
	const PARTS: Part[] = [
		rect(12, 101, 84, 22, 26, 4), rect(13, 101, 132, 22, 26, 4), rect(14, 75, 110, 26, 22, 4), rect(15, 123, 110, 26, 22, 4),
		dot(3, 290, 90, 13), dot(0, 290, 146, 13), dot(2, 262, 118, 13), dot(1, 318, 118, 13),
		rect(8, 164, 96, 22, 11, 5.5), rect(9, 214, 96, 22, 11, 5.5), dot(16, 200, 128, 9)
	];
	const byIndex = $derived(
		Object.fromEntries(BINDINGS.flatMap((b) => (pad.bindings[b] ?? []).map((i) => [i, b]))) as Record<number, Binding>
	);
	/** The binding the picture points at: the one being changed, else the hovered row. */
	const focus = $derived(listening ?? hovered);

	const pressed = () => {
		const out = new Set<number>();
		for (const gp of navigator.getGamepads?.() ?? []) gp?.buttons.forEach((b, i) => b.pressed && out.add(i));
		return out;
	};

	$effect(() => {
		if (!open) return;
		let frame = 0;
		const read = () => {
			const gp = (navigator.getGamepads?.() ?? []).find((g) => !!g);
			name = gp ? gp.id.replace(/\s*\(.*$/, '') || 'Controller' : '';
			const now = pressed();
			if ([...now].join() !== [...down].join()) down = now;
			const s: [number, number] = [gp?.axes[0] ?? 0, gp?.axes[1] ?? 0];
			if (Math.abs(s[0] - stick[0]) + Math.abs(s[1] - stick[1]) > 0.05) stick = s;
			if (listening) {
				const fresh = [...now].find((i) => !before.has(i));
				before = new Set([...before].filter((i) => now.has(i))); // let go: it counts next time
				if (fresh !== undefined) {
					const b = listening;
					setPadBindings(padRebind(pad.bindings, b, fresh));
					note = `${labels[b]} is now on ${PAD_NAMES[fresh] ?? `button ${fresh}`}.`;
					stop();
				}
			}
			frame = requestAnimationFrame(read);
		};
		frame = requestAnimationFrame(read);
		return () => {
			cancelAnimationFrame(frame);
			stop();
		};
	});

	function listen(b: Binding) {
		if (listening === b) return stop();
		before = pressed();
		listening = b;
		pad.listening = true;
		note = '';
	}
	function stop() {
		listening = null;
		pad.listening = false;
	}
	const held = (b: Binding) => (pad.bindings[b] ?? []).some((i) => down.has(i)) || (b === 'left' && stick[0] < -0.5) || (b === 'right' && stick[0] > 0.5) || (b === 'up' && stick[1] < -0.5) || (b === 'down' && stick[1] > 0.5);
</script>

<svelte:window onkeydown={(e) => listening && e.key === 'Escape' && (e.preventDefault(), stop())} />

<div class="pad-tab">
	<div class="top">
		<span class="status" class:on={name}>{name || 'No controller yet: plug one in and press any button'}</span>
		<button type="button" class="link" onclick={() => (stop(), setPadBindings(PAD_DEFAULT), (note = 'Back to the default buttons.'))}>Reset to default</button>
	</div>

	<div class="cols">
		<!-- The picture: tinted where a button does something, bright while pressed, outlined for the row in focus. -->
		<div class="pic" aria-hidden="true">
			<svg viewBox="0 0 400 250">
				{#snippet part(p: Part)}
					{@const b = byIndex[p.i]}
					<g class="part" class:on={b} class:held={down.has(p.i)} class:focus={focus && b === focus}>
						{#if p.kind === 'path'}
							<path d={p.d} transform={p.flip ? 'translate(400 0) scale(-1 1)' : undefined} />
						{:else if p.kind === 'rect'}
							<rect x={p.x} y={p.y} width={p.w} height={p.h} rx={p.r} />
						{:else}
							<circle cx={p.x} cy={p.y} r={p.r} />
						{/if}
					</g>
				{/snippet}
				{#each BEHIND as p (p.i)}{@render part(p)}{/each}
				<path
					class="shell"
					d="M120 54 C80 54 56 70 46 104 L22 186 C14 218 30 244 60 244 C82 244 94 228 106 210 L128 188 C134 182 142 180 152 180 L248 180 C258 180 266 182 272 188 L294 210 C306 228 318 244 340 244 C370 244 386 218 378 186 L354 104 C344 70 320 54 280 54 C250 54 234 62 200 62 C166 62 150 54 120 54 Z"
				/>
				{#each PARTS as p (p.i)}{@render part(p)}{/each}
				{#each [[158, true], [242, false]] as const as [cx, left] (cx)}
					{@const x = left ? stick[0] : 0}
					{@const y = left ? stick[1] : 0}
					<g class="stick" class:moved={left && (Math.abs(x) > 0.5 || Math.abs(y) > 0.5)} class:focus={left && (focus === 'up' || focus === 'down' || focus === 'left' || focus === 'right')}>
						<circle class="ring" {cx} cy="158" r="21" />
						<circle class="cap" cx={cx + x * 7} cy={158 + y * 7} r="14" />
					</g>
				{/each}
			</svg>
		</div>

		<ul class="rows">
			{#each BINDINGS as b (b)}
				{@const on = pad.bindings[b] ?? []}
				<li>
					<button
						type="button"
						class="row"
						class:held={held(b)}
						class:listening={listening === b}
						aria-label="{labels[b]}: {on.map((i) => PAD_NAMES[i]).join(' or ') || 'nothing'}. Change"
						onmouseenter={() => (hovered = b)}
						onmouseleave={() => (hovered = null)}
						onfocus={() => (hovered = b)}
						onblur={() => (hovered = null)}
						onclick={() => listen(b)}
					>
						<span class="gb"><span class="glyph"><i class:wide={GLYPH[b].length > 2}>{GLYPH[b]}</i></span>{labels[b]}</span>
						{#if listening === b}
							<span class="waiting">Press a button…</span>
						{:else}
							<span class="keys">
								{#each on as i (i)}<kbd>{PAD_NAMES[i] ?? `Button ${i}`}</kbd>{:else}<span class="none">Not set</span>{/each}
							</span>
						{/if}
					</button>
				</li>
			{/each}
		</ul>
	</div>

	<p class="foot" role="status" aria-live="polite">
		{#if listening}
			Press the controller button for <b>{labels[listening]}</b>. <button type="button" class="link" onclick={stop}>Cancel</button>
		{:else}
			{note || 'Click a row to change it. The left stick always moves too. Saved in this browser.'}
		{/if}
	</p>
</div>

<style>
	.top {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 12px;
		margin-bottom: 12px;
	}
	.status {
		display: inline-flex;
		align-items: center;
		gap: 8px;
		min-width: 0;
		color: var(--muted);
		font-size: 13px;
	}
	.status::before {
		content: '';
		flex: none;
		width: 8px;
		height: 8px;
		border-radius: 50%;
		background: var(--border-strong);
	}
	.status.on {
		color: var(--text);
		font-weight: 600;
	}
	.status.on::before {
		background: #3ecf6e;
		box-shadow: 0 0 0 3px rgb(62 207 110 / 0.2);
	}
	.link {
		flex: none;
		padding: 0;
		border: none;
		background: none;
		color: var(--accent-text);
		font: 700 13px var(--body-font, inherit);
		cursor: pointer;
	}
	.cols {
		display: grid;
		grid-template-columns: minmax(0, 0.9fr) minmax(0, 1.1fr);
		gap: 16px;
		align-items: center;
	}
	.pic {
		padding: 12px;
		border-radius: 12px;
		background: var(--sunk);
		border: 1px solid var(--border);
	}
	svg {
		display: block;
		width: 100%;
		height: auto;
	}
	.shell {
		fill: var(--panel);
		stroke: var(--border-strong);
		stroke-width: 1.5;
	}
	.part rect,
	.part circle,
	.part path,
	.stick .ring {
		fill: var(--sunk);
		stroke: var(--border-strong);
		stroke-width: 1.2;
		transition: fill 0.1s, stroke 0.1s;
	}
	.part.on rect,
	.part.on circle,
	.part.on path {
		fill: color-mix(in oklab, var(--accent), transparent 72%);
	}
	.part.focus rect,
	.part.focus circle,
	.part.focus path,
	.stick.focus .ring {
		stroke: var(--accent-text);
		stroke-width: 3;
	}
	.part.held rect,
	.part.held circle,
	.part.held path,
	.stick.moved .cap {
		fill: var(--accent);
	}
	.stick .cap {
		fill: color-mix(in oklab, var(--panel), white 8%);
		stroke: var(--border-strong);
		stroke-width: 1.2;
	}
	.rows {
		display: flex;
		flex-direction: column;
		gap: 4px;
		margin: 0;
		padding: 0;
		list-style: none;
	}
	.row {
		width: 100%;
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 10px;
		min-height: 36px;
		padding: 4px 8px 4px 6px;
		border: 1px solid transparent;
		border-radius: 9px;
		background: none;
		color: var(--text);
		font: 600 14px var(--body-font, inherit);
		text-align: left;
		cursor: pointer;
		transition: background 0.1s, border-color 0.1s;
	}
	.row:hover {
		background: var(--sunk);
		border-color: var(--border);
	}
	.row.held {
		background: color-mix(in srgb, var(--accent) 14%, transparent);
		border-color: color-mix(in srgb, var(--accent) 60%, transparent);
	}
	.row.listening {
		border-color: var(--accent-text);
		background: color-mix(in srgb, var(--accent) 10%, transparent);
	}
	.gb {
		display: inline-flex;
		align-items: center;
		gap: 10px;
	}
	.glyph {
		flex: none;
		width: 56px;
		display: flex;
		justify-content: center;
	}
	.gb i {
		display: grid;
		place-items: center;
		width: 26px;
		height: 26px;
		border-radius: 50%;
		background: var(--sunk);
		border: 1px solid var(--border-strong);
		color: var(--muted);
		font: 800 11px/1 var(--body-font, inherit);
		font-style: normal;
	}
	.gb i.wide {
		width: auto;
		padding: 0 7px;
		border-radius: 999px;
		font-size: 9px;
		letter-spacing: 0.04em;
	}
	.keys {
		display: inline-flex;
		flex-wrap: wrap;
		justify-content: flex-end;
		gap: 4px;
	}
	kbd {
		padding: 3px 8px;
		border-radius: 6px;
		background: var(--sunk);
		border: 1px solid var(--border-strong);
		border-bottom-width: 2px;
		color: var(--text);
		font: 600 12px var(--body-font, inherit);
		white-space: nowrap;
	}
	.none {
		color: var(--muted);
		font-size: 12px;
		font-weight: 500;
	}
	.waiting {
		color: var(--accent-text);
		font-size: 13px;
	}
	@media (prefers-reduced-motion: no-preference) {
		.waiting {
			animation: blink 1.1s ease-in-out infinite;
		}
	}
	@keyframes blink {
		50% {
			opacity: 0.4;
		}
	}
	.foot {
		min-height: 20px;
		margin: 12px 0 0;
		color: var(--muted);
		font-size: 13px;
	}
	.foot b {
		color: var(--text);
	}
	button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	/* Narrow: the picture on top, smaller. */
	@media (max-width: 640px) {
		.cols {
			grid-template-columns: 1fr;
		}
		.pic {
			max-width: 280px;
			margin: 0 auto;
		}
		.top {
			flex-direction: column;
			align-items: flex-start;
			gap: 6px;
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.row,
		.part rect,
		.part circle {
			transition: none;
		}
	}
</style>
