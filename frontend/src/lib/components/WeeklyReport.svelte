<!-- The weekly report: on Sundays from config.weeklyAt in config.weeklyZone (10:00 Amsterdam) to the end of that day, the first time /play opens and
     after the daily reward has been closed, this week (GET /weekly, from Monday). It tells the week's story, newest
     version first (older reports just show less): a few headline lines, the podium of points, who held #1 and for how
     long (the runs as a strip through the week), the viewer's own week, climbers and fallers, the big moments (Hall of
     Fame, epic and legendary achievements, badges), the best catches, the Pibs' Pokédex firsts, link rivalries, the
     week's rhythm and its blackouts. Once per Sunday per browser (localStorage pppp.weekly:{user} = that date).
     /play?weekly opens it at any time, and so does the daily rewards dialog's "This week's report". Not by itself when the player turned that off (Settings › UI, autoOpen.weekly). -->
<script lang="ts">
	import { page } from '$app/state';
	import { api } from '#lib/api.ts';
	import { session } from '#lib/session.svelte.ts';
	import { config, players } from '#lib/config.svelte.ts';
	import { daily, weekly } from '#lib/daily.svelte.ts';
	import { countdown, eol } from '#lib/eol.svelte.ts';
	import { autoOpen } from '#lib/autoOpen.svelte.ts';
	import { loadTiers, tiers } from '#lib/game.svelte.ts';
	import { loadWords } from '#lib/notes.svelte.ts';
	import { duration } from '#lib/play.ts';
	import { badgeSrc, bestCatches, climbers, dexOf, moments, timeOnTop, TIER_ORDER, type Report, type WeekTop } from '#lib/weekly.ts';
	import { nameOf } from '#lib/pictures.svelte.ts';
	import { nameColor } from '#lib/chat/messages.ts';
	import Avatar from '#lib/components/Avatar.svelte';
	import Name from '#lib/components/Name.svelte';

	const badgeArt = import.meta.glob('../assets/badges/*.png', { eager: true, import: 'default' }) as Record<string, string>;

	let dialog = $state<HTMLDialogElement>();
	let report = $state<Report | null>(null);
	let names = $state<string[]>([]);
	const me = $derived(session.me?.id);
	const mounted = Date.now();

	function show(r: Report) {
		report = r;
		loadTiers();
		loadWords().then((w) => (names = w.words['Pokémon'] ?? []), () => {});
		dialog?.showModal();
		dialog?.focus();
	}

	// The report's clock (config.weeklyZone), whatever the browser's: "Sun", "10:00", "2026-11-29".
	const clock = (o: Intl.DateTimeFormatOptions) => new Intl.DateTimeFormat('en-CA', { timeZone: config.weeklyZone, ...o }).format(new Date());
	const today = () => clock({ year: 'numeric', month: '2-digit', day: '2-digit' });
	const reportTime = () =>
		clock({ weekday: 'short' }) === 'Sun' && clock({ hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }) >= config.weeklyAt;

	$effect(() => {
		const user = me;
		if (!user || daily.open || eol.open || countdown.open) return; // after the daily reward, which can open up to ~4 s in, and the end of service notice
		const forced = page.url.searchParams.has('weekly');
		if (!forced && (!reportTime() || !autoOpen.weekly)) return;
		const key = `pppp.weekly:${user}`;
		const t = setTimeout(
			async () => {
				try {
					if (!forced && localStorage.getItem(key) === today()) return;
				} catch {
					// no storage: show it
				}
				let r: Report;
				try {
					r = await api<Report>('GET', '/weekly');
				} catch {
					return;
				}
				if (daily.open || eol.open || countdown.open) return;
				try {
					localStorage.setItem(key, today());
				} catch {
					// no storage
				}
				show(r);
			},
			Math.max(800, 5000 - (Date.now() - mounted))
		);
		return () => clearTimeout(t);
	});

	// Asked for again (the daily rewards dialog's button): fetched fresh each time.
	$effect(() => {
		if (!weekly.open) return;
		weekly.open = false;
		api<Report>('GET', '/weekly').then(show, () => {});
	});

	const inZone = (ms: number, o: Intl.DateTimeFormatOptions) => new Date(ms).toLocaleString([], { timeZone: config.weeklyZone, ...o });
	const day = (ms: number) => inZone(ms, { month: 'short', day: 'numeric' });
	const weekday = (ms: number) => inZone(ms, { weekday: 'short' });
	const moment = (ms: number) => inZone(ms, { weekday: 'short', hour: '2-digit', minute: '2-digit' });
	const plural = (n: number, one: string, many = `${one}s`) => `${n.toLocaleString()} ${n === 1 ? one : many}`;
	const DAYS = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];
	const icon = (dex: number) => `/api/v1/game/icons/${dex}.png`;

	// The podium in its usual order: 2nd, 1st, 3rd.
	const podium = $derived(report ? [1, 0, 2].filter((i) => report!.top[i]).map((i) => ({ ...report!.top[i], place: i + 1 })) : []);
	const detail = (t: WeekTop) =>
		[t.caught && plural(t.caught, 'caught', 'caught'), t.badges && plural(t.badges, 'badge'), t.achievements && plural(t.achievements, 'achievement')]
			.filter(Boolean)
			.join(' · ');

	// The crown: the runs at #1, the longest, and who held it for how long.
	const span = $derived(report ? report.to - report.from : 1);
	const reigns = $derived(report?.reigns ?? []);
	const longest = $derived(reigns.reduce<(typeof reigns)[number] | null>((a, r) => (!a || r.to - r.from > a.to - a.from ? r : a), null));
	const holders = $derived(timeOnTop(reigns));
	const at = (ms: number) => `${(((ms - report!.from) * 100) / span).toFixed(2)}%`;
	const ticks = $derived(DAYS.map((d, i) => ({ d: d.slice(0, 3), left: ((i * 86_400_000 * 100) / span).toFixed(2) })));

	const moves = $derived(climbers(report?.moves ?? []));
	const highlights = $derived(moments(report?.moments ?? []));
	const catches = $derived(report?.catches && names.length && tiers.list.length ? bestCatches(report.catches, names, tiers.list, 'A').slice(0, 8) : []);
	const legendaries = $derived(catches.filter((c) => c.tier === 'S+' || c.tier === 'S' || c.tier === 'M').length);
	const firsts = $derived(report?.dexFirsts ?? []);
	const firstsShown = $derived(
		names.length
			? [...firsts]
					.map((f) => ({ ...f, dex: dexOf(f.species, names) }))
					.filter((f) => f.dex)
					.sort((a, b) => TIER_ORDER.indexOf(tiers.list[a.dex] ?? 'F') - TIER_ORDER.indexOf(tiers.list[b.dex] ?? 'F'))
					.slice(0, 14)
			: []
	);
	const finder = $derived.by(() => {
		const n = new Map<string, number>();
		firsts.forEach((f) => n.set(f.user, (n.get(f.user) ?? 0) + 1));
		return [...n].sort((a, b) => b[1] - a[1])[0] ?? null;
	});

	// Points per day, the busiest picked out.
	const days = $derived(report?.days ?? []);
	const peak = $derived(days.length ? days.indexOf(Math.max(...days)) : -1);
	const dayMax = $derived(Math.max(1, ...days));

	// The viewer's own week.
	const scorers = $derived((report?.everyone ?? []).filter((t) => t.points > 0));
	const mine = $derived(report?.everyone?.find((t) => t.user === me) ?? null);
	const myPlace = $derived(mine && mine.points > 0 ? scorers.findIndex((t) => t.user === me) + 1 : 0);
	const myLast = $derived(me ? (report?.lastPoints?.[me] ?? null) : null);
	const myMove = $derived(report?.moves?.find((m) => m.user === me) ?? null);
	const myTop = $derived(holders.find((h) => h.user === me)?.ms ?? 0);
	const myCatch = $derived(
		report?.catches && names.length && tiers.list.length ? (bestCatches(report.catches, names, tiers.list, 'F').find((c) => me && c.users.includes(me)) ?? null) : null
	);

	// A few lines that sum the week up.
	const headline = $derived.by(() => {
		if (!report) return [];
		const out: { icon: string; text: string }[] = [];
		if (longest) {
			const all = longest.to - longest.from >= span * 0.95;
			out.push({ icon: '👑', text: `${nameOf(longest.user)} ${all ? 'held #1 all week' : `held #1 the longest: ${duration(longest.to - longest.from)}`}` });
		}
		const w = report.top[0];
		if (w) out.push({ icon: '⭐', text: `${nameOf(w.user)} scored the most: ${w.points.toLocaleString()} pts` });
		const up = moves.up[0];
		if (up) out.push({ icon: '🚀', text: `${nameOf(up.user)} climbed ${plural(up.from - up.to, 'place')} to #${up.to}` });
		else if (legendaries) out.push({ icon: '🐉', text: `${plural(legendaries, 'legendary', 'legendaries')} caught` });
		return out.slice(0, 3);
	});
</script>

{#snippet who(users: string[])}
	<span class="who-list">
		{#each users.slice(0, 3) as u (u)}<Avatar user={u} size={18} />{/each}
		<span>{users.length === 1 ? nameOf(users[0]) : users.length <= 3 ? users.map(nameOf).join(', ') : `${nameOf(users[0])} and ${users.length - 1} more`}</span>
	</span>
{/snippet}

<dialog bind:this={dialog} tabindex="-1" aria-labelledby="weekly-h" onclick={(e) => e.target === dialog && dialog?.close()}>
	{#if report}
		<header class="hero">
			<div>
				<p class="kicker">Weekly report · {day(report.from)} – {day(report.to)}</p>
				<h2 id="weekly-h" class="pixel">{config.brand.players} of the week</h2>
				{#if headline.length}
					<ul class="story">
						{#each headline as h (h.text)}<li><span aria-hidden="true">{h.icon}</span>{h.text}</li>{/each}
					</ul>
				{/if}
				<p class="range">
					{players(report.players)} played{#if report.lastPlayers != null && report.lastPlayers !== report.players}<span class="vs"
							>{report.players > report.lastPlayers ? '▲' : '▼'}{Math.abs(report.players - report.lastPlayers)} on last week</span
						>{/if}
					· {plural(report.totals.caught ?? 0, 'catch', 'catches')} · {plural(report.totals.badges ?? 0, 'badge')} · {plural(report.totals.achievements ?? 0, 'achievement')}
				</p>
			</div>
			<button type="button" class="close" aria-label="Close" onclick={() => dialog?.close()}>
				<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"
					><path d="M6 6l12 12M18 6L6 18" /></svg
				>
			</button>
		</header>

		<div class="body">
			{#if podium.length}
				<ol class="podium" aria-label="Top 3 by points this week">
					{#each podium as t (t.user)}
						<li class="place p{t.place}" style:--i={t.place}>
							<div class="who">
								{#if t.place === 1}<span class="crown" aria-hidden="true">🏆</span>{/if}
								<span class="ring"><Avatar user={t.user} size={t.place === 1 ? 60 : 46} /></span>
								<b class="name"><Name user={t.user} /></b>
								<span class="pts">{t.points.toLocaleString()} pts</span>
								<span class="detail">{detail(t)}</span>
							</div>
							<div class="step" aria-hidden="true"><span class="pixel">{t.place}</span></div>
							<span class="sr">Place {t.place}</span>
						</li>
					{/each}
				</ol>
			{:else}
				<p class="quiet">A quiet week: nobody scored. Next week is yours!</p>
			{/if}

			{#if longest}
				<section class="card crown-card" aria-labelledby="weekly-reign">
					<div class="card-head">
						<span class="icon" aria-hidden="true">👑</span>
						<h3 id="weekly-reign">King of the hill</h3>
						<span class="badge">{plural(Math.max(0, reigns.length - 1), 'lead change')}</span>
					</div>
					<div class="king">
						<span class="ring gold"><Avatar user={longest.user} size={52} /></span>
						<div class="king-text">
							<span class="muted small">Longest run at #1</span>
							<b class="king-name"><Name user={longest.user} /></b>
							<span><b class="long">{duration(longest.to - longest.from)}</b> <span class="muted small">{moment(longest.from)} – {longest.current ? 'still on top' : moment(longest.to)}</span></span>
						</div>
					</div>
					<div class="timeline" role="img" aria-label="Who was first on the scoreboard through the week">
						{#each reigns as r (r.from)}
							<span
								class="seg"
								class:best={r === longest}
								style:left={at(r.from)}
								style:width={at(report.from + (r.to - r.from))}
								style:--c={nameColor(r.user)}
								title="{nameOf(r.user)}: {duration(r.to - r.from)}"
							></span>
						{/each}
					</div>
					<div class="ticks" aria-hidden="true">
						{#each ticks as t (t.d)}<span style:left="{t.left}%">{t.d}</span>{/each}
					</div>
					{#if holders.length > 1}
						<ul class="holders" aria-label="Time at #1">
							{#each holders.slice(0, 4) as h (h.user)}
								<li><i style:background={nameColor(h.user)}></i><Name user={h.user} /><span class="muted">{duration(h.ms)}</span></li>
							{/each}
						</ul>
					{/if}
				</section>
			{/if}

			{#if me && report.everyone}
				<section class="card you" aria-labelledby="weekly-you">
					<div class="card-head">
						<Avatar user={me} size={26} />
						<h3 id="weekly-you">Your week</h3>
						{#if myPlace}<span class="badge">#{myPlace} of {scorers.length} this week</span>{/if}
					</div>
					{#if mine && (mine.points > 0 || myTop > 0 || myMove)}
						<div class="you-grid">
							<div class="ytile">
								<span class="yl">Points</span>
								<b>{mine.points.toLocaleString()}</b>
								{#if myLast != null && myLast !== mine.points}<span class="vs {mine.points > myLast ? 'up' : 'down'}"
										>{mine.points > myLast ? '▲' : '▼'}{Math.abs(mine.points - myLast).toLocaleString()} on last week</span
									>{/if}
							</div>
							<div class="ytile">
								<span class="yl">Scoreboard</span>
								{#if myMove}
									<b>#{myMove.to}</b>
									<span class="vs {myMove.to < myMove.from ? 'up' : 'down'}">{myMove.to < myMove.from ? '▲' : '▼'}{Math.abs(myMove.from - myMove.to)} from #{myMove.from}</span>
								{:else}<b>Held on</b><span class="muted xs">same place as Monday</span>{/if}
							</div>
							<div class="ytile">
								<span class="yl">Days played</span>
								<span class="dots" aria-label="{mine.days ?? 0} of 7 days">{#each Array(7) as _, i (i)}<i class:on={i < (mine.days ?? 0)}></i>{/each}</span>
								<span class="muted xs">{mine.days ?? 0} of 7</span>
							</div>
							{#if myCatch}
								<div class="ytile">
									<span class="yl">Best catch</span>
									<span class="mon"><img src={icon(myCatch.dex)} alt="" />{myCatch.species}</span>
									{#if myCatch.tier}<span class="muted xs">Tier {myCatch.tier}</span>{/if}
								</div>
							{/if}
							{#if mine.rarest}
								<div class="ytile">
									<span class="yl">Best unlock</span>
									<b class="small-b">{mine.rarest}</b>
									<span class="muted xs">{mine.rarestPoints} pts</span>
								</div>
							{/if}
							{#if myTop}
								<div class="ytile gold">
									<span class="yl">At #1</span>
									<b>{duration(myTop)}</b>
								</div>
							{/if}
						</div>
					{:else}
						<p class="muted">You didn't score this week. Next week is yours!</p>
					{/if}
				</section>
			{/if}

			{#if moves.up.length || moves.down.length}
				<section class="card movers" aria-labelledby="weekly-moves">
					<div class="card-head"><span class="icon" aria-hidden="true">📊</span><h3 id="weekly-moves">Climbers & fallers</h3></div>
					<div class="two">
						<ul>
							{#each moves.up as m (m.user)}
								<li><span class="arrow up">▲{m.from - m.to}</span><Avatar user={m.user} size={22} /><span class="mn"><Name user={m.user} /></span><span class="muted xs">#{m.from} → #{m.to}</span></li>
							{/each}
						</ul>
						<ul>
							{#each moves.down as m (m.user)}
								<li><span class="arrow down">▼{m.to - m.from}</span><Avatar user={m.user} size={22} /><span class="mn"><Name user={m.user} /></span><span class="muted xs">#{m.from} → #{m.to}</span></li>
							{/each}
						</ul>
					</div>
				</section>
			{/if}

			{#if highlights.length}
				<section class="card moments" aria-labelledby="weekly-moments">
					<div class="card-head"><span class="icon" aria-hidden="true">✨</span><h3 id="weekly-moments">Big moments</h3></div>
					<ol class="tl">
						{#each highlights as m (m.at + m.title)}
							{@const src = m.badge ? badgeSrc(m.badge, badgeArt) : null}
							<li class="k-{m.kind}">
								<span class="when">{weekday(m.at)}</span>
								<span class="dot" aria-hidden="true">
									{#if src}<img src={src} alt="" />{:else}{m.kind === 'hof' ? '👑' : m.kind === 'legendary' ? '🌟' : '⭐'}{/if}
								</span>
								<span class="what">
									{#if m.kind === 'hof'}
										<span><b>Hall of Fame</b> · {plural(m.users.length, 'Pib')}</span>{@render who(m.users)}
									{:else if m.kind === 'badge'}
										<span><b>{m.title}</b> · {plural(m.users.length, 'Pib')}</span>{@render who(m.users)}
									{:else}
										<span><b>{m.title}</b> <span class="tag {m.kind}">{m.kind}</span></span>{@render who(m.users)}
									{/if}
								</span>
							</li>
						{/each}
					</ol>
				</section>
			{/if}

			{#if catches.length}
				<section class="card catches" aria-labelledby="weekly-catches">
					<div class="card-head">
						<span class="icon" aria-hidden="true">🎯</span>
						<h3 id="weekly-catches">Best catches</h3>
						{#if legendaries}<span class="badge">{plural(legendaries, 'legendary', 'legendaries')}</span>{/if}
					</div>
					<ul class="mons">
						{#each catches as c (c.species)}
							<li class="tier-{c.tier === 'S+' ? 'SS' : c.tier}" title="{c.species}: {c.users.map(nameOf).join(', ')}">
								{#if c.tier}<span class="tl-tag">{c.tier}</span>{/if}
								<img src={icon(c.dex)} alt="" />
								<b>{c.species}</b>
								<span class="muted xs">{c.users.length === 1 ? nameOf(c.users[0]) : plural(c.users.length, 'Pib')}</span>
							</li>
						{/each}
					</ul>
				</section>
			{/if}

			{#if firsts.length}
				<section class="card dex" aria-labelledby="weekly-dex">
					<div class="card-head">
						<span class="icon" aria-hidden="true">📕</span>
						<h3 id="weekly-dex">{plural(firsts.length, 'new species', 'new species')} for the {config.brand.players}' Pokédex</h3>
					</div>
					{#if firstsShown.length}
						<div class="strip">
							{#each firstsShown as f (f.species)}<img src={icon(f.dex)} alt={f.species} title="{f.species}, first caught by {nameOf(f.user)}" />{/each}
							{#if firsts.length > firstsShown.length}<span class="muted xs">+{firsts.length - firstsShown.length}</span>{/if}
						</div>
					{/if}
					{#if finder}<p class="muted small">Most found by <b><Name user={finder[0]} /></b> · {finder[1]} first</p>{/if}
				</section>
			{/if}

			{#if report.rivalries?.length}
				<section class="card rivals" aria-labelledby="weekly-rivals">
					<div class="card-head"><span class="icon" aria-hidden="true">⚔️</span><h3 id="weekly-rivals">Rivalries</h3></div>
					<ul>
						{#each report.rivalries as r (r.a + r.b)}
							<li>
								<span class="side" class:won={r.aWins > r.bWins}><Avatar user={r.a} size={24} /><span class="mn"><Name user={r.a} /></span></span>
								<span class="score pixel">{r.aWins}–{r.bWins}</span>
								<span class="side right" class:won={r.bWins > r.aWins}><span class="mn"><Name user={r.b} /></span><Avatar user={r.b} size={24} /></span>
								{#if r.trades}<span class="trades muted xs">🔁 {plural(r.trades, 'trade')}</span>{/if}
							</li>
						{/each}
					</ul>
				</section>
			{/if}

			<div class="pair">
				{#if days.length && days.some((d) => d > 0)}
					<section class="card rhythm" aria-labelledby="weekly-days">
						<div class="card-head"><span class="icon" aria-hidden="true">📈</span><h3 id="weekly-days">Busiest: {DAYS[peak]}</h3></div>
						<ol class="bars">
							{#each days as d, i (i)}
								<li class:peak={i === peak}>
									<span class="bar" style:height="{Math.max(4, (d * 100) / dayMax)}%" title="{d.toLocaleString()} pts"></span>
									<span class="dn">{DAYS[i][0]}</span>
									<span class="sr">{DAYS[i]}: {d} points</span>
								</li>
							{/each}
						</ol>
					</section>
				{/if}
				<section class="card blackouts" aria-labelledby="weekly-bo">
					<div class="card-head">
						<span class="icon" aria-hidden="true">💀</span>
						<h3 id="weekly-bo">{plural(report.totals.blackouts ?? 0, 'blackout')}</h3>
					</div>
					{#if report.mostBlackouts}
						<p class="small"><b><Name user={report.mostBlackouts.name} /></b> fell {plural(report.mostBlackouts.count, 'time')}</p>
						{#if report.deadliest}<p class="small muted">Deadliest: <b>{report.deadliest.name}</b> ({report.deadliest.count})</p>{/if}
					{:else}
						<p class="muted small">Nobody blacked out. Brave week!</p>
					{/if}
				</section>
			</div>

			<button type="button" class="done" onclick={() => dialog?.close()}>See you next Sunday</button>
		</div>
	{/if}
</dialog>

<style>
	dialog {
		position: fixed;
		inset: 0;
		margin: auto;
		width: min(640px, calc(100vw - 24px));
		max-height: calc(100dvh - 32px);
		overflow-y: auto;
		padding: 0;
		border: 1px solid color-mix(in srgb, var(--accent) 60%, var(--border));
		border-radius: 18px;
		background: var(--panel);
		color: var(--text);
		box-shadow: 0 20px 60px rgb(0 0 0 / 0.45);
		text-align: left;
	}
	dialog:focus {
		outline: none;
	}
	dialog:not([open]) {
		display: none;
	}
	dialog::backdrop {
		background: rgb(8 11 13 / 0.6);
		backdrop-filter: blur(2px);
	}
	.hero {
		display: flex;
		justify-content: space-between;
		align-items: flex-start;
		gap: 12px;
		padding: 22px 22px 18px;
		background:
			radial-gradient(120% 140% at 0% 0%, color-mix(in srgb, var(--accent) 30%, transparent), transparent 60%),
			repeating-linear-gradient(90deg, transparent 0 6px, color-mix(in srgb, var(--accent) 6%, transparent) 6px 7px);
		border-bottom: 1px solid var(--border);
	}
	.kicker {
		margin: 0 0 6px;
		color: var(--accent-text);
		font-size: 11px;
		font-weight: 800;
		letter-spacing: 0.14em;
		text-transform: uppercase;
	}
	h2 {
		margin: 0;
		font-size: 20px;
		line-height: 1.2;
	}
	.story {
		display: grid;
		gap: 4px;
		margin: 12px 0 0;
		padding: 0;
		list-style: none;
		font-size: 15px;
		font-weight: 600;
	}
	.story li {
		display: flex;
		gap: 8px;
	}
	.range {
		margin: 10px 0 0;
		color: var(--muted);
		font-size: 12px;
	}
	.vs {
		margin-left: 4px;
		font-size: 12px;
		font-weight: 700;
		color: var(--muted);
	}
	.vs.up {
		color: var(--hp-ok);
	}
	.close {
		flex: none;
		display: grid;
		place-items: center;
		width: 36px;
		height: 36px;
		padding: 0;
		border: 1px solid var(--border);
		border-radius: 50%;
		background: var(--panel);
		color: var(--text);
		cursor: pointer;
	}
	.body {
		display: flex;
		flex-direction: column;
		gap: 14px;
		padding: 18px 22px 22px;
	}
	.sr {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip: rect(0 0 0 0);
	}
	.muted {
		color: var(--muted);
	}
	.small {
		font-size: 13px;
	}
	.xs {
		font-size: 11px;
	}

	/* The podium: people standing on stepped blocks, gold in the middle. */
	.podium {
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		align-items: end;
		gap: 8px;
		margin: 4px 0 0;
		padding: 0;
		list-style: none;
	}
	.place {
		--metal: #c0c6cf;
		display: flex;
		flex-direction: column;
		align-items: center;
		min-width: 0;
	}
	.p1 {
		--metal: #f2c14e;
	}
	.p3 {
		--metal: #d08a4f;
	}
	.who {
		position: relative;
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 3px;
		max-width: 100%;
		padding-bottom: 10px;
		text-align: center;
	}
	.crown {
		position: absolute;
		top: -20px;
		font-size: 20px;
		transform: rotate(-12deg);
	}
	.ring {
		display: flex;
		flex: none;
		padding: 3px;
		border-radius: 50%;
		background: var(--metal, #f2c14e);
		box-shadow: 0 0 18px color-mix(in srgb, var(--metal, #f2c14e) 45%, transparent);
	}
	.ring.gold {
		--metal: #f2c14e;
	}
	.name {
		max-width: 100%;
		margin-top: 4px;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
		font-size: 15px;
	}
	.pts {
		font-weight: 800;
		color: var(--accent-text);
	}
	.detail {
		color: var(--muted);
		font-size: 11px;
		line-height: 1.3;
	}
	.step {
		width: 100%;
		display: grid;
		place-items: start center;
		padding-top: 8px;
		border-radius: 10px 10px 4px 4px;
		background: linear-gradient(180deg, var(--metal), color-mix(in srgb, var(--metal) 45%, #000));
		color: rgb(0 0 0 / 0.55);
		font-size: 18px;
		transform-origin: bottom;
	}
	.p1 .step {
		height: 64px;
		font-size: 22px;
	}
	.p2 .step {
		height: 44px;
	}
	.p3 .step {
		height: 30px;
	}
	@media (prefers-reduced-motion: no-preference) {
		.step {
			animation: rise 0.5s cubic-bezier(0.2, 0.9, 0.3, 1.2) backwards;
			animation-delay: calc((4 - var(--i)) * 0.12s);
		}
		.who {
			animation: drop 0.45s ease-out backwards;
			animation-delay: calc((4 - var(--i)) * 0.12s + 0.25s);
		}
		.seg {
			animation: grow 0.6s ease-out backwards;
		}
		.bar {
			animation: rise 0.5s ease-out backwards;
		}
	}
	@keyframes rise {
		from {
			transform: scaleY(0);
		}
	}
	@keyframes drop {
		from {
			opacity: 0;
			transform: translateY(-12px);
		}
	}
	@keyframes grow {
		from {
			transform: scaleX(0);
		}
	}
	.quiet {
		margin: 0;
		color: var(--muted);
		text-align: center;
	}

	.card {
		padding: 12px 14px;
		border: 1px solid var(--tone, var(--border));
		border-radius: 12px;
		background: color-mix(in srgb, var(--tone, var(--muted)) 9%, transparent);
	}
	.card-head {
		display: flex;
		align-items: center;
		gap: 8px;
	}
	.card-head .icon {
		font-size: 18px;
	}
	h3 {
		flex: 1;
		margin: 0;
		font-size: 15px;
		font-weight: 700;
	}
	.badge {
		padding: 2px 8px;
		border-radius: 999px;
		background: var(--tone, var(--accent));
		color: #fff;
		font-size: 12px;
		font-weight: 800;
		white-space: nowrap;
	}
	.card p {
		margin: 8px 0 0;
	}
	.who-list {
		display: inline-flex;
		align-items: center;
		gap: 3px;
		min-width: 0;
		color: var(--muted);
		font-size: 12px;
	}
	.who-list > span {
		margin-left: 3px;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.mn {
		min-width: 0;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
		font-weight: 700;
		font-size: 14px;
	}

	/* King of the hill. */
	.crown-card {
		--tone: #f2c14e;
		background:
			radial-gradient(100% 120% at 0% 0%, color-mix(in srgb, #f2c14e 18%, transparent), transparent 60%),
			color-mix(in srgb, #8a6fe6 8%, transparent);
	}
	.crown-card .badge {
		color: #2a1d00;
	}
	.king {
		display: flex;
		align-items: center;
		gap: 14px;
		margin-top: 10px;
	}
	.king-text {
		display: flex;
		flex-direction: column;
		gap: 1px;
		min-width: 0;
	}
	.king-name {
		font-size: 18px;
	}
	.long {
		font-size: 20px;
		color: var(--accent-text);
	}
	.timeline {
		position: relative;
		height: 14px;
		margin-top: 12px;
		border-radius: 7px;
		background: color-mix(in srgb, var(--muted) 15%, transparent);
		overflow: hidden;
	}
	.seg {
		position: absolute;
		top: 0;
		bottom: 0;
		background: var(--c);
		opacity: 0.75;
		transform-origin: left;
	}
	.seg.best {
		opacity: 1;
		box-shadow: inset 0 0 0 2px #f2c14e;
	}
	.ticks {
		position: relative;
		height: 16px;
		margin-top: 2px;
		font-size: 10px;
		color: var(--muted);
	}
	.ticks span {
		position: absolute;
		padding-left: 2px;
		border-left: 1px solid var(--border);
	}
	.holders {
		display: flex;
		flex-wrap: wrap;
		gap: 6px 14px;
		margin: 6px 0 0;
		padding: 0;
		list-style: none;
		font-size: 12px;
	}
	.holders li {
		display: flex;
		align-items: center;
		gap: 5px;
	}
	.holders i {
		width: 10px;
		height: 10px;
		border-radius: 3px;
	}

	/* Your week. */
	.you {
		--tone: var(--accent);
	}
	.you .badge {
		color: var(--ink, #1a1a1a);
	}
	.you-grid {
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		gap: 8px;
		margin-top: 10px;
	}
	.ytile {
		display: flex;
		flex-direction: column;
		gap: 3px;
		padding: 8px 10px;
		border: 1px solid var(--border);
		border-radius: 10px;
		background: var(--panel);
		min-width: 0;
	}
	.ytile.gold {
		border-color: #f2c14e;
	}
	.ytile b {
		font-size: 18px;
		line-height: 1.15;
	}
	.ytile b.small-b {
		font-size: 14px;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.ytile .vs {
		margin: 0;
		font-size: 11px;
	}
	.yl {
		font-size: 10px;
		font-weight: 800;
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.dots {
		display: flex;
		gap: 4px;
		padding: 4px 0;
	}
	.dots i {
		width: 10px;
		height: 10px;
		border-radius: 50%;
		background: var(--border);
	}
	.dots i.on {
		background: var(--accent);
	}
	.mon {
		display: flex;
		align-items: center;
		gap: 4px;
		font-weight: 700;
		font-size: 14px;
		min-width: 0;
	}
	.mon img {
		width: 32px;
		height: 32px;
		margin: -6px 0 -6px -4px;
		image-rendering: pixelated;
	}

	/* Climbers & fallers. */
	.two {
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 12px;
		margin-top: 8px;
	}
	.two ul,
	.rivals ul {
		display: grid;
		gap: 6px;
		margin: 0;
		padding: 0;
		list-style: none;
	}
	.two {
		align-items: start;
	}
	.two li {
		display: flex;
		align-items: center;
		gap: 6px;
		min-width: 0;
	}
	.two li .mn {
		flex: 1;
	}
	.arrow {
		flex: none;
		min-width: 34px;
		font-size: 12px;
		font-weight: 800;
	}
	.arrow.up {
		color: var(--hp-ok);
	}
	.arrow.down {
		color: var(--danger);
	}

	/* Big moments: a timeline. */
	.tl {
		display: grid;
		gap: 2px;
		margin: 8px 0 0;
		padding: 0;
		list-style: none;
	}
	.tl li {
		display: grid;
		grid-template-columns: 34px 30px 1fr;
		align-items: center;
		gap: 8px;
		padding: 4px 0;
		border-bottom: 1px dashed color-mix(in srgb, var(--border) 70%, transparent);
	}
	.tl li:last-child {
		border-bottom: 0;
	}
	.when {
		color: var(--muted);
		font-size: 11px;
		font-weight: 700;
		text-transform: uppercase;
	}
	.dot {
		display: grid;
		place-items: center;
		width: 28px;
		height: 28px;
		border-radius: 50%;
		background: var(--panel);
		border: 1px solid var(--border);
		font-size: 14px;
	}
	.dot img {
		width: 22px;
		height: 22px;
		image-rendering: pixelated;
	}
	.k-hof .dot {
		border-color: #f2c14e;
	}
	.k-legendary .dot {
		border-color: var(--r-legendary, #b07cff);
	}
	.what {
		display: flex;
		flex-direction: column;
		min-width: 0;
		font-size: 14px;
	}
	.tag {
		padding: 0 6px;
		border-radius: 999px;
		font-size: 10px;
		font-weight: 800;
		text-transform: uppercase;
		vertical-align: 1px;
	}
	.tag.legendary {
		background: var(--r-legendary, #b07cff);
		color: #fff;
	}
	.tag.epic {
		background: var(--r-epic, #e0a030);
		color: #1a1a1a;
	}

	/* Best catches: sprites framed by their tier. */
	.catches {
		--tone: var(--r-rare, #4aa3ff);
	}
	.mons {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(96px, 1fr));
		gap: 8px;
		margin: 10px 0 0;
		padding: 0;
		list-style: none;
	}
	.mons li {
		--t: var(--border);
		position: relative;
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 1px;
		padding: 6px 4px;
		border: 1px solid var(--t);
		border-radius: 10px;
		background: color-mix(in srgb, var(--t) 10%, var(--panel));
		text-align: center;
		min-width: 0;
	}
	.mons li.tier-SS {
		--t: #9b6dff;
	}
	.mons li.tier-S {
		--t: #ff7a2f;
	}
	.mons li.tier-M {
		--t: #5ad1c8;
	}
	.mons li.tier-A {
		--t: #f2c14e;
	}
	.mons img {
		width: 40px;
		height: 40px;
		image-rendering: pixelated;
	}
	.mons b {
		font-size: 12px;
		max-width: 100%;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.tl-tag {
		position: absolute;
		top: 4px;
		right: 5px;
		font-size: 10px;
		font-weight: 800;
		color: var(--t);
	}

	/* The Pibs' Pokédex firsts. */
	.dex {
		--tone: #d9474b;
	}
	.strip {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 2px;
		margin-top: 8px;
	}
	.strip img {
		width: 34px;
		height: 34px;
		image-rendering: pixelated;
	}

	/* Rivalries: head to head. */
	.rivals {
		--tone: #e5534b;
	}
	.rivals ul {
		margin-top: 8px;
	}
	.rivals li {
		display: grid;
		grid-template-columns: 1fr auto 1fr;
		align-items: center;
		gap: 10px;
		padding: 6px 8px;
		border-radius: 10px;
		background: var(--panel);
	}
	.side {
		display: flex;
		align-items: center;
		gap: 6px;
		min-width: 0;
		opacity: 0.75;
	}
	.side.right {
		justify-content: flex-end;
	}
	.side.won {
		opacity: 1;
	}
	.score {
		font-size: 16px;
		color: var(--accent-text);
	}
	.trades {
		grid-column: 1 / -1;
		text-align: center;
	}

	/* The week's rhythm and its blackouts, side by side. */
	.pair {
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 10px;
	}
	.rhythm {
		--tone: var(--hp-ok, #3fb950);
	}
	.bars {
		display: grid;
		grid-template-columns: repeat(7, 1fr);
		gap: 4px;
		height: 64px;
		margin: 8px 0 0;
		padding: 0;
		list-style: none;
	}
	.bars li {
		display: flex;
		flex-direction: column;
		justify-content: flex-end;
		align-items: center;
		gap: 2px;
		min-width: 0;
	}
	.bar {
		width: 100%;
		border-radius: 4px 4px 2px 2px;
		background: color-mix(in srgb, var(--tone) 50%, transparent);
		transform-origin: bottom;
	}
	.peak .bar {
		background: var(--tone);
	}
	.dn {
		font-size: 10px;
		color: var(--muted);
	}
	.blackouts {
		--tone: #d9474b;
	}

	.done {
		align-self: center;
		min-width: 220px;
		height: 42px;
		padding: 0 20px;
		border: none;
		border-radius: 999px;
		background: var(--accent);
		color: var(--ink, #1a1a1a);
		font: inherit;
		font-weight: 800;
		cursor: pointer;
	}
	.done:hover {
		filter: brightness(1.05);
	}
	button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	@media (max-width: 520px) {
		.hero,
		.body {
			padding-left: 16px;
			padding-right: 16px;
		}
		.you-grid {
			grid-template-columns: repeat(2, minmax(0, 1fr));
		}
		.two,
		.pair {
			grid-template-columns: 1fr;
		}
	}
</style>
