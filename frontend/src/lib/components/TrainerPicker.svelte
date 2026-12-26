<!-- The trainer the player walks as in their game (GET/PUT /me/sprite): the current one walking in place, and "Change"
     opens every walking trainer their game has, each drawn from their own ROM (/me/sprites/{key}.png, a 16x96 sheet:
     down, up, left, then each walking), in the colour picked above them (null: each trainer's own; ?color= draws them
     in it). Picking one rebuilds their Game Boy from where it is (the backend refuses
     while a link cable is in); the game draws the new trainer from the next map it loads. compact: a small block for the
     profile hero, the choices opening over the page. -->
<script lang="ts">
	import { api, ApiError } from '#lib/api.ts';

	type Choice = { key: string; name: string; id: number };
	type State = { current: string; color: string | null; choices: Choice[]; colors: string[] };
	/** The overworld palettes' main colour (Ghosts.PALETTE_MAIN), for the swatches. */
	const SWATCH: Record<string, string> = { RED: '#e04848', BLUE: '#4878e8', GREEN: '#38a048', BROWN: '#a06830', PINK: '#f070b0', SILVER: '#9098a0' };
	/** The last one only for who beat AAAA++ (the server sends it to nobody else). */
	const colorName = (c: string) => c === 'GLITCH' ? 'Glitched' : c[0] + c.slice(1).toLowerCase();

	let { compact = false }: { compact?: boolean } = $props();

	let picked = $state<State | null>(null);
	let open = $state(false);
	let busy = $state('');
	let message = $state('');
	let error = $state('');
	// The confirmation sits in the card for a few seconds, then the description comes back.
	$effect(() => {
		if (!message) return;
		const t = setTimeout(() => (message = ''), 6000);
		return () => clearTimeout(t);
	});

	$effect(() => {
		api<State>('GET', '/me/sprite')
			.then((s) => (picked = s))
			.catch(() => {});
	});

	const current = $derived(picked?.choices.find((c) => c.key === picked?.current));
	const sheet = (key: string, color = picked?.color) =>
		`/api/v1/me/sprites/${encodeURIComponent(key)}.png${color ? `?color=${color}` : ''}`;

	async function pick(c: Choice) {
		if (!picked || c.key === picked.current) return;
		busy = c.key;
		error = '';
		message = '';
		try {
			picked = await api<State>('PUT', '/me/sprite', { key: c.key, color: picked.color });
			message = `Saved: ${c.name}, from the next door.`;
			open = false;
		} catch (e) {
			error = e instanceof ApiError ? e.detail : 'Could not change your trainer';
		}
		busy = '';
	}

	async function pickColor(color: string | null) {
		if (!picked || color === picked.color) return;
		busy = color ?? 'own';
		error = '';
		message = '';
		try {
			picked = await api<State>('PUT', '/me/sprite', { key: picked.current, color });
			message = `Saved: ${color ? colorName(color).toLowerCase() : 'own colours'}.`;
		} catch (e) {
			error = e instanceof ApiError ? e.detail : 'Could not change your colour';
		}
		busy = '';
	}
</script>

{#snippet list(p: State)}
	{#if p.colors?.length}
		<div class="colors" role="radiogroup" aria-label="Colour">
			<span class="muted">Colour</span>
			<button type="button" role="radio" class="own" aria-checked={!p.color} disabled={!!busy} onclick={() => pickColor(null)} title="Their own colours">Own</button>
			{#each p.colors as col (col)}
				<button type="button" role="radio" class="swatch" class:glitch={col === 'GLITCH'} aria-checked={p.color === col} aria-label={colorName(col)} title={colorName(col)} disabled={!!busy}
					style:--sw={SWATCH[col] ?? '#888'} onclick={() => pickColor(col)}></button>
			{/each}
		</div>
	{/if}
	<ul class="choices" aria-label="Trainers">
		{#each p.choices as c (c.key)}
			<li>
				<button type="button" class:on={c.key === p.current} aria-pressed={c.key === p.current} disabled={!!busy} onclick={() => pick(c)} title={c.name}>
					<span class="walk" style:background-image="url({sheet(c.key)})" aria-hidden="true"></span>
					<span class="name">{c.name}</span>
				</button>
			</li>
		{/each}
	</ul>
{/snippet}

{#if picked?.choices.length && compact}
	<div class="mini">
		<div class="mini-head">
			<span class="label">Your trainer</span>
			<button type="button" class="change" aria-expanded={open} onclick={() => (open = !open)}>{open ? 'Close' : 'Change'}</button>
		</div>
		<div class="mini-body">
			{#if current}<span class="walk big" style:background-image="url({sheet(current.key)})" role="img" aria-label={current.name}></span>{/if}
			<div class="mini-text">
				<b>{current?.name ?? picked.current}</b>
				{#if error}
					<span class="error desc" role="alert">{error}</span>
				{:else if message}
					<span class="ok desc saved" role="status"><span class="check" aria-hidden="true">✓</span>{message}</span>
				{:else}
					<span class="muted desc">Who you walk as in your game, seen by everyone on their screens and the town map.</span>
				{/if}
			</div>
		</div>
		{#if open}
			<div class="pop" role="dialog" aria-label="Pick your trainer">
				{@render list(picked)}
			</div>
		{/if}
	</div>
{:else if picked?.choices.length}
	<section class="card trainer" aria-labelledby="trainer-h">
		<div class="between">
			<h2 id="trainer-h">Your trainer</h2>
			<button type="button" class="change" aria-expanded={open} onclick={() => (open = !open)}>{open ? 'Close' : 'Change'}</button>
		</div>
		<div class="now">
			{#if current}<span class="walk big" style:background-image="url({sheet(current.key)})" role="img" aria-label={current.name}></span>{/if}
			<div>
				<b>{current?.name ?? picked.current}</b>
				<p class="muted">Who you walk around as in your game. Others see it too, on their screen and on the town map.</p>
			</div>
		</div>
		{#if message}<p class="ok" role="status">{message}</p>{/if}
		{#if error}<p class="error" role="alert">{error}</p>{/if}
		{#if open}{@render list(picked)}{/if}
	</section>
{/if}

<svelte:window
	onkeydown={(e) => {
		if (e.key === 'Escape') open = false;
	}}
/>

<style>
	.colors {
		display: flex;
		align-items: center;
		flex-wrap: wrap;
		gap: 6px;
		margin: 0 0 10px;
	}
	.colors .muted {
		margin-right: 4px;
		font-size: 12px;
		font-weight: 700;
		text-transform: uppercase;
		letter-spacing: 0.05em;
	}
	.colors button {
		cursor: pointer;
	}
	.colors .own {
		height: 26px;
		padding: 0 10px;
		border: 1.5px solid var(--border);
		border-radius: 999px;
		background: transparent;
		color: var(--text);
		font: 600 12px var(--body-font);
	}
	.colors .swatch {
		width: 26px;
		height: 26px;
		padding: 0;
		border: 2px solid color-mix(in srgb, var(--sw) 60%, #000);
		border-radius: 50%;
		background: var(--sw);
	}
	.colors .swatch.glitch {
		border-color: #181818;
		background: repeating-linear-gradient(0deg, #ff20a0 0 4px, #00e1e1 4px 7px, #181818 7px 9px);
	}
	.colors button[aria-checked='true'] {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.colors button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.mini {
		position: relative;
		flex: 1;
		display: flex;
		flex-direction: column;
		justify-content: space-between;
		gap: 8px;
		padding: 12px 14px;
		border-radius: 12px;
		border: 1px solid var(--border);
		background: var(--sunk);
	}
	.mini-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
	}
	.mini-body {
		display: flex;
		align-items: center;
		gap: 12px;
	}
	.mini-text {
		display: flex;
		flex-direction: column;
		gap: 2px;
		line-height: 1.25;
		min-width: 0;
	}
	/* Two lines, always: the card keeps its size whatever it says (the panel under it stays put). */
	.mini-text .desc {
		font-size: 12px;
		min-height: 2.5em;
		display: -webkit-box;
		-webkit-line-clamp: 2;
		line-clamp: 2;
		-webkit-box-orient: vertical;
		overflow: hidden;
	}
	.mini .change {
		height: 28px;
		min-width: 70px;
	}
	.label {
		font-size: 11px;
		font-weight: 700;
		letter-spacing: 0.06em;
		text-transform: uppercase;
		color: var(--muted);
	}
	/* The change confirmed inside the card, in place of the description. */
	.mini-text .desc.saved {
		display: flex;
		align-items: flex-start;
		gap: 6px;
		height: 2.5em;
	}
	.check {
		flex: none;
		display: inline-grid;
		place-items: center;
		width: 16px;
		height: 16px;
		border-radius: 50%;
		background: var(--hp-ok);
		color: var(--ink);
		font-size: 10px;
		font-weight: 800;
		line-height: 1;
	}
	@media (prefers-reduced-motion: no-preference) {
		.saved {
			animation: saved-in 0.25s ease-out;
		}
	}
	@keyframes saved-in {
		from {
			opacity: 0;
			transform: translateY(3px);
		}
	}
	.pop {
		position: absolute;
		z-index: 30;
		top: calc(100% + 8px);
		right: 0;
		width: min(560px, 90vw);
		max-height: min(420px, 60vh);
		overflow: auto;
		padding: 14px;
		border-radius: 12px;
		border: 1px solid var(--border-strong);
		background: var(--panel);
		box-shadow: 0 12px 32px rgb(0 0 0 / 0.35);
	}
	/* Phones: as wide as the card it opens under (90vw anchored at its right edge spilled off the left side). */
	@media (max-width: 760px) {
		.pop {
			left: 0;
			right: 0;
			width: auto;
			box-sizing: border-box;
		}
	}
	.card {
		background: var(--panel);
		border: 1px solid var(--border);
		border-radius: 12px;
		padding: 18px;
		display: flex;
		flex-direction: column;
		gap: 14px;
		min-width: 0;
	}
	.between {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 12px;
	}
	h2 {
		margin: 0;
	}
	.change {
		height: 32px;
		padding: 0 12px;
		border-radius: 8px;
		border: 1px solid var(--border-strong);
		background: var(--panel);
		color: var(--text);
		font: inherit;
		font-size: 13px;
		font-weight: 600;
		cursor: pointer;
	}
	.change:hover {
		border-color: var(--accent-text);
	}
	.now {
		display: flex;
		align-items: center;
		gap: 14px;
	}
	.now p {
		margin: 2px 0 0;
		font-size: 13px;
	}
	.muted {
		color: var(--muted);
	}
	/* One 16x16 frame of the 16x96 sheet, scaled with hard pixels (always 3x, so every trainer's pixels are the
	   same size); walking down in place. */
	.walk {
		--s: 48px;
		display: block;
		flex: none;
		width: var(--s);
		height: var(--s);
		background-size: var(--s) calc(var(--s) * 6);
		background-repeat: no-repeat;
		background-position: 0 0;
		image-rendering: pixelated;
	}
	.walk.big {
		animation: walk 0.6s steps(1) infinite;
	}
	button:hover .walk,
	button.on .walk {
		animation: walk 0.6s steps(1) infinite;
	}
	@keyframes walk {
		0% {
			background-position: 0 0;
		}
		50% {
			background-position: 0 calc(var(--s) * -3);
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.walk.big,
		button:hover .walk,
		button.on .walk {
			animation: none;
		}
	}
	.choices {
		list-style: none;
		margin: 4px 0 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(84px, 1fr));
		gap: 6px;
	}
	.choices button {
		width: 100%;
		display: flex;
		flex-direction: column;
		height: 100%;
		align-items: center;
		gap: 4px;
		padding: 8px 4px;
		border-radius: 10px;
		border: 1px solid var(--border);
		background: var(--sunk);
		color: var(--text);
		font: inherit;
		cursor: pointer;
	}
	.choices button:hover {
		border-color: var(--border-strong);
	}
	.choices button.on {
		border-color: var(--accent-text);
		background: var(--accent-tint);
	}
	.choices button:disabled {
		cursor: wait;
	}
	.choices button:focus-visible,
	.change:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	/* Two lines kept for every name ("Rocket Grunt ♂" needs them), so every tile is the same height. */
	.name {
		font-size: 11px;
		text-align: center;
		line-height: 1.2;
		min-height: 2.4em;
		display: flex;
		align-items: center;
	}
	.ok {
		margin: 0;
		font-size: 13px;
		color: var(--hp-ok);
	}
	.error {
		margin: 0;
		font-size: 13px;
		color: var(--danger);
	}
</style>
