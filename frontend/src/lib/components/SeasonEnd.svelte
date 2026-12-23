<!-- The season's end (SeasonCountdown.svelte, once it is over), laid out like a screen of the games: text boxes on
     tiles, everything in one pixel size (--px). Your place typed out, the top three with the trainer each picked for
     their game (GET /players/{id}/sprite.png) beside their lead Pokémon, your season, and everyone else walking past
     with theirs. wait: still behind the title card, nothing moves yet. Reduced motion: all there at once, standing. -->
<script module lang="ts">
	import type { ScoreRow } from '#lib/play.ts';

	const lead = (r: ScoreRow) => r.party.find((m) => !m.egg)?.species;
	const icon = (dex: number) => `/api/v1/game/icons/${dex}.png`;
	const sprite = (r: ScoreRow) => `/api/v1/players/${encodeURIComponent(r.userId)}/sprite.png`;
	/** Every picture the end shows, the top three's first. */
	export const endPictures = (rows: ScoreRow[]) => [...new Set(rows.flatMap((r) => [sprite(r), ...(lead(r) ? [icon(lead(r)!)] : [])]))];
</script>

<script lang="ts">
	import { config } from '#lib/config.svelte.ts';
	import { nameOf } from '#lib/pictures.svelte.ts';
	import { ordinal, score } from '#lib/play.ts';

	let {
		rows,
		me,
		stats,
		wait,
		onclose
	}: { rows: ScoreRow[]; me: string | undefined; stats: [label: string, value: string][]; wait: boolean; onclose: () => void } = $props();

	const narrow = matchMedia('(max-width: 819px)').matches;
	const n = (x: number) => x.toLocaleString('en');
	const mine = $derived(rows.findIndex((r) => r.userId === me));
	const sheet = (r: ScoreRow) => `url("${sprite(r)}")`;
	/** A name as the games would fit it: capitals, the first word when the whole is too long. */
	const label = (r: ScoreRow, max = 11) => {
		if (r.userId === me) return 'YOU';
		const name = nameOf(r.userId).normalize('NFD').replace(/\p{M}/gu, '').toUpperCase(); // no accents in the pixel font
		const first = name.split(/\s+/)[0];
		return [...(name.length <= max || first.length < 3 ? name : first)].slice(0, max).join('').trim();
	};

	const title = $derived(mine === 0 ? 'YOU ARE THE CHAMPION!' : mine > 0 ? `YOU FINISHED ${ordinal(mine + 1).toUpperCase()}!` : 'THE SEASON IS OVER!');
	const line = $derived.by(() => {
		const other = mine < 0 ? undefined : rows[mine ? mine - 1 : 1];
		if (!other) return `THANKS FOR PLAYING ${config.brand.name.toUpperCase()}`;
		return `${n(Math.abs(score(other) - score(rows[mine])))} POINTS ${mine ? 'BEHIND' : 'AHEAD OF'} ${label(other)}`;
	});
	// Second, first, third, as they stand.
	const podium = $derived([1, 0, 2].filter((i) => rows[i]).map((i) => ({ r: rows[i], rank: i + 1 })));
	const rest = $derived(rows.slice(3).map((r, i) => ({ r, rank: i + 4 })));
	// The walk is this list twice, end to end: at least a screen's width of them.
	const parade = $derived(rest.length ? Array.from({ length: Math.ceil(6 / rest.length) }, () => rest).flat() : []);
</script>

<div class="end" class:wait>
	<div class="screen">
		<header class="box say">
			<h2 id="count-h" style:--n={title.length}>{title}</h2>
			<p>{line}</p>
		</header>
		<ol class="box podium" aria-label="Final standings">
			{#each podium as { r, rank } (r.userId)}
				<li class="p{rank}" value={rank}>
					<div class="pair" aria-hidden="true">
						<span class="trainer" style:background-image={sheet(r)}></span>
						{#if lead(r)}<img src={icon(lead(r)!)} alt="" fetchpriority="high" />{/if}
					</div>
					<div class="step"><b>{rank}</b></div>
					<span class="name">{label(r, narrow ? 8 : 11)}</span>
					<span class="pts">{n(score(r))}</span>
				</li>
			{/each}
		</ol>
		{#if stats.length}
			<dl class="box stats">
				{#each stats as [l, v] (l)}<div><dt>{l}</dt><dd>{v}</dd></div>{/each}
			</dl>
		{/if}
		{#if rest.length}
			<div class="box parade" aria-hidden="true">
				<div class="walk" style:--n={parade.length}>
					{#each [...parade, ...parade] as { r, rank }, i (i)}
						<div class="slot" class:me={r.userId === me}>
							<div class="pair">
								<span class="trainer" style:background-image={sheet(r)}></span>
								{#if lead(r)}<img src={icon(lead(r)!)} alt="" />{/if}
							</div>
							<span class="name">{rank} {label(r, 9)}</span>
						</div>
					{/each}
				</div>
			</div>
			<ol class="sr-only" start="4" aria-label="Everyone else">
				{#each rest as { r, rank } (r.userId)}<li value={rank}>{nameOf(r.userId)}, {n(score(r))} points</li>{/each}
			</ol>
		{/if}
		<button type="button" class="box" onclick={onclose}>KEEP PLAYING</button>
	</div>
</div>

<style>
	/* One pixel of the games; every size here counts in it. */
	.end {
		--px: 2px;
		--ink: #181818;
		--paper: #f8f8f8;
		box-sizing: border-box;
		min-height: 100%;
		display: grid;
		place-items: center;
		padding: calc(4 * var(--px));
		color: var(--ink);
		font: 400 calc(8 * var(--px)) / 1 var(--pixel-font);
		-webkit-font-smoothing: none;
		background: repeating-conic-gradient(#2b2f55 0 25%, #30355e 0 50%) 0 0 / calc(32 * var(--px)) calc(32 * var(--px));
		animation: tiles 16s steps(32) infinite; /* a pixel at a time: smooth, it repainted the window every frame */
	}
	@media (min-width: 1040px) and (min-height: 730px) and (min-resolution: 2dppx) {
		.end {
			--px: 2.5px;
		}
	}
	@media (min-width: 1240px) and (min-height: 875px) {
		.end {
			--px: 3px;
		}
	}
	@media (min-width: 1660px) and (min-height: 1165px) {
		.end {
			--px: 4px;
		}
	}
	@keyframes tiles {
		to {
			background-position: calc(32 * var(--px)) calc(32 * var(--px));
		}
	}
	.screen {
		position: relative;
		display: grid;
		grid-template-columns: calc(268 * var(--px)) calc(128 * var(--px));
		gap: calc(3 * var(--px));
	}
	.box {
		box-sizing: border-box;
		min-width: 0;
		margin: 0;
		border: calc(6 * var(--px)) solid;
		border-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='18' height='18' shape-rendering='crispEdges'%3E%3Cpath fill='%23181818' d='M1 0h16v18H1zM0 1h18v16H0z'/%3E%3Cpath fill='%234a6ac0' d='M1 1h16v16H1z'/%3E%3Cpath fill='%2390b0f0' d='M2 2h14v14H2z'/%3E%3Cpath fill='%23181818' d='M4 4h10v10H4z'/%3E%3Cpath fill='%23f8f8f8' d='M5 5h8v8H5z'/%3E%3Cpath fill='%23181818' d='M0 0h6v6H0zM12 0h6v6h-6zM0 12h6v6H0zM12 12h6v6h-6z'/%3E%3Cpath fill='%23e85048' d='M1 1h4v4H1zM13 1h4v4h-4zM1 13h4v4H1zM13 13h4v4h-4z'/%3E%3Cpath fill='%23fff' d='M1 1h2v2H1zM13 1h2v2h-2zM1 13h2v2H1zM13 13h2v2h-2z'/%3E%3C/svg%3E")
			6 / calc(6 * var(--px));
		background: var(--paper) padding-box;
	}
	h2,
	p,
	dd {
		margin: 0;
		font: inherit;
	}
	.say {
		grid-column: 1 / -1;
		display: grid;
		justify-items: center;
		gap: calc(6 * var(--px));
		padding: calc(4 * var(--px)) calc(2 * var(--px));
		text-align: center;
	}
	.say p {
		color: #606880;
		line-height: 1.4;
		animation: appear 0.01s 1.6s both;
	}
	/* Typed out a letter at a time. */
	h2 {
		animation: type 1.4s steps(var(--n)) both;
	}
	@keyframes type {
		from {
			clip-path: inset(0 100% 0 0);
		}
		to {
			clip-path: inset(0);
		}
	}
	@keyframes appear {
		from {
			visibility: hidden;
		}
	}
	.podium {
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		align-items: end;
		padding: calc(2 * var(--px)) calc(2 * var(--px)) calc(4 * var(--px));
		list-style: none;
		overflow: hidden;
	}
	.podium li {
		display: grid;
		grid-template-columns: minmax(0, 1fr);
		justify-items: center;
		animation: in 0.5s steps(10) both;
	}
	.podium .p3 {
		--from: 100%;
		--metal: #d08848;
		--dark: #a85020;
		--h: 13;
		animation-delay: 1.9s;
	}
	.podium .p2 {
		--from: -100%;
		--metal: #b8c0d0;
		--dark: #606880;
		--h: 16;
		animation-delay: 2.6s;
	}
	.podium .p1 {
		--from: 0;
		--metal: #f0c030;
		--dark: #b07800;
		--h: 22;
		animation-delay: 3.4s;
	}
	@keyframes in {
		from {
			transform: translateX(var(--from));
			opacity: 0;
		}
		10% {
			opacity: 1;
		}
	}
	.pair {
		display: flex;
		align-items: flex-end;
		justify-content: center;
	}
	img {
		width: calc(56 * var(--px));
		height: calc(56 * var(--px));
		image-rendering: pixelated;
	}
	/* Their trainer, from the 16x96 sheet (down, up, left, then each one's step) at twice the pixel. */
	.trainer {
		flex: none;
		width: calc(32 * var(--px));
		height: calc(32 * var(--px));
		margin-right: calc(-6 * var(--px));
		z-index: 1;
		background: 0 0 / 100% 600% no-repeat;
		image-rendering: pixelated;
		animation: step 0.7s steps(1) infinite;
		--a: 0;
		--b: 60%;
	}
	.slot .trainer {
		margin-right: 0;
		--a: 40%;
		--b: 100%;
	}
	@keyframes step {
		0% {
			background-position: 0 var(--a);
		}
		50% {
			background-position: 0 var(--b);
		}
	}
	.step {
		box-sizing: border-box;
		width: calc(80 * var(--px));
		max-width: 100%;
		height: calc(var(--h) * var(--px));
		margin-bottom: calc(5 * var(--px));
		display: grid;
		place-items: center;
		background: var(--metal);
		border: var(--px) solid var(--ink);
		box-shadow: inset 0 var(--px) 0 #fff, inset 0 calc(-2 * var(--px)) 0 var(--dark);
	}
	b {
		font-weight: 400;
	}
	.name {
		max-width: 100%;
		overflow: hidden;
		white-space: nowrap;
	}
	.pts {
		margin-top: calc(4 * var(--px));
		color: var(--dark);
	}
	.stats {
		display: grid;
		align-content: space-evenly;
		gap: calc(3 * var(--px));
		padding: calc(3 * var(--px)) calc(4 * var(--px));
	}
	.stats div {
		display: flex;
		justify-content: space-between;
	}
	dt {
		color: #606880;
	}
	.parade {
		grid-column: 1 / -1;
		overflow: hidden;
		padding: calc(2 * var(--px)) 0 calc(4 * var(--px));
	}
	.walk {
		display: flex;
		width: max-content;
		animation: walk calc(var(--n) * 2.6s) linear infinite;
	}
	@keyframes walk {
		to {
			transform: translateX(-50%);
		}
	}
	.slot {
		width: calc(104 * var(--px));
		display: grid;
		justify-items: center;
		align-items: end;
		gap: calc(4 * var(--px));
	}
	.me .name {
		color: #d02818;
	}
	button {
		grid-column: 1 / -1;
		justify-self: center;
		padding: calc(4 * var(--px)) calc(10 * var(--px)) calc(4 * var(--px)) calc(6 * var(--px));
		font: inherit;
		color: inherit;
		cursor: pointer;
	}
	/* The games' cursor. */
	button::before {
		content: '';
		display: inline-block;
		margin-right: calc(5 * var(--px));
		border: calc(4 * var(--px)) solid transparent;
		border-left: calc(5 * var(--px)) solid var(--ink);
		border-right: 0;
		vertical-align: top;
		animation: blink 1s steps(1) infinite;
	}
	button:focus-visible {
		outline: calc(2 * var(--px)) solid #f0c030;
	}
	@keyframes blink {
		50% {
			opacity: 0;
		}
	}
	.wait * {
		animation-play-state: paused;
	}
	@media (max-width: 819px) {
		.screen {
			width: 100%;
			max-width: calc(268 * var(--px));
			grid-template-columns: minmax(0, 1fr);
		}
		.parade {
			order: 1;
		}
		button {
			order: 2;
			position: sticky;
			bottom: calc(4 * var(--px));
		}
		/* Three abreast in a phone's width: the trainer in front of their Pokémon, names cut to their column. */
		.podium .trainer {
			margin-right: calc(-30 * var(--px));
		}
		.podium .pair {
			justify-content: flex-start;
		}
		.podium .name {
			max-width: none;
			letter-spacing: calc(-1 * var(--px));
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.end,
		.end *,
		button::before {
			animation: none;
		}
		.parade {
			overflow-x: auto;
		}
	}
</style>
