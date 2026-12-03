<!-- /scoreboard (frontend/design/PlayV2.mock.html, #scoreboard): the top three on a podium, then everyone else (#4 on) in a table
     (rank, avatar, name, status · where · game, party, badges, Pokédex, Trainer Score), filtered by version and sorted
     by a column, a page at a time (?page=, from 1; ?size= rows a page, 25 by default). Rows open the Pib's profile.
     Live from board.svelte.ts; paged here, since every row is already on the page for the live updates. -->
<script lang="ts">
	import Medals from '#lib/components/Medals.svelte';
	import { presence, watchPresence } from '#lib/presence.svelte.ts';
	import { config, players, title } from '#lib/config.svelte.ts';
	import Crown from '#lib/components/Crown.svelte';
	import RankNumber from '#lib/components/RankNumber.svelte';
	import Name from '#lib/components/Name.svelte';
	import GradeChip from '#lib/components/GradeChip.svelte';
	import Avatar from '#lib/components/Avatar.svelte';
	import PartyIcons, { monLabel, monNote } from '#lib/components/PartyIcons.svelte';
	import DexCard from '#lib/components/DexCard.svelte';
	import { DexHover } from '#lib/dexhover.svelte.ts';
	import SubPage from '#lib/components/SubPage.svelte';
	import { goto } from '$app/navigation';
	import { flip } from 'svelte/animate';
	import CountUp from '#lib/components/CountUp.svelte';
	import { arrive, ms } from '#lib/motion.ts';
	import { page } from '$app/state';
	import { board, watchBoard } from '#lib/board.svelte.ts';
	import { link, watchLink } from '#lib/link.svelte.ts';
	import { boardRows, place, playerStatus, versionOf, winRate, TIER_NAMES, type BoardSort, type Version, score } from '#lib/play.ts';
	import { nameOf } from '#lib/pictures.svelte.ts';
	import { session } from '#lib/session.svelte.ts';

	$effect(() => watchBoard());
	$effect(() => watchLink());

	let version = $state<Version | 'All'>('All');
	let sort = $state<BoardSort>('points');
	const VERSIONS = ['All', 'Gold', 'Silver', 'Crystal'] as const;
	const SORTS: [BoardSort, string][] = [
		['points', 'Points'],
		['link', 'Link wins'],
		['winrate', 'Win %'],
		['badges', 'Badges'],
		['dex', 'Pokédex'],
		['level', 'Top level']
	];
	const rows = $derived(boardRows(board.rows, version, sort, board.names));

	// The top three stand on the podium only; the table carries on from #4.
	const PODIUM = 3;
	const rest = $derived(rows.slice(PODIUM));
	// Paging: the page and its size live in the URL, so a page can be linked and Back goes to the previous one.
	const size = $derived(Math.min(100, Math.max(1, Number(page.url.searchParams.get('size')) || 25)));
	const pages = $derived(Math.max(1, Math.ceil(rest.length / size)));
	const current = $derived(Math.min(pages, Math.max(1, Number(page.url.searchParams.get('page')) || 1)));
	const first = $derived(PODIUM + (current - 1) * size); // rank offset of this page
	const pageRows = $derived(rest.slice(first - PODIUM, first - PODIUM + size));
	function go(to: number) {
		const url = new URL(page.url.href);
		if (to === 1) url.searchParams.delete('page');
		else url.searchParams.set('page', String(to));
		goto(url);
	}
	// A new filter or sort starts again from the first page.
	function pick(apply: () => void) {
		apply();
		if (current !== 1) go(1);
	}
	const href = (user: string) => `/pib/${encodeURIComponent(user)}`;
	const status = (user: string, online: boolean) => playerStatus(user, online, session.me?.id, link.state?.lobby ?? [], link.links, presence.ids);
	const dexHover = new DexHover(); // the podium's party tiles
	$effect(() => watchPresence());
</script>

<svelte:head><title>{title('Scoreboard')}</title></svelte:head>

<SubPage>
	<div class="head">
		<div class="titles">
			<h1 class="pixel">Scoreboard</h1>
			<span class="muted small">{players(board.rows.length)} {board.rows.length === 1 ? 'has' : 'have'} started · updates live</span>
		</div>
		<div class="filters">
			<div class="seg" role="group" aria-label="Game">
				{#each VERSIONS as v (v)}
					<button
						type="button"
						class={v === 'All' ? undefined : `ver-${v}`}
						style:--cart={v === 'All' ? null : `var(--cart-${v.toLowerCase()})`}
						aria-pressed={version === v}
						onclick={() => pick(() => (version = v))}>{v}</button
					>
				{/each}
			</div>
			<div class="seg chips" role="group" aria-label="Sort by">
				{#each SORTS as [k, label] (k)}
					<button type="button" aria-pressed={sort === k} onclick={() => pick(() => (sort = k))}>{label}</button>
				{/each}
			</div>
		</div>
	</div>

	{#if rows.length}
		{#if current === 1}
		<!-- In the DOM 1, 2, 3 (read in order); on a wide screen placed 2 · 1 · 3, #1 standing tallest. -->
		<ol class="podium" aria-label="Top three">
			{#each rows.slice(0, PODIUM) as r, i (r.userId)}
				{@const v = versionOf(r.game, board.names)}
				{@const metal = ['gold', 'silver', 'bronze'][i]}
				<li class="spot p{i + 1} metal-{metal}">
					<a class="pod metal-frame" href={href(r.userId)}>
						<span class="hang" aria-hidden="true">
							{#if i === 0}<Crown />{/if}
							<RankNumber rank={i + 1} total={board.rows.length} medal size={i === 0 ? 52 : 44} />
						</span>
						<span class="head">
							<span class="ring"><Avatar user={r.userId} size={i === 0 ? 68 : 56} /></span>
							<span class="info">
								<span class="name-line"><b class="name"><Name user={r.userId} colored label={r.userId === session.me?.id ? 'You' : undefined} /></b><Medals ids={r.medals} size={i === 0 ? 26 : 22} /></span>
								<span class="row xs meta">
									{#if v}<span class="chip g-{v}"><span class="cart-dot"></span>{v}</span>{/if}
									<span class="muted">{r.badges} badges · {r.caught} caught</span>
								</span>
								<span class="pts-line"><span class="pts big">{score(r).toLocaleString('en')}</span> <GradeChip grade={r.grade} rating={r.trainerScore} /></span>
								<span class="record" title="Link battles won and lost">
									<svg viewBox="0 0 24 24" width="13" height="13" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" aria-hidden="true"
										><path d="M9 15l6-6M10 6l1-1a5 5 0 0 1 7 7l-1 1M14 18l-1 1a5 5 0 0 1-7-7l1-1" /></svg
									>
									<b class="w">{r.link?.wins ?? 0}W</b><b class="l">{r.link?.losses ?? 0}L</b>
									<span class="pct">{winRate(r.link) ?? 0}% won</span>
								</span>
							</span>
						</span>
						<!-- The party on a shelf: six tiles, each member big in hard pixels, hopping now and then. -->
						<span class="shelf" role="img" aria-label="Party: {r.party?.length ? r.party.map(monLabel).join(', ') : 'empty'}">
							{#each Array.from({ length: 6 }, (_, k) => r.party?.[k] ?? null) as m, k (k)}
								<span
									role="presentation"
									class="tile {m?.tier ? `tier-card tier-${m.tier}` : ''}"
									class:empty={!m}
									class:fnt={m?.status === 'FNT'}
									style:--d="{k * 0.35}s"
									onpointerenter={m && !m.egg ? (e) => dexHover.show(m.species, e.currentTarget, { note: monNote(m) }) : undefined}
									onpointerleave={() => dexHover.hide()}
								>
									{#if m}
										{#if m.egg}<span class="egg"></span>{:else}<img src="/api/v1/game/icons/{m.species}.png" alt="" loading="lazy" />{/if}
										{#if m.shiny}<span class="spark">✦</span>{/if}
										{#if m.tier}<span class="tier-tag tier-{m.tier}" title="{TIER_NAMES[m.tier]} tier">{m.tier}</span>{/if}
										{#if !m.egg}<small class="lv">Lv {m.level}</small>{/if}
									{/if}
								</span>
							{/each}
						</span>
					</a>
				</li>
			{/each}
		</ol>
		{#if dexHover.card}<DexCard {...dexHover.card} />{/if}
		{/if}

		{#if pageRows.length}
		<div class="tablewrap">
			<div class="tbl">
				<div class="tr th" aria-hidden="true">
					<span>#</span><span>{config.brand.player}</span><span>Party</span><span>Link</span><span class="num">Badges</span><span>Pokédex</span><span class="num">Points</span>
				</div>
				{#each pageRows as r, j (r.userId)}
					{@const i = first + j}
					{@const st = status(r.userId, r.online)}
					{@const v = versionOf(r.game, board.names)}
					{@const where = st.kind === 'linked' ? 'Trade Center' : place(r.location).city}
					<a class="tr" class:you={r.userId === session.me?.id} href={href(r.userId)} animate:flip={{ duration: ms(500) }} in:arrive style:position="relative" style:z-index={pageRows.length - j}>
						<span class="rank c-rank"><RankNumber rank={i + 1} total={board.rows.length} medal /></span>
						<span class="row c-who">
							<Avatar user={r.userId} />
							<span class="grow">
								<span class="name-line"><b class="name"><Name user={r.userId} colored /></b><Medals ids={r.medals} size={20} /></span>
								<span class="row xs status-{st.kind}"><span class="status-dot"></span>{st.label}{#if where}<span class="muted ell">· {where}</span>{/if}{#if v}<span class="muted">·&nbsp;<span class="ver-{v}">{v}</span></span>{/if}</span>
							</span>
						</span>
						<span class="c-party"><PartyIcons party={r.party} size={30} hp={false} dex /></span>
						<span class="linkcol c-link">
							<span class="rec pixel"><span class="w">{r.link?.wins ?? 0}</span>–<span class="l">{r.link?.losses ?? 0}</span><span class="sr-only"> link battles won and lost</span></span>
							<span class="stat-label phone-only" aria-hidden="true">link W–L</span>
							<span class="muted xs desk-only">{#if winRate(r.link) != null}{winRate(r.link)}% won · {/if}{r.link?.trades ?? 0} {(r.link?.trades ?? 0) === 1 ? 'trade' : 'trades'}</span>
						</span>
						<span class="num c-badges"><b>{r.badges}</b><span class="muted"> / 16</span><span class="sr-only"> badges</span><span class="stat-label phone-only" aria-hidden="true">badges</span></span>
						<span class="dex c-dex">
							<span class="small"><b>{r.caught}</b> <span class="muted">caught<span class="desk-only">&nbsp;· {r.seen} seen</span></span></span>
							<span class="bar"><b style:width="{(r.caught * 100) / 251}%"></b></span>
						</span>
						<span class="num c-pts"><span class="pts"><CountUp value={score(r)} /><span class="sr-only"> points, grade</span></span> <GradeChip grade={r.grade} rating={r.trainerScore} /></span>
					</a>
				{/each}
			</div>
		</div>
		{/if}
		{#if pages > 1}
			<nav class="pager" aria-label="Scoreboard pages">
				<button type="button" disabled={current === 1} onclick={() => go(current - 1)}>← Previous</button>
				<span class="small">
					Page <b>{current}</b> of {pages}<span class="muted">&nbsp;· #{first + 1}–#{first + pageRows.length} of {rows.length}</span>
				</span>
				<button type="button" disabled={current === pages} onclick={() => go(current + 1)}>Next →</button>
			</nav>
		{/if}
		<p class="muted xs">Points add up every catch, sighting, badge and achievement, with no cap; the grade is the separate 0–1000 Trainer rating. Link: battles won–lost, the share won, and Pokémon received in trades.</p>
	{:else if board.rows.length}
		<p class="muted">Nobody plays {version} yet.</p>
	{:else}
		<p class="muted">Nobody has picked a game yet.</p>
	{/if}
</SubPage>

<style>
	h1 {
		margin: 0;
		font-size: 16px;
		line-height: 1.6;
	}
	.head {
		display: flex;
		flex-wrap: wrap;
		align-items: flex-end;
		justify-content: space-between;
		gap: 16px;
	}
	.titles {
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.filters {
		display: flex;
		flex-wrap: wrap;
		gap: 10px;
	}
	.pager {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 12px;
		margin-top: 12px;
	}
	.pager button {
		padding: 8px 14px;
		border-radius: 8px;
		border: 1px solid var(--border);
		background: var(--panel);
		color: var(--text);
		font: inherit;
		font-weight: 600;
		cursor: pointer;
	}
	.pager button:disabled {
		opacity: 0.4;
		cursor: default;
	}
	.seg {
		display: flex;
		flex-wrap: wrap;
		gap: 4px;
		padding: 4px;
		border-radius: 10px;
		background: var(--panel);
		border: 1px solid var(--border);
	}
	.seg button {
		height: 28px;
		padding: 0 10px;
		border-radius: 7px;
		border: none;
		background: transparent;
		color: var(--muted);
		font-size: 12px;
		font-weight: 600;
	}
	.seg button[aria-pressed='true'] {
		background: var(--accent);
		color: var(--ink);
	}
	/* Gold, Silver, Crystal: named in their cartridge's colour (pulled toward the text, as app.css .ver-*), filled
	   with it when picked. */
	.seg button[class*='ver-'] {
		color: color-mix(in srgb, var(--cart) 60%, var(--text));
	}
	.seg button[class*='ver-'][aria-pressed='true'] {
		background: var(--cart);
		color: var(--ink);
	}
	button:focus-visible,
	a:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.muted {
		color: var(--muted);
	}
	.small {
		font-size: 13px;
	}
	.xs {
		font-size: 12px;
	}
	p {
		margin: 0;
	}
	.row {
		display: flex;
		align-items: center;
		gap: 10px;
		min-width: 0;
	}
	.row.xs {
		gap: 6px;
		margin-top: 3px;
	}
	.between {
		display: flex;
		align-items: center;
		justify-content: space-between;
	}
	/* The name, then the medals they hold (Elite Four, AAAA). */
	.name-line {
		display: flex;
		align-items: center;
		gap: 6px;
		min-width: 0;
		max-width: 100%;
	}
	.name-line .name {
		min-width: 0;
	}
	.grow {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-direction: column;
	}
	.name,
	.ell {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.pts {
		font-weight: 700;
		font-variant-numeric: tabular-nums;
	}
	.pts.big {
		font-size: 20px;
	}
	.chip {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		padding: 2px 8px;
		border-radius: 999px;
		background: var(--sunk);
		border: 1px solid var(--border);
		font-weight: 600;
		white-space: nowrap;
	}
	.cart-dot {
		width: 8px;
		height: 8px;
		border-radius: 2px;
	}
	.g-Gold {
		border-color: var(--cart-gold);
	}
	.g-Gold .cart-dot {
		background: var(--cart-gold);
	}
	.g-Silver {
		border-color: var(--cart-silver);
	}
	.g-Silver .cart-dot {
		background: var(--cart-silver);
	}
	.g-Crystal {
		border-color: var(--cart-crystal);
	}
	.g-Crystal .cart-dot {
		background: var(--cart-crystal);
	}

	.podium {
		margin: 0;
		padding: 0;
		list-style: none;
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		align-items: end;
		gap: 14px;
		padding-top: 18px; /* room for #1's crown */
	}
	.spot {
		display: flex;
		flex-direction: column;
		min-width: 0;
	}
	.spot.p1 {
		order: 2;
	}
	.spot.p2 {
		order: 1;
	}
	.spot.p3 {
		order: 3;
	}
	.pod {
		position: relative;
		display: flex;
		flex-direction: column;
		align-items: stretch;
		gap: 14px;
		padding: 40px 16px 16px;
		margin-top: 34px; /* the medal hangs above the card */
		text-align: center;
		color: inherit;
		text-decoration: none;
		border-radius: 16px;
	}
	.p1 .pod {
		padding: 52px 18px 20px;
		margin-top: 52px;
	}
	.p2 .pod {
		margin-bottom: 0;
	}
	.pod:hover {
		color: inherit;
	}
	.pod:hover .ring {
		transform: translateY(-2px);
	}
	.hang {
		position: absolute;
		top: 0;
		left: 50%;
		translate: -50% -58%;
		display: flex;
		flex-direction: column;
		align-items: center;
	}
	.ring {
		display: inline-flex;
		padding: 3px;
		border-radius: 50%;
		background: linear-gradient(135deg, var(--m-hi), var(--m-lo));
		box-shadow: 0 0 18px var(--m-glow);
		transition: transform 0.2s;
	}
	.head {
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 14px;
		min-width: 0;
	}
	.info {
		display: flex;
		flex-direction: column;
		align-items: flex-start;
		gap: 4px;
		min-width: 0;
		text-align: left;
	}
	.meta {
		flex-wrap: wrap;
	}
	.record {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		padding: 2px 9px;
		border-radius: 999px;
		font-size: 12px;
		color: var(--muted);
		background: color-mix(in srgb, var(--m-lo) 12%, var(--sunk));
		border: 1px solid color-mix(in srgb, var(--m-hi) 30%, var(--border));
		font-variant-numeric: tabular-nums;
	}
	.record .w {
		color: var(--grass, #3fae4a);
	}
	.record .l {
		color: var(--danger);
	}
	.record .pct {
		font-weight: 600;
		color: var(--text);
	}
	.shelf {
		display: grid;
		grid-template-columns: repeat(6, minmax(0, 1fr));
		gap: 6px;
		padding: 8px;
		border-radius: 12px;
		background: color-mix(in srgb, var(--m-lo) 10%, var(--sunk));
		box-shadow: inset 0 2px 6px rgb(0 0 0 / 0.18);
	}
	.tile {
		position: relative;
		aspect-ratio: 1;
		display: flex;
		align-items: center;
		justify-content: center;
		border-radius: 10px;
		background: radial-gradient(circle at 50% 62%, color-mix(in srgb, var(--m-hi) 22%, transparent), transparent 70%), var(--panel);
		border: 1px solid color-mix(in srgb, var(--m-hi) 35%, var(--border));
	}
	.tile.empty {
		background: none;
		border: 1px dashed var(--border-strong);
		opacity: 0.6;
	}
	.tile img {
		width: 72%;
		height: 72%;
		image-rendering: pixelated;
		filter: drop-shadow(0 3px 0 rgb(0 0 0 / 0.25));
		animation: hop 3.2s ease-in-out var(--d) infinite;
	}
	.tile.fnt img {
		filter: grayscale(1);
		opacity: 0.5;
		animation: none;
	}
	.tile .egg {
		width: 40%;
		height: 50%;
		border-radius: 50% 50% 46% 46% / 58% 58% 42% 42%;
		background: #f3ead2;
		border: 2px solid #2b2b2b;
	}
	@keyframes hop {
		0%,
		70%,
		100% {
			transform: none;
		}
		78% {
			transform: translateY(-14%);
		}
		86% {
			transform: none;
		}
		92% {
			transform: translateY(-5%);
		}
	}
	.spark {
		position: absolute;
		top: 2px;
		right: 4px;
		font-size: 11px;
		color: #ffd84a;
		text-shadow: 0 0 6px rgb(255 216 74 / 0.8);
	}
	.lv {
		position: absolute;
		bottom: -6px;
		left: 50%;
		translate: -50% 0;
		padding: 0 5px;
		border-radius: 999px;
		font-size: 9.5px;
		font-weight: 700;
		line-height: 14px;
		white-space: nowrap;
		color: var(--text);
		background: var(--panel);
		border: 1px solid color-mix(in srgb, var(--m-hi) 45%, var(--border));
		font-variant-numeric: tabular-nums;
	}
	@media (prefers-reduced-motion: reduce) {
		.tile img {
			animation: none;
		}
	}
	.pts-line {
		display: inline-flex;
		align-items: center;
		gap: 6px;
	}
	.pod .name {
		font-size: 16px;
	}
	.p1 .pod .name {
		font-size: 19px;
	}

	.tablewrap {
		overflow-x: auto;
		border: 1px solid var(--border);
		border-radius: 12px;
		background: var(--panel);
	}
	.linkcol {
		display: flex;
		flex-direction: column;
		gap: 2px;
	}
	.linkcol .rec {
		font-size: 12px;
		color: var(--muted);
	}
	.linkcol .w {
		color: var(--grass, #3fae4a);
	}
	.linkcol .l {
		color: var(--danger);
	}
	.tbl {
		min-width: 970px;
	}
	.tr {
		display: grid;
		grid-template-columns: 44px minmax(180px, 1.3fr) 214px 96px 92px 150px 110px;
		align-items: center;
		gap: 14px;
		padding: 10px 18px;
		border-top: 1px solid var(--border);
		color: inherit;
		text-decoration: none;
	}
	.tr.th {
		border-top: none;
		font-size: 11px;
		font-weight: 600;
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
		padding-block: 12px;
	}
	a.tr {
		background: var(--panel); /* solid, so a row sliding past another doesn't show through it */
	}
	a.tr:hover {
		background: var(--sunk);
		color: inherit;
	}
	a.tr.you {
		background: var(--accent-tint);
		box-shadow: inset 3px 0 0 var(--accent);
	}
	.rank {
		font-size: 11px;
	}
	.num {
		font-variant-numeric: tabular-nums;
		text-align: right;
	}
	.dex {
		display: flex;
		flex-direction: column;
		gap: 5px;
	}
	.bar {
		display: block;
		height: 6px;
		border-radius: 3px;
		background: var(--border);
		overflow: hidden;
	}
	.bar b {
		display: block;
		height: 100%;
		background: var(--accent);
	}
	.phone-only {
		display: none;
	}
	/* Phones: each row of the table is a small card (rank down the side; name and points, the party, then link record,
	   badges and Pokédex in three columns), so nothing scrolls sideways. The column headers go: each value says what
	   it is. */
	@media (max-width: 760px) {
		.tablewrap {
			overflow: visible;
		}
		.tbl {
			min-width: 0;
		}
		.tr.th {
			display: none;
		}
		.tr {
			grid-template-columns: 28px repeat(3, minmax(0, 1fr));
			grid-template-areas:
				'rank who who pts'
				'rank party party party'
				'rank link badges dex';
			gap: 8px 10px;
			padding: 12px 14px 12px 10px;
		}
		.tablewrap .tr:first-of-type + .tr {
			border-top: none;
		}
		.c-rank {
			grid-area: rank;
			align-self: start;
			padding-top: 8px;
			text-align: center;
		}
		.c-who {
			grid-area: who;
			min-width: 0;
		}
		.c-pts {
			grid-area: pts;
			align-self: start;
			display: flex;
			flex-direction: column;
			align-items: flex-end;
			gap: 2px;
		}
		.c-party {
			grid-area: party;
		}
		/* The last line: three small stats, each a value with its label under it. */
		.c-link {
			grid-area: link;
			gap: 0;
		}
		.c-badges {
			grid-area: badges;
			text-align: center;
			font-size: 13px;
		}
		.c-dex {
			grid-area: dex;
			font-size: 12px;
			gap: 4px;
		}
		.phone-only {
			display: block;
		}
		.desk-only {
			display: none;
		}
		.stat-label {
			font-size: 11px;
			color: var(--muted);
		}
	}
	/* Phones: the game as one full-width segmented control, the sorts as a row of chips that scrolls sideways
	   edge to edge; both big enough for a thumb. */
	@media (max-width: 760px) {
		.titles {
			width: 100%;
			align-items: center;
		}
		.filters {
			width: 100%;
			min-width: 0; /* the chip row scrolls; it must not widen the page */
			flex-direction: column;
			flex-wrap: nowrap; /* a wrapping column line is as wide as the chip row */
			gap: 10px;
		}
		.seg {
			flex-wrap: nowrap;
			min-width: 0;
		}
		.seg button {
			flex: 1 1 0;
			height: 36px;
			font-size: 14px;
		}
		.seg.chips {
			margin: 0 -16px;
			padding: 0 16px;
			gap: 8px;
			border: none;
			border-radius: 0;
			background: none;
			overflow-x: auto;
			scrollbar-width: none;
			scroll-padding: 0 16px;
			scroll-snap-type: x proximity;
		}
		.seg.chips::-webkit-scrollbar {
			display: none;
		}
		.seg.chips button {
			flex: none;
			padding: 0 14px;
			border: 1px solid var(--border);
			border-radius: 999px;
			background: var(--panel);
			white-space: nowrap;
			scroll-snap-align: start;
		}
		.seg.chips button[aria-pressed='true'] {
			border-color: var(--accent);
			background: var(--accent);
		}
	}
	@media (max-width: 820px) {
		.podium {
			grid-template-columns: minmax(0, 1fr);
		}
		.spot.p1,
		.spot.p2,
		.spot.p3 {
			order: 0;
		}
	}

	@media (prefers-reduced-motion: no-preference) {
		a.tr,
		.pod {
			transition: background 0.15s, border-color 0.15s;
		}
	}
</style>
