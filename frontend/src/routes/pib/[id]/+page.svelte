<!-- /pib/{userId} (frontend/design/PlayV2.mock.html, #profile-jordan): a Pib's profile. Hero (avatar, name, game, status,
     where, playtime, rank, Trainer Score, Offer trade / Challenge while they are ready), party cards (types, item, HP,
     status, moves), achievements, badges, stats and their recent feed. GET /players/{id}/profile, fetched again when
     their scoreboard row changes; an older backend without it gets the scoreboard row and achievement catalogue. -->
<script lang="ts">
	import { presence, watchPresence } from '#lib/presence.svelte.ts';
	import { config, players, title } from '#lib/config.svelte.ts';
	import NicknameEditor from '#lib/components/NicknameEditor.svelte';
	import Medals from '#lib/components/Medals.svelte';
	import { fillWindow, fitDrops } from '#lib/fit.ts';
	import Name from '#lib/components/Name.svelte';
	import RunSummary from '#lib/components/RunSummary.svelte';
	import PartyCards from '#lib/components/PartyCards.svelte';
	import FindButton from '#lib/components/FindButton.svelte';
	import LinkHistory from '#lib/components/LinkHistory.svelte';
	import LinkFinder from '#lib/components/LinkFinder.svelte';
	import KindIcon from '#lib/components/KindIcon.svelte';
	import CableClubLocked from '#lib/components/CableClubLocked.svelte';
	import { page } from '$app/state';
	import { tick } from 'svelte';
	import { MediaQuery } from 'svelte/reactivity';
	import Activity from '#lib/components/Activity.svelte';
	import Avatar from '#lib/components/Avatar.svelte';
	import RarityBall from '#lib/components/RarityBall.svelte';
	import SubPage from '#lib/components/SubPage.svelte';
	import TrainerPicker from '#lib/components/TrainerPicker.svelte';
	import { speciesName } from '#lib/components/PartyIcons.svelte';
	import LocationMap from '#lib/components/LocationMap.svelte';
	import { api } from '#lib/api.ts';
	import { board, watchBoard } from '#lib/board.svelte.ts';
	import { on } from '#lib/events.ts';
	import { act, left, link, watchLink } from '#lib/link.svelte.ts';
	import {
		ago,
		badgeMasks,
		bitCount,
		clubClosed,
		duration,
		hpColor,
		JOHTO,
		KANTO,
		playerStatus,
		profileFrom,
		progressPct,
		shareText,
		RARITIES,
		shownAchievements,
		topLevel,
		TYPE_COLORS,
		TIER_NAMES,
		friendship,
		friendIcon,
		starText,
		versionOf,
		type CatalogueEntry,
		type Profile,
		type ShownAchievement,
		type ScoreRow } from '#lib/play.ts';
	import { nameOf } from '#lib/pictures.svelte.ts';
	import { session } from '#lib/session.svelte.ts';

	$effect(() => watchBoard());
	$effect(() => watchLink());

	const id = $derived((page.params.id ?? '').toLowerCase());
	let profile = $state<Profile | null>(null);
	let missing = $state(false);

	async function load(user: string) {
		const path = `/players/${encodeURIComponent(user)}`;
		let p: Profile | null = null;
		try {
			p = await api<Profile>('GET', `${path}/profile`);
		} catch {
			// No /profile on this backend (or a glitch): piece it together from the scoreboard and the catalogue.
			const rows = board.rows.length ? board.rows : await api<ScoreRow[]>('GET', '/scoreboard').catch(() => []);
			const row = rows.find((r) => r.userId === user);
			if (row) {
				const cat = await api<{ achievements: CatalogueEntry[] }>('GET', `${path}/achievements`).catch(() => null);
				p = profileFrom(row, cat?.achievements ?? [], board.activity, speciesName);
			}
		}
		if (user !== id) return; // navigated on meanwhile
		profile = p;
		missing = !p;
	}

	$effect(() => {
		profile = null;
		missing = false;
		load(id);
	});
	// Their row changed (new badge, party, location): fetch the profile again.
	$effect(() => {
		const user = id;
		return on('SCOREBOARD_CHANGED', (rows: ScoreRow[]) => {
			const r = rows.find((x) => x.userId === user);
			if (r && profile && JSON.stringify(r) !== JSON.stringify(profile.row)) load(user);
		});
	});

	const me = $derived(session.me?.id);
	const you = $derived(id === me);
	const rank = $derived(board.rows.findIndex((r) => r.userId === id));
	const row = $derived(board.rows[rank] ?? profile?.row);
	const status = $derived(row ? playerStatus(id, row.online, me, link.state?.lobby ?? [], link.links, presence.ids) : null);
	const version = $derived(row ? versionOf(row.game, board.names) : null);
	const masks = $derived(row ? badgeMasks(row) : { johto: 0, kanto: 0 });
	const johto = $derived(bitCount(masks.johto));
	const achievements = $derived(shownAchievements(profile?.achievements ?? []));
	// The profile below the hero, in tabs so each fits one screen.
	const TABS = [
		{ id: 'overview', label: 'Overview' },
		{ id: 'achievements', label: 'Achievements' },
		{ id: 'badges', label: 'Badges & stats', short: 'Stats' },
		{ id: 'recent', label: 'Recent' }
	] as const;
	let tab = $state<(typeof TABS)[number]['id']>(page.url.searchParams.has('ach') ? 'achievements' : 'overview');
	// Phones: a sideways drag on the panel moves it; a third of its width or a flick goes to the next/previous tab
	// (no loop: the ends only give a little). Not from text fields or anything that scrolls sideways itself.
	let panelEl = $state<HTMLElement>();
	let swipe: { x: number; y: number; t: number; lock?: 'x' | 'y'; dx: number } | null = null;
	function scrollsX(t: Element) {
		for (let el: Element | null = t; el && el !== panelEl; el = el.parentElement) {
			const o = getComputedStyle(el).overflowX;
			if ((o === 'auto' || o === 'scroll') && el.scrollWidth > el.clientWidth + 1) return true;
		}
		return false;
	}
	function swipeStart(e: TouchEvent) {
		swipe = null;
		const t = e.target as Element;
		if (e.touches.length !== 1 || t.closest('input, textarea, select, dialog') || scrollsX(t)) return;
		swipe = { x: e.touches[0].clientX, y: e.touches[0].clientY, t: e.timeStamp, dx: 0 };
	}
	function swipeMove(e: TouchEvent) {
		const d = swipe;
		if (!d || d.lock === 'y' || !panelEl) return;
		const dx = e.touches[0].clientX - d.x, dy = e.touches[0].clientY - d.y;
		if (!d.lock) {
			if (Math.abs(dx) < 10 && Math.abs(dy) < 10) return;
			d.lock = Math.abs(dx) > Math.abs(dy) ? 'x' : 'y';
			if (d.lock === 'y') return;
			document.documentElement.style.overflowX = 'clip'; // the moving panel never scrolls the page sideways
		}
		const i = TABS.findIndex((x) => x.id === tab);
		const edge = (dx > 0 && i === 0) || (dx < 0 && i === TABS.length - 1);
		d.dx = edge ? dx / 3 : dx;
		panelEl.style.transition = '';
		panelEl.style.translate = `${d.dx}px 0`;
	}
	function swipeEnd(e: TouchEvent) {
		const d = swipe;
		swipe = null;
		const el = panelEl;
		if (!d || d.lock !== 'x' || !el) return;
		const w = el.offsetWidth;
		const i = TABS.findIndex((x) => x.id === tab), next = TABS[i + (d.dx < 0 ? 1 : -1)];
		const go = !!next && (Math.abs(d.dx) > w / 3 || (Math.abs(d.dx) > 40 && e.timeStamp - d.t < 250));
		const calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
		const sign = d.dx < 0 ? -1 : 1;
		const slide = (to: number) => {
			el.style.transition = calm ? '' : 'translate 0.18s ease-out';
			el.style.translate = `${to}px 0`;
		};
		const done = () => {
			el.removeAttribute('style');
			document.documentElement.style.overflowX = '';
		};
		if (!go) {
			slide(0);
			return void setTimeout(done, calm ? 0 : 180);
		}
		slide(sign * w);
		setTimeout(
			async () => {
				tab = next.id;
				await tick();
				// the new tab comes in from the other side
				el.style.transition = '';
				el.style.translate = `${-sign * w}px 0`;
				el.getBoundingClientRect();
				slide(0);
				setTimeout(done, calm ? 0 : 180);
			},
			calm ? 0 : 180
		);
	}
	// A rarity tier picked in the legend shows only that tier's achievements; picking it again shows all.
	let tierFilter = $state<string | null>(null);
	// No pages and no endless list: one row per category (its count and a bar); the open one shows its achievements
	// as a grid of balls, and the ball picked shows its card.
	const categories = $derived([...new Set(achievements.map((a) => a.category ?? 'Other'))]);
	let openCat = $state<string | null>(null);
	let achPeek = $state<string | null>(null);
	const shownAch = $derived(tierFilter ? achievements.filter((a) => a.rarity === tierFilter) : achievements);
	// Wide screens show every category's balls in its row (MediaQuery: the phones' breakpoint).
	const wide = new MediaQuery('min-width: 761px');
	// The locked ones closest to done (they count up and are not hidden), for the "Next up" strip.
	const nextUp = $derived(
		shownAch
			.filter((a) => progressPct(a) != null && (a.progress ?? 0) > 0)
			.sort((x, y) => (progressPct(y) ?? 0) - (progressPct(x) ?? 0))
			.slice(0, 4)
	);
	/** Shows a's card in its category (picking it again hides it); from Next up, scrolled into view. */
	function pick(c: string, id: string, reveal = false) {
		if (!reveal && openCat === c && achPeek === id) return void (achPeek = null);
		openCat = c;
		achPeek = id;
		if (reveal)
			requestAnimationFrame(() =>
				document.getElementById(`ach-${id}`)?.scrollIntoView({ behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth', block: 'center' })
			);
	}
	// ?ach=<name> (from an activity entry): that achievement's page, scrolled to and ringed for a moment.
	const spotlight = $derived(page.url.searchParams.get('ach'));
	let spotted = $state<string | null>(null);
	$effect(() => {
		const want = spotlight;
		if (!want || !achievements.length) return;
		const at = achievements.findIndex((x) => x.name === want);
		if (at < 0) return;
		const a = achievements[at];
		tierFilter = null;
		openCat = a.category ?? 'Other';
		achPeek = a.id;
		requestAnimationFrame(() => {
			const el = document.getElementById(`ach-${a.id}`);
			if (!el) return;
			el.scrollIntoView({ behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth', block: 'center' });
			spotted = a.id;
		});
	});
	const linkAch = $derived(achievements.filter((a) => a.category === 'Link'));
	// The Link achievement a ball is showing (hovered, focused or tapped): its card under the row.
	// A ball clicked pins its card (clicking it again unpins; another moves the pin); hover and focus only preview.
	let peek = $state<string | null>(null);
	let historyOpen = $state(false);
	// The three newest link battles and trades, shown on the Link cable card (all of them: LinkHistory).
	type LinkEntry = { kind: 'BATTLE' | 'TRADE' | 'WONDER'; at: number; partner: string | null; result: 'WIN' | 'LOSS' | null };
	let recentLinks = $state<LinkEntry[] | null>(null);
	$effect(() => {
		const user = id;
		recentLinks = null;
		api<LinkEntry[]>('GET', `/players/${encodeURIComponent(user)}/link-history`).then(
			(e) => user === id && (recentLinks = e.slice(0, 3)),
			() => (recentLinks = [])
		);
	});
	let pinned = $state<string | null>(null);
	const peeked = $derived(linkAch.find((a) => a.id === peek) ?? null);
	// Link record: the profile's stats when the backend has them, else the scoreboard row's.
	const gotLink = $derived(linkAch.filter((a) => a.unlocked).length);
	const lr = $derived({
		wins: profile?.stats.linkWins ?? row?.link?.wins ?? 0,
		losses: profile?.stats.linkLosses ?? row?.link?.losses ?? 0,
		trades: profile?.stats.trades ?? row?.link?.trades ?? 0
	});
	const partners = $derived(profile?.stats.partners ?? []);
	let finding = $state(false); // the Find someone to link with dialog
	const got = $derived(achievements.filter((a) => a.unlocked).length);
	// Achievement medals as unlocked here, plus the scoreboard's own (the longest reign at #1).
	const medals = $derived([...achievements.filter((a) => a.unlocked).map((a) => a.id), ...(row?.medals ?? []).filter((m) => m === 'longest-reign')]);
	/** "123:52" (H:MM) as "123h 52m". */
	const hours = (t: string) => t.replace(/^(\d+):(\d+)$/, (_, h, m) => (m === '00' ? `${h}h` : `${h}h ${Number(m)}m`));
	const when = (ms: number) => new Date(ms).toLocaleString([], { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' });
	const tiers = $derived(
		RARITIES.map((r) => ({ rarity: r, got: achievements.filter((a) => a.rarity === r && a.unlocked).length, of: achievements.filter((a) => a.rarity === r).length }))
	);
	const BALL = { common: 'Poké Ball', uncommon: 'Great Ball', rare: 'Ultra Ball', epic: 'Master Ball', legendary: 'GS Ball' };
	const top = $derived(
		profile?.party.filter((m) => !m.egg).reduce<Profile['party'][number] | null>((best, m) => (!best || m.level > best.level ? m : best), null)
	);
	// Offer trade / Challenge: to this Pib directly, whenever neither of you is busy.
	const ready = $derived(link.state?.lobby.find((p) => p.userId === id)?.kind);
	const busy = $derived(!!(link.state?.session || link.state?.outgoing || link.state?.incoming));
	const waiting = $derived(link.state?.outgoing?.to === id ? link.state.outgoing : null);
	// Gold/Silver/Crystal before the Mystery Egg is back with Elm: no link for them (or for you, viewing someone).
	const closed = $derived(clubClosed(row));
	const meClosed = $derived(!you && clubClosed(board.rows.find((r) => r.userId === me)));
	// They are in a link session with someone (anyone can be offered a link otherwise).
	const theyBusy = $derived(!!link.state?.links?.some((l) => l.a === id || l.b === id));

	const badgeArt = import.meta.glob('../../../lib/assets/badges/*.png', { eager: true, import: 'default' }) as Record<string, string>;
	const art = (name: string, i: number) => badgeArt[`../../../lib/assets/badges/${name.toLowerCase()}.png`] ?? `/api/v1/game/badges/${i}.png`;
	let broken = $state<Record<string, boolean>>({});
	// A badge clicked shows its Gym Leader and their team, from this Pib's own cartridge (GET /players/{id}/leaders).
	// One not beaten yet comes without leader, type and team: a mystery until they win the badge.
	type Leader = {
		badge: string;
		region: string;
		leader: string | null;
		gym: string;
		type: string | null;
		trainerClass: number;
		team: { species: number; name: string; level: number; item: string | null; moves: string[] }[];
	};
	let leaders = $state<Leader[] | null>(null);
	let pickedBadge = $state<string | null>(null);
	const leader = $derived(leaders?.find((l) => l.badge === pickedBadge) ?? null);
	$effect(() => {
		if (tab !== 'badges' || leaders) return;
		api<Leader[]>('GET', `/players/${encodeURIComponent(id)}/leaders`)
			.then((l) => (leaders = l))
			.catch(() => (leaders = []));
	});
	$effect(() => watchPresence());
</script>

<svelte:head><title>{title(you ? 'Your profile' : nameOf(id))}</title></svelte:head>

<SubPage>
	<nav class="crumb" aria-label="Breadcrumb"><a href="/scoreboard">← Scoreboard</a><span class="muted">/ {#if you}You{:else}<Name user={id} />{/if}</span></nav>

	{#if missing}
		<section class="card no-game">
			<Avatar user={id} size={72} />
			<NicknameEditor user={id} editable={you} />
			<!-- No game yet: an empty state, three cartridges in their plastic, what will fill in, the way on. -->
			<div class="empty-game">
				<span class="carts" aria-hidden="true">
					{#each ['#d4a72c', '#5aaed6', '#a3adb7'] as c (c)}
						<svg viewBox="0 0 12 14" width="30" height="35" shape-rendering="crispEdges" style:--c={c}>
							<path d="M0 0h10l2 2v12H0z" fill="var(--c)" />
							<path d="M2 3h8v7H2z" fill="color-mix(in oklab, var(--c), white 45%)" />
							<path d="M1 1h7v1H1z" fill="color-mix(in oklab, var(--c), black 25%)" />
						</svg>
					{/each}
				</span>
				<b class="empty-title">{you ? 'No game yet' : 'Not playing yet'}</b>
				{#if you}
					<p>Pick Gold, Silver or Crystal and this page fills in as you play:</p>
					<ul class="fills" aria-label="What your profile will show">
						{#each ['Party', 'Badges', 'Pokédex', 'Achievements', 'Link battles'] as f (f)}<li>{f}</li>{/each}
					</ul>
					<div class="actions">
						<a class="btn primary" href="/play">Pick your game</a>
						<a class="btn" href="/watch">Watch live battles</a>
					</div>
				{:else}
					<p>They haven't started a game. Their party, badges and achievements show up here once they do.</p>
					<div class="actions"><a class="btn" href="/scoreboard">Back to the scoreboard</a></div>
				{/if}
			</div>
		</section>
	{:else if !profile || !row || !status}
		<p class="muted" role="status">Loading…</p>
	{:else}
		<section class="card hero" aria-labelledby="pib-h">
			<div class="row who">
				<span class="av status-{status.kind}"><Avatar user={id} size={64} /><i class="status-dot" aria-hidden="true"></i></span>
				<div class="col">
					<div class="row name-row">
						<NicknameEditor user={id} editable={you} headingId="pib-h" />
						<span class="medals-wide"><Medals ids={medals} /></span>
					</div>
					{#if row.trainerName}<span class="muted small trainer-line">Trainer <b class="pixel tname">{row.trainerName}</b><span class="medals-phone"><Medals ids={medals} size={24} /></span></span>{/if}
					<div class="row xs wrap">
						{#if version}<span class="chip g-{version}"><span class="cart-dot"></span>{version}</span>{/if}
						<span class="chip status-{status.kind}"><span class="status-dot"></span>{status.label}</span>
						{#if row.location}
							<LocationMap pin={profile.pin} user={row.userId} label={row.location}>
								<span class="row tight"
									><svg viewBox="0 0 20 20" width="14" height="14" fill="currentColor" aria-hidden="true" class="pin"
										><path d="M10 1a6 6 0 0 0-6 6c0 4.5 6 12 6 12s6-7.5 6-12a6 6 0 0 0-6-6zm0 8.5A2.5 2.5 0 1 1 10 4.5a2.5 2.5 0 0 1 0 5z" /></svg
									><b class="loc">{row.location}</b></span
								>
							</LocationMap>
						{/if}
						{#if row.playTime ?? profile.stats.playTime}<span class="muted"><span class="sep">· </span>playtime {row.playTime ?? profile.stats.playTime}</span>{/if}
					</div>
				</div>
			</div>
			<div class="row numbers wrap">
				{#if you}<div class="trainer-slot"><TrainerPicker compact /></div>{/if}
				{#if rank >= 0}<div class="summary-slot"><RunSummary {row} {rank} total={board.rows.length} /></div>{/if}
			</div>
		</section>

		{#snippet ball(a: ShownAchievement, c: string, size: number)}
			{@const pct = progressPct(a)}
			<button
				type="button"
				id="ach-{a.id}"
				class:on={achPeek === a.id}
				class:locked={!a.unlocked}
				class:spot={spotted === a.id}
				title={size < 30 ? (a.name ?? '???') : undefined}
				aria-label="{a.name ?? 'Hidden achievement'}, {a.rarity}, {a.unlocked ? 'unlocked' : pct != null ? `locked, ${pct}% there` : 'locked'}"
				onclick={() => pick(c, a.id)}
				><span class="ring" class:going={pct != null} style:--p="{pct ?? 0}%" style:--c="var(--r-{a.rarity ?? 'common'})"
					><RarityBall rarity={a.rarity} locked={!a.unlocked} {size} /></span
				>{#if size >= 30}<span class="tn">{a.name ?? '???'}</span>{/if}</button
			>
		{/snippet}
		{#snippet owned(share: number)}
			<!-- How many players have it: a thin bar and the percent. -->
			<span class="owned">
				<span class="obar" aria-hidden="true"><b style:width="{Math.max(share > 0 ? 2 : 0, share)}%"></b></span>
				<span class="xs">{#if shareText(share)}<b>{shareText(share)}</b> of {config.brand.players} have it{:else}No {config.brand.player} has it yet{/if}</span>
			</span>
		{/snippet}
		{#snippet card(pk: ShownAchievement | undefined)}
			{@const pct = pk ? progressPct(pk) : null}
			<div class="peek slot {pk?.rarity ?? 'common'}" class:empty={!pk} role="status">
				{#if pk}
					<div class="between">
						<b>{pk.name ?? '???'}</b>
						<span class="xs">{pk.unlocked ? 'Unlocked' : 'Locked'} · {pk.points} pts</span>
					</div>
					<span class="muted small">{pk.description ?? 'A secret, until someone unlocks it.'}</span>
					{#if pk.share != null}{@render owned(pk.share)}{/if}
					{#if pct != null && pk.progress != null && pk.goal != null}
						<div class="prog" role="progressbar" aria-label="Progress" aria-valuemin="0" aria-valuemax={pk.goal} aria-valuenow={pk.progress}>
							<span class="track"><b style:width="{pct}%"></b></span>
							<span class="count"><b>{pk.progress.toLocaleString('en')}</b> / {pk.goal.toLocaleString('en')}</span>
						</div>
						<span class="muted xs">{pct}% there · {(pk.goal - pk.progress).toLocaleString('en')} to go</span>
					{/if}
				{:else}
					<span class="muted small">Pick one to see what it takes.</span>
				{/if}
			</div>
		{/snippet}

		<div class="tabs" role="tablist" aria-label="Profile">
			{#each TABS as t (t.id)}
				<button type="button" role="tab" id="tab-{t.id}" aria-selected={tab === t.id} aria-controls="panel-{t.id}" class:on={tab === t.id} onclick={() => (tab = t.id)}
					>{#if 'short' in t}<span class="long">{t.label}</span><span class="short">{t.short}</span>{:else}{t.label}{/if}</button
				>
			{/each}
		</div>

		<div
			class="tabpanel"
			role="tabpanel"
			id="panel-{tab}"
			aria-labelledby="tab-{tab}"
			tabindex="-1"
			bind:this={panelEl}
			ontouchstart={swipeStart}
			ontouchmove={swipeMove}
			ontouchend={swipeEnd}
			ontouchcancel={swipeEnd}
		>
			{#if tab === 'overview'}
				<div class="grid fill overview" use:fillWindow>
					<div class="col">
						<section class="card party" aria-labelledby="party-h" use:fitDrops>
							<div class="between"><h2 id="party-h">Party · {profile.party.length} of 6</h2></div>
								<PartyCards party={profile.party} hpPercents={row.party?.map((m) => m.hpPercent)} fill />
						</section>
					</div>
					<div class="col linkcol">
						<!-- Link cable: the heart of v2. Record, trades, who they linked with, the Link achievements, and the buttons. -->
						<section class="card linkcard" aria-labelledby="link-h" use:fitDrops>
							<div class="between">
								<h2 id="link-h" class="linkh">
									<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true"
										><path d="M9 7H6a5 5 0 0 0 0 10h3M15 7h3a5 5 0 0 1 0 10h-3M8 12h8" /></svg
									>Link cable
								</h2>
								{#if closed}
									<span class="chip small-chip lock-chip"
										><svg viewBox="0 0 24 24" width="12" height="12" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" aria-hidden="true"
											><rect x="5" y="11" width="14" height="10" rx="2" /><path d="M8 11V7a4 4 0 0 1 8 0v4" /></svg
										>Locked</span
									>
								{:else}
									<span class="chip small-chip status-{status.kind}"><span class="status-dot"></span>{status.label}</span>
								{/if}
							</div>
							{#if closed}
								<CableClubLocked step={row?.cableClub ?? 0} who={you ? undefined : nameOf(id)} />
							{:else}
							<!-- The record: a win-rate ring beside won / lost / trades. -->
							{@const fought = lr.wins + lr.losses}
							{@const rate = fought ? Math.round((lr.wins * 100) / fought) : 0}
							<div class="record">
								<div class="winring" style:--p="{rate}%" class:none={!fought} role="img" aria-label={fought ? `${rate}% of link battles won` : 'No link battles yet'}>
									<span><b>{fought ? `${rate}%` : '—'}</b><small>{fought ? 'won' : 'no battles'}</small></span>
								</div>
								<dl class="linkstats">
									<div><dt>Won</dt><dd class="w">{lr.wins}</dd></div>
									<div><dt>Lost</dt><dd class="l">{lr.losses}</dd></div>
									<div><dt>Trades</dt><dd class="t">{lr.trades}</dd></div>
								</dl>
							</div>
							<div class="col tight" data-drop="4">
								<span class="label">Linked with</span>
								{#if partners.length}
									<ul class="partners">
										{#each partners.slice(0, 4) as p (p)}
											<li><a href="/pib/{encodeURIComponent(p)}"><Avatar user={p} size={22} /><span>{nameOf(p)}</span></a></li>
										{/each}
										{#if partners.length > 4}<li class="more muted xs">+{partners.length - 4}</li>{/if}
									</ul>
								{:else}
									<span class="nobody muted small">Nobody yet. A trade or a battle puts them here.</span>
								{/if}
							</div>
							{#if linkAch.length}
								<div class="col tight" data-drop="7">
									<div class="between"><span class="label">Link achievements</span><span class="muted xs">{gotLink} of {linkAch.length}</span></div>
									<span class="achbar" aria-hidden="true"><b style:width="{(gotLink * 100) / linkAch.length}%"></b></span>
									<!-- One row of balls; hovering, focusing or tapping one shows its card under the row (tap again to
									     close). The full cards are in the Achievements tab. -->
									<ul class="linkballs">
										{#each linkAch as a (a.id)}
											<li class:got={a.unlocked}>
												<button
													type="button"
													class:on={peek === a.id}
													aria-label="{a.name ?? 'Hidden achievement'}, {a.unlocked ? 'unlocked' : 'locked'}"
													aria-expanded={peek === a.id}
													onpointerenter={(e) => e.pointerType === 'mouse' && !pinned && (peek = a.id)}
													onpointerleave={(e) => e.pointerType === 'mouse' && !pinned && (peek = null)}
													onfocus={() => !pinned && (peek = a.id)}
													onblur={() => !pinned && (peek = null)}
													onclick={() => {
														pinned = pinned === a.id ? null : a.id;
														peek = pinned;
													}}><RarityBall rarity={a.rarity} locked={!a.unlocked} size={24} /></button
												>
											</li>
										{/each}
									</ul>
									{#if peeked}
										<div class="peek floating {peeked.rarity ?? 'common'}" role="status">
											<div class="between">
												<b>{peeked.name ?? '???'}</b>
												<span class="xs">{peeked.unlocked ? 'Unlocked' : 'Locked'} · {peeked.points} pts</span>
											</div>
											<span class="muted small">{peeked.description ?? 'A secret, until someone unlocks it.'}</span>
											{#if peeked.share != null}{@render owned(peeked.share)}{/if}
										</div>
									{/if}
								</div>
							{/if}
							<div class="col tight" data-drop="6">
								<div class="between">
									<span class="label">Recent links</span>
									<button type="button" class="history" onclick={() => (historyOpen = true)}>
										<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
											><path d="M3 12a9 9 0 1 0 3-6.7L3 8M3 3v5h5M12 7v5l3 2" /></svg
										>Link history</button
									>
								</div>
								{#if recentLinks?.length}
									<ul class="recent-links">
										{#each recentLinks as e, i (i)}
											<li data-drop={i ? 4 - i : 5}>
												<span class="rk {e.kind === 'BATTLE' ? (e.result === 'WIN' ? 'win' : 'loss') : 'trade'}"
													>{e.kind === 'BATTLE' ? (e.result === 'WIN' ? 'Won' : 'Lost') : e.kind === 'WONDER' ? 'Wonder' : 'Trade'}</span
												>
												{#if e.partner}<span class="rp"><Avatar user={e.partner} size={20} /><span>{nameOf(e.partner)}</span></span>{:else}<span class="rp muted">someone</span>{/if}
												<span class="muted xs">{ago(Date.now() - e.at)}</span>
											</li>
										{/each}
									</ul>
								{:else if recentLinks}
									<span class="nobody muted small">No link battles or trades kept yet.</span>
								{/if}
							</div>
							<LinkHistory bind:open={historyOpen} user={id} {you} />
							{#if !you}
								<div class="offers pushed">
									<button
										type="button"
										class="btn primary grow"
										disabled={busy || theyBusy || meClosed}
										onclick={() => act('POST', '/link/challenges', { userId: id, kind: 'TRADE' })}><KindIcon kind="TRADE" />Offer trade</button
									>
									<button
										type="button"
										class="btn grow battle"
										disabled={busy || theyBusy || meClosed}
										onclick={() => act('POST', '/link/challenges', { userId: id, kind: 'BATTLE' })}><KindIcon kind="BATTLE" />Challenge</button
									>
								</div>
								{#if waiting}<span class="muted xs" role="status">Waiting for <Name user={id} /> to answer… {left(waiting.expiresAt)} s</span>{/if}
								{#if meClosed}<span class="muted xs" data-drop="1">Your Cable Club isn't open yet: bring Mr. Pokémon's Mystery Egg back to Prof. Elm first.</span>
								{:else if theyBusy}<span class="muted xs" data-drop="1"><Name user={id} /> is linked with someone right now.</span>
								{:else if ready}<span class="muted xs" data-drop="1"><Name user={id} /> is ready to {ready === 'TRADE' ? 'trade' : 'battle'}.</span>
								{:else if !busy}<span class="muted xs" data-drop="1"><Name user={id} /> sees your offer wherever they are, for a minute.</span>{/if}
								{#if link.error}<span class="error xs" role="alert">{link.error}</span>{/if}
							{:else}
								<span class="pushed"><FindButton onclick={() => (finding = true)} /></span>
								<LinkFinder bind:open={finding} />
							{/if}
							{/if}
						</section>
					</div>
				</div>
			{:else if tab === 'achievements'}
				<section class="card" aria-labelledby="ach-h">
					<div class="between">
						<h2 id="ach-h">Achievements</h2>
						<span class="pager">
							<span class="muted small">{tierFilter ? `${shownAch.filter((a) => a.unlocked).length} of ${shownAch.length} ${tierFilter}` : `${got} of ${achievements.length}`}</span>
						</span>
					</div>
					{#if achievements.length}
						<ul class="legend" aria-label="Rarity tiers">
							{#each tiers as t (t.rarity)}
								<li class="r-{t.rarity}">
									<button
										type="button"
										class:on={tierFilter === t.rarity}
										class:off={tierFilter !== null && tierFilter !== t.rarity}
										aria-pressed={tierFilter === t.rarity}
										title={tierFilter === t.rarity ? 'Show every tier' : `Show only ${t.rarity}`}
										onclick={() => {
											tierFilter = tierFilter === t.rarity ? null : t.rarity;
										}}><RarityBall rarity={t.rarity} size={18} /><span class="tier">{t.rarity}</span><span class="muted">{t.got} of {t.of}</span></button
									>
								</li>
							{/each}
						</ul>
						{#if nextUp.length}
							<div class="next-up">
								<h3 class="xs muted">Next up</h3>
								<ul>
									{#each nextUp as n (n.id)}
										{@const pct = progressPct(n) ?? 0}
										<li>
											<button type="button" class="nu {n.rarity ?? 'common'}" onclick={() => pick(n.category ?? 'Other', n.id, true)}>
												<span class="ring going" style:--p="{pct}%" style:--c="var(--r-{n.rarity ?? 'common'})"><RarityBall rarity={n.rarity} locked size={22} /></span>
												<span class="nu-t">
													<b>{n.name}</b>
													<span class="nu-bar" aria-hidden="true"><b style:width="{pct}%"></b></span>
													<span class="muted xs">{n.progress?.toLocaleString('en')} / {n.goal?.toLocaleString('en')}</span>
												</span>
											</button>
										</li>
									{/each}
								</ul>
							</div>
						{/if}
						<ul class="shelves" class:wide={wide.current}>
							{#each categories as c (c)}
								{@const inCat = shownAch.filter((x) => (x.category ?? 'Other') === c)}
								{@const done = inCat.filter((x) => x.unlocked).length}
								{@const pk = openCat === c ? inCat.find((x) => x.id === achPeek) : undefined}
								{#if inCat.length}
									<li class="shelf" class:open={openCat === c}>
										{#if wide.current}
											<!-- Wide screens: every ball in its row, always; the one picked shows its card under the row. -->
											<div class="shelf-h">
												<b>{c}</b>
												<ul class="mini" aria-label={c}>
													{#each inCat as a (a.id)}
														<li>{@render ball(a, c, 26)}</li>
													{/each}
												</ul>
												<span class="sbar" aria-hidden="true"><b style:width="{(done * 100) / inCat.length}%"></b></span>
												<span class="muted xs">{done} of {inCat.length}</span>
											</div>
											{#if pk}{@render card(pk)}{/if}
										{:else}
											<button
												type="button"
												class="shelf-h"
												aria-expanded={openCat === c}
												onclick={() => {
													openCat = openCat === c ? null : c;
													achPeek = null;
												}}
											>
												<b>{c}</b>
												<span class="sbar" aria-hidden="true"><b style:width="{(done * 100) / inCat.length}%"></b></span>
												<span class="muted xs">{done} of {inCat.length}</span>
												<svg class="chev" viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
													><path d="M6 9l6 6 6-6" /></svg
												>
											</button>
											{#if openCat === c}
												<ul class="trophies">
													{#each inCat as a (a.id)}
														<li>{@render ball(a, c, 30)}</li>
													{/each}
												</ul>
												<!-- Always there while the category is open, so picking a ball never resizes it. -->
												{@render card(pk)}
											{/if}
										{/if}
									</li>
								{/if}
							{/each}
						</ul>
					{:else}
						<p class="muted small">No achievements to show.</p>
					{/if}
				</section>
			{:else if tab === 'badges'}
				<div class="grid badges fill">
					<div class="col">
						<section class="card badgecard" aria-labelledby="badges-h">
							<h2 id="badges-h">Badges</h2>
							{#each [{ label: 'Johto', names: JOHTO, mask: masks.johto, offset: 0 }, { label: 'Kanto', names: KANTO, mask: masks.kanto, offset: 8 }] as region (region.label)}
								<div class="col tight">
									<div class="between xs"><b>{region.label}</b><span class="muted">{bitCount(region.mask)} of 8</span></div>
									<ul class="bdg" aria-label="{region.label} badges">
										{#each region.names as n, j (n)}
											{@const earned = (region.mask & (1 << j)) !== 0}
											{@const label = `${n} Badge: ${earned ? 'earned' : 'not earned'}`}
											<li class:locked={!earned}>
												<button type="button" class:on={pickedBadge === n} title={label} aria-label="{label}. Show its Gym Leader" aria-pressed={pickedBadge === n} onclick={() => (pickedBadge = pickedBadge === n ? null : n)}>
													{#if broken[n]}
														<span class="letter" aria-hidden="true">{n[0]}</span>
													{:else}
														<img src={art(n, region.offset + j)} alt="" onerror={() => (broken[n] = true)} />
													{/if}
												</button>
											</li>
										{/each}
									</ul>
									{#if region.offset === 0}
										<span class="muted xs">{johto ? `Latest: ${JOHTO[johto - 1]} Badge` : 'No badges yet'}{johto < 8 ? ` · next: ${JOHTO[johto]}` : ''}</span>
									{/if}
								</div>
							{/each}
							{#if pickedBadge}
								{@const earned = (() => {
									const j = JOHTO.indexOf(pickedBadge);
									return j >= 0 ? (masks.johto & (1 << j)) !== 0 : (masks.kanto & (1 << KANTO.indexOf(pickedBadge))) !== 0;
								})()}
								<div class="leader" role="region" aria-label="{pickedBadge} Badge's Gym Leader">
									{#if leader && !leader.leader}
										<div class="leader-h">
											<span class="leader-pic mystery" aria-hidden="true">?</span>
											<div class="col tight">
												<b class="leader-name">???</b>
												<span class="muted small">{leader.gym} Gym · {leader.badge} Badge</span>
												<span class="chips"><span class="chip">Not beaten yet</span></span>
											</div>
										</div>
										<span class="muted small">Win the {leader.badge} Badge to meet its Gym Leader and their team.</span>
									{:else if leader}
										<div class="leader-h">
											<img class="leader-pic" src="/api/v1/players/{encodeURIComponent(id)}/leaders/{leader.trainerClass}.png" alt="" />
											<div class="col tight">
												<b class="leader-name">{leader.leader}</b>
												<span class="muted small">{leader.gym} Gym · {leader.badge} Badge</span>
												<span class="chips"
													><span class="chip type-{leader.type?.toLowerCase()}">{leader.type}</span><span class="chip" class:won={earned}>{earned ? 'Beaten' : 'Not beaten yet'}</span></span
												>
											</div>
										</div>
										<ul class="leader-team" aria-label="{leader.leader}'s team">
											{#each leader.team as m, i (i)}
												<li>
													<img src="/api/v1/game/icons/{m.species}.png" alt="" />
													<span class="col tight">
														<b>{m.name} <span class="muted">Lv {m.level}</span></b>
														{#if m.moves.length}<span class="muted xs">{m.moves.join(' · ')}</span>{/if}
														{#if m.item}<span class="muted xs">holds {m.item}</span>{/if}
													</span>
												</li>
											{/each}
										</ul>
									{:else if leaders}
										<span class="muted small">No Gym Leader to show for this game.</span>
									{:else}
										<span class="muted small">Loading…</span>
									{/if}
								</div>
							{:else}
								<div class="pick-hint"><span aria-hidden="true">👆</span><span class="muted small">Pick a badge to see its Gym Leader and team.</span></div>
							{/if}
						</section>
					</div>
					<div class="col">
						<section class="card stats" aria-labelledby="stats-h">
							<h2 id="stats-h">Stats</h2>
							<div class="hero-stats">
								<div class="tile big">
									<span class="tl"><span aria-hidden="true">📕</span> Pokédex</span>
									<span class="tv">{profile.stats.caught}<small> / 251</small></span>
									<span class="meter" aria-hidden="true"><b style:width="{(profile.stats.caught * 100) / 251}%"></b><i style:width="{(profile.stats.seen * 100) / 251}%"></i></span>
									<span class="muted xs">caught · {profile.stats.seen} seen</span>
								</div>
								<div class="tile big">
									<span class="tl"><span aria-hidden="true">🏅</span> Badges</span>
									<span class="tv">{johto + bitCount(masks.kanto)}<small> / 16</small></span>
									<span class="meter" aria-hidden="true"><b style:width="{((johto + bitCount(masks.kanto)) * 100) / 16}%"></b></span>
									<span class="muted xs">{johto} Johto · {bitCount(masks.kanto)} Kanto</span>
								</div>
								<div class="tile big">
									<span class="tl"><span aria-hidden="true">⭐</span> Achievements</span>
									<span class="tv">{row.achievementsUnlocked}{#if achievements.length}<small> / {achievements.length}</small>{/if}</span>
									<span class="meter" aria-hidden="true"><b style:width="{achievements.length ? (row.achievementsUnlocked * 100) / achievements.length : 0}%"></b></span>
									<span class="muted xs">{row.achievementPoints.toLocaleString()} pts</span>
								</div>
							</div>
							{#if profile.reign}
								{@const r = profile.reign}
								{@const record = medals.includes('longest-reign')}
								<div class="reign" class:record>
									<span class="reign-medal"><Medals ids={['longest-reign']} size={40} /></span>
									<div class="reign-main">
										<span class="tl">Longest run at #1</span>
										<span class="tv">{duration(r.to - r.from)}</span>
										<span class="muted xs">{#if r.current}Since {when(r.from)}{:else}{when(r.from)} – {when(r.to)}{/if}</span>
									</div>
									<div class="reign-tags">
										{#if r.current}<span class="tag live"><i aria-hidden="true"></i>On top now</span>{/if}
										{#if record}<span class="tag gold">The record</span>{/if}
									</div>
								</div>
							{/if}
							<div class="tiles">
								{#if profile.stats.playTime ?? row.playTime}
									<div class="tile"><span class="tl">Playtime</span><span class="tv">{hours(profile.stats.playTime ?? row.playTime ?? '')}</span></div>
								{/if}
								<div class="tile">
									<span class="tl">Party</span>
									{#if profile.party.length}
										<span class="party-icons">{#each profile.party as m, i (i)}<img src="/api/v1/game/icons/{m.egg ? 253 : m.species}.png" alt={m.egg ? 'Egg' : m.name} title={m.egg ? 'Egg' : `${m.nickname || m.name} Lv ${m.level}`} />{/each}</span>
									{:else}
										<span class="muted small">Empty</span>
									{/if}
								</div>
								{#if top}
									<div class="tile">
										<span class="tl">Top Pokémon</span>
										<span class="top-mon"><img src="/api/v1/game/icons/{top.species}.png" alt="" /><span class="col tight"><b>{top.nickname || top.name}</b><span class="muted xs">Lv {topLevel(profile.party)}</span></span></span>
									</div>
								{/if}
								<div class="tile">
									<span class="tl">Link battles</span>
									<span class="tv">{lr.wins}<small>W</small> {lr.losses}<small>L</small></span>
									{#if lr.wins + lr.losses}
										<span class="meter win" aria-hidden="true"><b style:width="{(lr.wins * 100) / (lr.wins + lr.losses)}%"></b></span>
										<span class="muted xs">{Math.round((lr.wins * 100) / (lr.wins + lr.losses))}% won</span>
									{/if}
								</div>
								<div class="tile"><span class="tl">Trades</span><span class="tv">{lr.trades}</span></div>
								<div class="tile">
									<span class="tl">Linked with</span>
									{#if partners.length}
										<span class="pals">{#each partners as p (p)}<a href="/pib/{encodeURIComponent(p)}" title={nameOf(p)}><Avatar user={p} size={26} /></a>{/each}</span>
										<span class="muted xs">{players(partners.length)}</span>
									{:else}
										<span class="muted small">Nobody yet</span>
									{/if}
								</div>
							</div>
						</section>
					</div>
				</div>
			{:else}
				<section class="card" aria-labelledby="recent-h">
					<h2 id="recent-h">Recent</h2>
					<Activity events={profile.recent} limit={8} label="Recent" />
				</section>
			{/if}
		</div>
	{/if}
</SubPage>

<style>
	h2 {
		margin: 0;
		font-size: 12px;
		font-weight: 600;
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
	}
	p {
		margin: 0;
	}
	ul {
		margin: 0;
		padding: 0;
		list-style: none;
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
	.error {
		color: var(--danger);
	}
	.num {
		font-variant-numeric: tabular-nums;
	}
	.crumb {
		display: flex;
		gap: 8px;
		align-items: center;
		font-size: 13px;
	}
	.crumb a {
		color: var(--link);
		font-weight: 600;
		text-decoration: none;
	}
	a:focus-visible,
	button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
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
	.row {
		display: flex;
		align-items: center;
		gap: 12px;
		min-width: 0;
	}
	.row.wrap {
		flex-wrap: wrap;
		gap: 8px;
	}
	.tight {
		gap: 4px;
	}
	.col {
		display: flex;
		flex-direction: column;
		gap: 16px;
		min-width: 0;
	}
	.col.tight {
		gap: 6px;
	}
	.col.end {
		align-items: flex-end;
	}
	.between {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
		flex-wrap: wrap;
	}
	.grow {
		flex: 1;
		min-width: 0;
	}
	.ell {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.hero {
		flex-direction: row;
		flex-wrap: wrap;
		align-items: center;
		justify-content: space-between;
		gap: 20px;
	}
	.numbers {
		align-items: stretch;
		justify-content: flex-end;
	}
	.trainer-slot {
		display: flex;
		width: min(300px, 100%);
	}
	/* Wide screens: the trainer card and the points side by side whatever the trainer card says (its row is sized by
	   its content, so a short "Saved: blue." used to wrap the points under it and grow the header). */
	@media (min-width: 900px) {
		.row.wrap.numbers {
			flex-wrap: nowrap;
			flex: none;
		}
		.trainer-slot,
		.summary-slot {
			flex: none;
		}
		/* Plain widths: a percentage (min(300px, 100%)) sized this row by its text's full length (870px), which
		   wrapped it under the name and grew the header. */
		.trainer-slot {
			width: 300px;
		}
		.summary-slot {
			width: 340px;
		}
	}
	/* Between phones and wide screens (a phone held sideways, tablets): the cards wrap under the name; give them the
	   full row, half each, instead of a lopsided right-hand pair. */
	@media (min-width: 641px) and (max-width: 1180px) {
		.row.wrap.numbers {
			flex: 1 1 100%;
			flex-wrap: nowrap;
		}
		.trainer-slot,
		.summary-slot {
			flex: 1 1 0;
			width: auto;
			min-width: 0;
		}
	}
	.no-game {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 10px;
		padding: 48px 24px;
		text-align: center;
	}
	.empty-game {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 10px;
		box-sizing: border-box;
		width: 100%;
		max-width: 520px;
		margin-top: 6px;
		padding: 20px 18px;
		border: 1px dashed var(--border-strong);
		border-radius: 14px;
		background: var(--sunk);
	}
	.empty-game .carts {
		display: flex;
		gap: 8px;
	}
	.empty-game .carts svg:nth-child(2) {
		translate: 0 -4px;
	}
	.empty-title {
		font-size: 16px;
	}
	.empty-game p {
		color: var(--muted);
		font-size: 14px;
		line-height: 20px;
	}
	.fills {
		display: flex;
		flex-wrap: wrap;
		justify-content: center;
		gap: 6px;
		margin: 0;
		padding: 0;
		list-style: none;
	}
	.fills li {
		padding: 3px 10px;
		border-radius: 999px;
		border: 1px solid var(--border);
		background: var(--panel);
		font-size: 12px;
		font-weight: 600;
	}
	@media (max-width: 640px) {
		.no-game .actions {
			width: 100%;
			flex-direction: column;
		}
		.no-game .actions .btn {
			justify-content: center;
		}
	}
	.no-game p {
		margin: 0;
		max-width: 460px;
	}
	.no-game .actions {
		display: flex;
		gap: 10px;
		flex-wrap: wrap;
		justify-content: center;
		margin-top: 8px;
	}
	.no-game .btn {
		display: inline-flex;
		align-items: center;
		height: 38px;
		padding: 0 16px;
		border-radius: 10px;
		border: 1px solid var(--border-strong);
		background: var(--panel);
		color: var(--text);
		font-weight: 600;
		font-size: 14px;
		text-decoration: none;
	}
	.no-game .btn:hover {
		border-color: var(--accent-text);
	}
	.no-game .btn.primary {
		background: var(--accent);
		border-color: var(--accent);
		color: var(--ink);
	}
	.no-game .btn.primary:hover {
		background: var(--accent-hover);
	}
	.no-game .btn:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.who {
		gap: 18px;
	}
	/* The nickname block has the @username under it: line the medals up with the name and its pencil (32px). */
	.name-row {
		gap: 8px;
		flex-wrap: wrap;
		align-items: flex-start;
	}
	.name-row :global(.medals) {
		margin-top: 1px;
	}
	.trainer-line {
		display: inline-flex;
		align-items: center;
		gap: 4px;
	}
	.medals-phone {
		display: none;
		margin-left: 6px;
	}
	.av {
		position: relative;
		flex: none;
		display: flex;
	}
	.av .status-dot {
		position: absolute;
		right: -2px;
		bottom: -2px;
		width: 16px;
		height: 16px;
		box-sizing: border-box;
		border: 3px solid var(--panel);
	}
	.pin {
		color: var(--accent-text);
	}
	.numbers {
		gap: 24px;
	}
	.pts {
		font-weight: 700;
		font-variant-numeric: tabular-nums;
	}
	.pts.big {
		font-size: 26px;
	}
	.chip {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		padding: 3px 9px;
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
	.btn {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		gap: 6px;
		box-sizing: border-box; /* full-width buttons stay inside their card */
		height: 38px;
		padding: 0 14px;
		border-radius: 8px;
		border: 1px solid var(--border-strong);
		background: transparent;
		color: var(--text);
		font-weight: 600;
		white-space: nowrap;
	}
	.btn.primary {
		background: var(--accent);
		border-color: var(--accent);
		color: var(--ink);
	}
	.btn:disabled {
		opacity: 0.45;
		cursor: not-allowed;
	}

	/* The ball's card floats under the balls (over what follows), so nothing below moves when it opens. */
	.col.tight:has(> .linkballs) {
		position: relative;
	}
	.peek.floating {
		position: absolute;
		left: 0;
		right: 0;
		top: calc(100% + 6px);
		z-index: 5;
		box-shadow: 0 10px 28px rgb(0 0 0 / 0.4);
		background: var(--panel);
	}
	.linkballs {
		list-style: none;
		margin: 2px 0 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(34px, 1fr));
		justify-items: center;
		gap: 6px;
	}
	.linkballs li {
		display: inline-flex;
		border-radius: 50%;
		border: 1px solid var(--border);
	}
	.linkballs button {
		display: inline-flex;
		padding: 4px;
		border: none;
		border-radius: 50%;
		background: none;
		cursor: pointer;
	}
	.linkballs button.on {
		outline: 2px solid var(--accent-text);
		outline-offset: 1px;
	}
	.linkballs button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.owned {
		display: flex;
		align-items: center;
		gap: 8px;
		color: var(--muted);
	}
	.owned b {
		color: var(--text);
	}
	.obar {
		flex: none;
		width: 64px;
		height: 4px;
		border-radius: 999px;
		background: var(--border);
		overflow: hidden;
	}
	.obar b {
		display: block;
		height: 100%;
		background: var(--c, var(--accent));
	}
	/* The ball's card: its name, what it takes, locked or not, framed in its rarity's colour. */
	.peek {
		--c: var(--r-common);
		display: flex;
		flex-direction: column;
		gap: 4px;
		padding: 10px 12px;
		border-radius: 10px;
		border: 1px solid color-mix(in srgb, var(--c) 60%, var(--border));
		border-left: 3px solid var(--c);
		background: var(--sunk);
	}
	.peek.uncommon {
		--c: var(--r-uncommon);
	}
	.peek.rare {
		--c: var(--r-rare);
	}
	.peek.epic {
		--c: var(--r-epic);
	}
	.peek.legendary {
		--c: var(--r-legendary);
	}
	.linkballs li.got {
		border-color: var(--accent-text);
		background: var(--accent-tint);
	}
	.tabs {
		display: flex;
		gap: 4px;
		border-bottom: 1px solid var(--border);
		overflow-x: auto;
	}
	.tabs button {
		padding: 10px 16px;
		border: none;
		border-bottom: 3px solid transparent;
		background: none;
		color: var(--muted);
		font: inherit;
		font-size: 14px;
		font-weight: 600;
		white-space: nowrap;
		cursor: pointer;
	}
	.tabs .short {
		display: none;
	}
	.tabs button:hover {
		color: var(--text);
	}
	.tabs button.on {
		color: var(--accent-text);
		border-bottom-color: var(--accent);
	}
	.tabs button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: -3px;
	}
	.tabpanel {
		min-width: 0;
	}
	.grid {
		display: grid;
		grid-template-columns: minmax(0, 1fr) minmax(280px, 360px);
		gap: 20px;
		align-items: start;
	}
	/* Badges at their size (8 x 64px), the stats taking the rest. */
	.grid.badges {
		grid-template-columns: auto minmax(0, 1fr);
	}
	/* Overview: the party card runs as tall as the link card, its six slots sharing the height. */
	.grid.fill {
		align-items: stretch;
	}
	.grid.fill > .col > .card {
		flex: 1;
	}
	.party,
	.stats {
		height: 100%;
		box-sizing: border-box;
	}
	/* Link cable: a blue glow under its title, the record as a win-rate ring beside the numbers, partners as chips,
	   the newest links, and the buttons held to the bottom of the card. */
	.linkcard {
		border-color: var(--link);
		box-shadow: inset 0 3px 0 var(--link);
		background:
			radial-gradient(120% 70% at 0% 0%, color-mix(in srgb, var(--link) 14%, transparent), transparent 60%),
			var(--panel);
	}
	.linkh {
		display: inline-flex;
		align-items: center;
		gap: 8px;
		color: var(--link);
	}
	.small-chip {
		font-size: 12px;
		padding: 2px 8px;
	}
	.record {
		display: flex;
		align-items: center;
		gap: 14px;
		padding: 10px 14px;
		border-radius: 14px;
		background: var(--sunk);
		border: 1px solid var(--border);
	}
	.winring {
		--won: var(--grass, #3fae4a);
		flex: none;
		display: grid;
		place-items: center;
		width: 64px;
		height: 64px;
		border-radius: 50%;
		background: conic-gradient(var(--won) var(--p), color-mix(in oklab, var(--danger) 70%, transparent) 0);
		box-shadow: 0 0 18px color-mix(in srgb, var(--won) 22%, transparent);
	}
	.winring.none {
		background: var(--border);
		box-shadow: none;
	}
	.winring > span {
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		width: 50px;
		height: 50px;
		border-radius: 50%;
		background: var(--sunk);
		line-height: 1.1;
	}
	.winring b {
		font-size: 15px;
		font-weight: 800;
		font-variant-numeric: tabular-nums;
	}
	.winring small {
		font-size: 10px;
		color: var(--muted);
		text-transform: uppercase;
		letter-spacing: 0.08em;
	}
	.linkstats {
		flex: 1;
		min-width: 0;
		margin: 0;
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
	}
	.linkstats > div {
		display: flex;
		flex-direction: column-reverse;
		align-items: center;
		gap: 4px;
	}
	.linkstats > div + div {
		border-left: 1px dashed var(--border);
	}
	.linkstats dt {
		font-size: 11px;
		font-weight: 700;
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.linkstats dd {
		margin: 0;
		font-size: 24px;
		font-weight: 800;
		line-height: 1;
		font-variant-numeric: tabular-nums;
	}
	.linkstats dd.w {
		color: var(--grass, #3fae4a);
	}
	.linkstats dd.l {
		color: var(--danger);
	}
	.linkstats dd.t {
		color: var(--link);
	}
	.label {
		font-size: 12px;
		font-weight: 700;
		letter-spacing: 0.06em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.partners {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
		margin: 0;
		padding: 0;
		list-style: none;
	}
	.partners a {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		max-width: 150px;
		padding: 3px 10px 3px 3px;
		border: 1px solid var(--border);
		border-radius: 999px;
		background: var(--sunk);
		color: var(--text);
		font-size: 13px;
		font-weight: 600;
		text-decoration: none;
	}
	.partners a span {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.partners a:hover {
		border-color: var(--link);
	}
	.partners .more {
		align-self: center;
	}
	.nobody {
		padding: 10px 12px;
		border: 1px dashed var(--border);
		border-radius: 10px;
	}
	.achbar {
		display: block;
		height: 4px;
		border-radius: 999px;
		background: var(--border);
		overflow: hidden;
	}
	.achbar b {
		display: block;
		height: 100%;
		background: var(--accent);
	}
	.history {
		display: inline-flex;
		align-items: center;
		gap: 5px;
		padding: 2px 4px;
		border: none;
		background: none;
		color: var(--link);
		font: 600 12px var(--body-font);
		cursor: pointer;
	}
	.history:hover {
		text-decoration: underline;
	}
	.history:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
		border-radius: 6px;
	}
	.recent-links {
		display: grid;
		gap: 6px;
		margin: 0;
		padding: 0;
		list-style: none;
	}
	.recent-links li {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 7px 10px;
		border-radius: 10px;
		background: var(--sunk);
		border: 1px solid var(--border);
	}
	.rk {
		flex: none;
		min-width: 52px;
		padding: 2px 8px;
		border-radius: 999px;
		font-size: 11px;
		font-weight: 800;
		text-align: center;
		text-transform: uppercase;
		letter-spacing: 0.04em;
	}
	.rk.win {
		background: color-mix(in srgb, var(--grass, #3fae4a) 22%, transparent);
		color: var(--grass, #3fae4a);
	}
	.rk.loss {
		background: color-mix(in srgb, var(--danger) 22%, transparent);
		color: var(--danger);
	}
	.rk.trade {
		background: color-mix(in srgb, var(--link) 22%, transparent);
		color: var(--link);
	}
	.rp {
		flex: 1;
		min-width: 0;
		display: inline-flex;
		align-items: center;
		gap: 6px;
		font-size: 13px;
		font-weight: 600;
	}
	.rp span {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.pushed {
		margin-top: auto;
	}
	/* Desktop: the party sets the row's height and the Link cable card takes exactly that (fitDrops gives up parts
	   that don't fit), so the profile never scrolls for it. Stacked (narrow), it grows with its content. */
	@media (min-width: 761px) {
		/* The row is exactly the window's room (fillWindow); the party gives up its stat rows, then moves (fitDrops).
		   On a tall monitor it stops growing (max-height wins over fillWindow's height), so cards never stretch empty. */
		.overview {
			max-height: 720px;
		}
		.overview .party {
			container-type: size;
			overflow: hidden;
		}
		.linkcol {
			position: relative;
		}
		.linkcol > .linkcard {
			position: absolute;
			inset: 0;
			container-type: size;
			overflow: hidden;
		}
	}
	/* Two equal buttons that always fit the card. */
	.offers {
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 8px;
	}
	/* Challenge in the battle red, as in the Link cable card and Find someone. */
	.offers .btn.battle {
		background: var(--danger);
		border-color: var(--danger);
		color: #fff;
	}
	.lock-chip {
		display: inline-flex;
		align-items: center;
		gap: 4px;
		color: var(--muted);
	}
	.offers .btn {
		min-width: 0;
		overflow: hidden;
		text-overflow: ellipsis;
	}
	.btn.wide {
		width: 100%;
	}
	.summary-slot {
		width: min(340px, 100%);
	}
	/* Pastel type labels with dark ink: the same in both themes. */
	.type {
		font-size: 10px;
		font-weight: 700;
		letter-spacing: 0.04em;
		text-transform: uppercase;
		padding: 2px 6px;
		border-radius: 4px;
		background: var(--t);
		color: #1d1f1c;
	}
	.st {
		padding: 1px 5px;
		border-radius: 4px;
		background: var(--danger);
		color: #fff;
		font-size: 10px;
		font-weight: 700;
	}
	.st-PSN {
		background: #9b5bb5;
	}
	.st-PAR {
		background: #c99a12;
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
	}
	.pager {
		display: inline-flex;
		align-items: center;
		gap: 8px;
	}
	.pg {
		width: 28px;
		height: 28px;
		border-radius: 8px;
		border: 1px solid var(--border-strong);
		background: var(--panel);
		color: var(--text);
		font-size: 16px;
		line-height: 1;
		cursor: pointer;
	}
	.pg:disabled {
		opacity: 0.35;
		cursor: default;
	}
	.pg:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.ach {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(180px, 1fr));
		gap: 10px;
	}
	/* Phones: a row per category, opening to a grid of balls; the ball tapped shows its card (.peek). */
	.shelves {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.shelf {
		border: 1px solid var(--border);
		border-radius: 12px;
		background: var(--sunk);
		overflow: hidden;
	}
	.shelf.open {
		border-color: var(--border-strong);
	}
	.shelf-h {
		width: 100%;
		display: grid;
		grid-template-columns: 1fr 64px auto auto;
		align-items: center;
		gap: 10px;
		padding: 12px 12px;
		border: none;
		background: none;
		color: var(--text);
		font: inherit;
		font-size: 14px;
		text-align: left;
		cursor: pointer;
	}
	.sbar {
		height: 6px;
		border-radius: 999px;
		background: var(--border);
		overflow: hidden;
	}
	.sbar b {
		display: block;
		height: 100%;
		background: var(--accent);
	}
	.chev {
		color: var(--muted);
		transition: rotate 0.15s;
	}
	.open .chev {
		rotate: 180deg;
	}
	.trophies {
		list-style: none;
		margin: 0;
		padding: 4px 10px 10px;
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(84px, 1fr));
		gap: 6px;
	}
	.trophies button {
		width: 100%;
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 4px;
		padding: 8px 2px 6px;
		border: 1px solid transparent;
		border-radius: 10px;
		background: none;
		color: var(--text);
		font: inherit;
		cursor: pointer;
	}
	.trophies button.on {
		border-color: var(--accent-text);
		background: var(--accent-tint);
	}
	/* A locked ball that counts up: a ring around it filled as far as the player got, in its rarity's colour. */
	.ring {
		position: relative;
		display: grid;
		place-items: center;
		padding: 4px;
		border-radius: 50%;
	}
	.ring.going::before {
		content: '';
		position: absolute;
		inset: 0;
		border-radius: 50%;
		background: conic-gradient(var(--c) var(--p), var(--border) 0);
		mask: radial-gradient(farthest-side, transparent calc(100% - 3px), #000 calc(100% - 3px));
	}
	.prog {
		display: flex;
		align-items: center;
		gap: 10px;
		margin-top: 4px;
	}
	.prog .track {
		flex: 1;
		height: 8px;
		border-radius: 999px;
		background: var(--border);
		overflow: hidden;
	}
	.prog .track b {
		display: block;
		height: 100%;
		border-radius: inherit;
		background: var(--c);
	}
	.prog .count {
		font-size: 13px;
		font-variant-numeric: tabular-nums;
		color: var(--muted);
		white-space: nowrap;
	}
	.prog .count b {
		color: var(--text);
		font-size: 15px;
	}
	/* Wide screens: the row is name, every ball, bar, count; the card picked opens under it. */
	.shelves.wide .shelf-h {
		box-sizing: border-box; /* a div here, not a button: its padding would add to width 100% and clip the count */
		grid-template-columns: 120px minmax(0, 1fr) 64px auto;
		cursor: default;
		padding: 8px 12px;
	}
	.mini {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-wrap: wrap;
		gap: 2px;
	}
	.mini button {
		display: grid;
		padding: 0;
		border: 1px solid transparent;
		border-radius: 50%;
		background: none;
		cursor: pointer;
		transition: scale 0.1s;
	}
	.mini button:hover {
		scale: 1.15;
	}
	.mini button.on {
		border-color: var(--accent-text);
		background: var(--accent-tint);
	}
	.mini button.spot {
		outline: 2px solid var(--accent-text);
	}
	.mini button:focus-visible {
		outline: 3px solid var(--accent-text);
	}
	.shelves.wide .peek.slot {
		min-height: 0;
	}
	/* The locked ones closest to done. */
	.next-up {
		margin: 4px 0 12px;
	}
	.next-up h3 {
		margin: 0 0 6px;
		text-transform: uppercase;
		letter-spacing: 0.06em;
		font-weight: 700;
	}
	.next-up ul {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
		gap: 8px;
	}
	.nu {
		--c: var(--r-common);
		width: 100%;
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 8px 10px;
		border: 1px solid var(--border);
		border-left: 3px solid var(--c);
		border-radius: 10px;
		background: var(--sunk);
		color: var(--text);
		font: inherit;
		text-align: left;
		cursor: pointer;
	}
	.nu.uncommon {
		--c: var(--r-uncommon);
	}
	.nu.rare {
		--c: var(--r-rare);
	}
	.nu.epic {
		--c: var(--r-epic);
	}
	.nu.legendary {
		--c: var(--r-legendary);
	}
	.nu:hover {
		border-color: color-mix(in srgb, var(--c) 60%, var(--border));
	}
	.nu:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.nu-t {
		min-width: 0;
		flex: 1;
		display: flex;
		flex-direction: column;
		gap: 3px;
		font-size: 13px;
	}
	.nu-t > b {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.nu-bar {
		height: 4px;
		border-radius: 999px;
		background: var(--border);
		overflow: hidden;
	}
	.nu-bar b {
		display: block;
		height: 100%;
		background: var(--c);
	}
	.trophies button.locked .tn {
		color: var(--muted);
	}
	.trophies button.spot {
		outline: 2px solid var(--accent-text);
	}
	.tn {
		max-width: 100%;
		font-size: 10px;
		line-height: 12px;
		text-align: center;
		overflow: hidden;
		display: -webkit-box;
		-webkit-line-clamp: 2;
		line-clamp: 2;
		-webkit-box-orient: vertical;
	}
	.shelf-h:focus-visible,
	.trophies button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: -3px;
	}
	.peek.slot {
		margin: 0 10px 10px;
		min-height: 84px;
		justify-content: center;
	}
	.peek.slot.empty {
		align-items: center;
		border-style: dashed;
		border-left-width: 1px;
	}
	/* Reached from an activity entry: a ring of light pulses round the achievement, then stays faintly. */
	.ac.spot {
		position: relative;
		z-index: 1;
		outline: 2px solid var(--accent-text);
		outline-offset: 3px;
		animation: spotlight 1.4s ease-out 3;
	}
	@keyframes spotlight {
		0% {
			box-shadow: 0 0 0 0 color-mix(in srgb, var(--accent) 70%, transparent);
			transform: scale(1);
		}
		30% {
			transform: scale(1.03);
		}
		100% {
			box-shadow: 0 0 0 14px color-mix(in srgb, var(--accent) 0%, transparent);
			transform: scale(1);
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.ac.spot {
			animation: none;
		}
	}
	.ac {
		display: flex;
		gap: 10px;
		align-items: flex-start;
		padding: 10px;
		border-radius: 10px;
		border: 2px solid var(--r);
	}
	/* Rarity: the frame keeps its colour when locked; only the content dims. */
	.r-common {
		--r: var(--r-common);
	}
	.r-uncommon {
		--r: var(--r-uncommon);
	}
	.r-rare {
		--r: var(--r-rare);
	}
	.r-epic {
		--r: var(--r-epic);
	}
	.r-legendary {
		--r: var(--r-legendary);
	}
	.ac.locked .col {
		opacity: 0.6;
	}
	.legend {
		display: flex;
		flex-wrap: wrap;
		gap: 6px 16px;
		font-size: 12px;
	}
	.legend button {
		display: flex;
		align-items: center;
		gap: 6px;
		padding: 3px 10px 3px 4px;
		border-radius: 999px;
		border: 1px solid transparent;
		background: none;
		color: inherit;
		font: inherit;
		cursor: pointer;
		transition: opacity 150ms, background 150ms;
	}
	.legend button:hover {
		border-color: var(--border-strong);
	}
	.legend button.on {
		border-color: var(--r);
		background: color-mix(in srgb, var(--r) 14%, transparent);
	}
	.legend button.off {
		opacity: 0.45;
	}
	.legend button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.tier {
		font-weight: 700;
		text-transform: capitalize;
		color: var(--r);
	}
	.prog {
		display: flex;
		align-items: center;
		gap: 8px;
	}
	.prog .bar {
		flex: 1;
		height: 4px;
	}
	.prog .bar b {
		background: var(--r);
	}
	.tname {
		font-size: 10px;
		font-weight: 400;
	}
	.bdg {
		display: grid;
		grid-template-columns: repeat(8, minmax(0, 64px));
		gap: 10px;
	}
	.bdg li {
		aspect-ratio: 1;
		display: flex;
		align-items: center;
		justify-content: center;
	}
	.bdg button {
		width: 100%;
		height: 100%;
		display: flex;
		align-items: center;
		justify-content: center;
		padding: 2px;
		border: 2px solid transparent;
		border-radius: 12px;
		background: none;
		cursor: pointer;
		transition: scale 0.1s;
	}
	.bdg button:hover {
		scale: 1.08;
	}
	.bdg button.on {
		border-color: var(--accent);
		background: var(--accent-tint);
	}
	.bdg button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	/* The badge picked: its Gym Leader (their picture from the ROM) and team. */
	.leader {
		margin-top: 4px;
		padding: 12px;
		border: 1px solid var(--border);
		border-radius: 12px;
		background: var(--sunk);
		display: flex;
		flex-direction: column;
		gap: 12px;
	}
	.leader-h {
		display: flex;
		align-items: center;
		gap: 14px;
	}
	.leader-pic {
		width: 84px;
		height: 84px;
		flex: none;
		image-rendering: pixelated;
		border-radius: 10px;
		background: #fff;
	}
	.leader-name {
		font-size: 18px;
	}
	/* Not beaten yet: a question mark where their picture goes. */
	.leader-pic.mystery {
		display: grid;
		place-items: center;
		background: var(--panel);
		border: 1px dashed var(--border-strong);
		color: var(--muted);
		font-size: 36px;
		font-weight: 700;
	}
	.chips {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
	}
	.chip {
		padding: 2px 8px;
		border-radius: 999px;
		border: 1px solid var(--border);
		font-size: 11px;
		font-weight: 700;
	}
	.chip.won {
		border-color: color-mix(in srgb, #3ecf6e 60%, var(--border));
		color: #3ecf6e;
	}
	.leader-team {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
		gap: 8px;
	}
	.leader-team li {
		display: flex;
		align-items: center;
		gap: 8px;
		padding: 6px 8px;
		border-radius: 10px;
		background: var(--panel);
		font-size: 13px;
	}
	.leader-team img,
	.top-mon img {
		width: 44px;
		height: 44px;
		flex: none;
		image-rendering: pixelated;
	}
	/* Stats: three headline numbers with meters, the run at #1 as a banner, then an even grid of the rest. */
	.stats {
		container-type: inline-size;
		display: flex;
		flex-direction: column;
		gap: 12px;
	}
	.hero-stats,
	.tiles {
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		gap: 10px;
	}
	@container (max-width: 460px) {
		.hero-stats,
		.tiles {
			grid-template-columns: repeat(2, minmax(0, 1fr));
		}
		/* The third headline number takes the whole row rather than sitting alone; the run's tags go under it. */
		.hero-stats > :nth-child(3) {
			grid-column: 1 / -1;
		}
		.reign {
			flex-wrap: wrap;
			row-gap: 10px;
		}
		.reign-tags {
			flex-basis: 100%;
			justify-content: flex-start;
		}
	}
	.tile {
		display: flex;
		flex-direction: column;
		gap: 6px;
		padding: 12px 14px;
		border-radius: 12px;
		background: var(--sunk);
		border: 1px solid var(--border);
		min-width: 0;
	}
	.tile.big {
		gap: 8px;
		padding: 14px 16px;
		background: linear-gradient(180deg, color-mix(in srgb, var(--accent) 6%, var(--sunk)), var(--sunk));
	}
	.tile.big .tv {
		font-size: 30px;
	}
	.tile .meter {
		margin-top: auto;
	}
	.tile.big .meter {
		margin-top: 2px;
	}
	.party-icons {
		display: grid;
		grid-template-columns: repeat(6, minmax(0, 1fr));
		gap: 2px;
	}
	.party-icons img {
		width: 100%;
		max-width: 32px;
		aspect-ratio: 1;
		image-rendering: pixelated;
	}
	/* The longest run at #1: violet and gold like its medal, glowing gold while it is the record. */
	.reign {
		display: flex;
		align-items: center;
		gap: 16px;
		padding: 14px 18px;
		border-radius: 14px;
		border: 1px solid color-mix(in srgb, #8a6fe6 50%, var(--border));
		background:
			radial-gradient(120% 160% at 0% 50%, color-mix(in srgb, #8a6fe6 26%, transparent), transparent 60%),
			var(--sunk);
	}
	.reign.record {
		border-color: color-mix(in srgb, #f5c842 70%, var(--border));
		box-shadow: 0 0 18px color-mix(in srgb, #f5c842 18%, transparent), inset 0 1px 0 color-mix(in srgb, #f5c842 30%, transparent);
	}
	.reign-medal {
		display: flex;
		flex: none;
	}
	.reign-main {
		display: flex;
		flex-direction: column;
		gap: 2px;
		flex: 1;
		min-width: 0;
	}
	.reign-tags {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
		justify-content: flex-end;
	}
	.tag {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		padding: 3px 10px;
		border-radius: 999px;
		font-size: 12px;
		font-weight: 800;
		white-space: nowrap;
	}
	.tag.gold {
		background: #f5c842;
		color: #2a1d00;
	}
	.tag.live {
		border: 1px solid color-mix(in srgb, var(--hp-ok) 60%, transparent);
		color: var(--hp-ok);
	}
	.tag.live i {
		width: 7px;
		height: 7px;
		border-radius: 50%;
		background: var(--hp-ok);
		animation: live 1.6s ease-in-out infinite;
	}
	@keyframes live {
		50% {
			opacity: 0.3;
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.tag.live i {
			animation: none;
		}
	}
	/* Badges: the hint fills the card under the badges until one is picked. */
	.badgecard {
		display: flex;
		flex-direction: column;
	}
	.pick-hint {
		flex: 1;
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		gap: 6px;
		min-height: 80px;
		padding: 14px;
		border: 1px dashed var(--border);
		border-radius: 12px;
		text-align: center;
	}
	.tl {
		font-size: 11px;
		font-weight: 700;
		letter-spacing: 0.06em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.tv {
		font-size: 24px;
		font-weight: 800;
		font-variant-numeric: tabular-nums;
		line-height: 1.1;
	}
	.tv small {
		font-size: 13px;
		font-weight: 600;
		color: var(--muted);
	}
	.meter {
		position: relative;
		height: 6px;
		border-radius: 999px;
		background: var(--border);
		overflow: hidden;
	}
	.meter b,
	.meter i {
		position: absolute;
		inset: 0 auto 0 0;
		border-radius: inherit;
	}
	.meter i {
		background: color-mix(in srgb, var(--accent) 35%, transparent);
	}
	.meter b {
		z-index: 1;
		background: var(--accent);
	}
	.meter.win b {
		background: #3ecf6e;
	}
	.meter.win {
		background: color-mix(in srgb, #e5534b 55%, var(--border));
	}
	.top-mon {
		display: flex;
		align-items: center;
		gap: 8px;
		font-size: 14px;
	}
	.pals {
		display: flex;
		flex-wrap: wrap;
		gap: 4px;
	}
	.bdg img {
		width: 100%;
		height: 100%;
		object-fit: contain;
		image-rendering: pixelated;
	}
	.bdg .letter {
		width: 100%;
		height: 100%;
		box-sizing: border-box;
		border-radius: 50%;
		border: 2px solid var(--accent);
		display: flex;
		align-items: center;
		justify-content: center;
		font: 700 11px / 1 var(--pixel-font);
		color: var(--accent-text);
	}
	/* Not earned yet: the same art, greyed out. */
	.bdg .locked img,
	.bdg .locked .letter {
		filter: grayscale(1) brightness(0.55);
		opacity: 0.45;
	}
	@media (max-width: 1180px) {
		.grid.badges {
			grid-template-columns: minmax(0, 1fr);
		}
	}
	@media (max-width: 760px) {
		.grid {
			grid-template-columns: minmax(0, 1fr);
		}
	}
	@media (max-width: 640px) {
		/* Phones: the header as a centred stack (avatar, name, trainer, chips), then the trainer and points cards full
		   width; the tabs share the width instead of scrolling sideways. */
		.hero {
			gap: 14px;
		}
		.who {
			width: 100%;
			flex-direction: column;
			align-items: center;
			gap: 10px;
			text-align: center;
		}
		.who > .col {
			align-items: center;
		}
		/* The medals beside the trainer name: beside the nickname they pushed it off centre. */
		.medals-wide {
			display: none;
		}
		.medals-phone {
			display: inline-flex;
		}
		.who :global(.wrap) {
			justify-content: center;
		}
		.numbers {
			width: 100%;
			flex-direction: column;
			gap: 12px;
		}
		.trainer-slot,
		.summary-slot {
			width: 100%;
		}
		.tabs {
			gap: 0;
			overflow-x: visible;
		}
		.tabs button {
			flex: 1 1 auto;
			padding: 10px 6px;
			font-size: 13px;
		}
		.tabs .long,
		.who .sep {
			display: none;
		}
		.tabs .short {
			display: inline;
		}
	}
</style>
