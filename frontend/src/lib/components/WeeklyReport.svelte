<!-- The weekly report: on Sundays from config.weeklyAt in config.weeklyZone (10:00 Amsterdam) to the end of that day, the first time /play opens and
     after the daily reward has been closed, this week (GET /weekly, from Monday): the three Pibs who scored the most,
     the week's totals, its blackouts (who and to whom) and its rarest achievement. Once per Sunday per browser (localStorage pppp.weekly:{user} = that
     date). /play?weekly opens it at any time, and so does the daily rewards dialog's "This week's report". -->
<script lang="ts">
	import { page } from '$app/state';
	import { api } from '#lib/api.ts';
	import { session } from '#lib/session.svelte.ts';
	import { config, players } from '#lib/config.svelte.ts';
	import { daily, weekly } from '#lib/daily.svelte.ts';
	import Avatar from '#lib/components/Avatar.svelte';
	import Name from '#lib/components/Name.svelte';

	type Top = { user: string; points: number; caught: number; badges: number; achievements: number };
	type Report = {
		from: number;
		to: number;
		top: Top[];
		totals: Record<string, number>;
		players: number;
		rarest: { user: string; name: string; points: number } | null;
		mostBlackouts: { name: string; count: number } | null;
		deadliest: { name: string; count: number } | null;
	};

	let dialog = $state<HTMLDialogElement>();
	let report = $state<Report | null>(null);
	const me = $derived(session.me?.id);
	const mounted = Date.now();

	// The report's clock (config.weeklyZone), whatever the browser's: "Sun", "10:00", "2026-11-29".
	const clock = (o: Intl.DateTimeFormatOptions) => new Intl.DateTimeFormat('en-CA', { timeZone: config.weeklyZone, ...o }).format(new Date());
	const today = () => clock({ year: 'numeric', month: '2-digit', day: '2-digit' });
	const reportTime = () =>
		clock({ weekday: 'short' }) === 'Sun' && clock({ hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }) >= config.weeklyAt;

	$effect(() => {
		const user = me;
		if (!user || daily.open) return; // after the daily reward, which can open up to ~4 s in
		const forced = page.url.searchParams.has('weekly');
		if (!forced && !reportTime()) return;
		const key = `pppp.weekly:${user}`;
		const t = setTimeout(
			async () => {
				try {
					if (!forced && localStorage.getItem(key) === today()) return;
				} catch {
					// no storage: show it
				}
				try {
					report = await api<Report>('GET', '/weekly');
				} catch {
					return;
				}
				if (daily.open) return;
				try {
					localStorage.setItem(key, today());
				} catch {
					// no storage
				}
				dialog?.showModal();
				dialog?.focus();
			},
			Math.max(800, 5000 - (Date.now() - mounted))
		);
		return () => clearTimeout(t);
	});

	// Asked for again (the daily rewards dialog's button): fetched fresh each time.
	$effect(() => {
		if (!weekly.open) return;
		weekly.open = false;
		api<Report>('GET', '/weekly').then(
			(r) => {
				report = r;
				dialog?.showModal();
				dialog?.focus();
			},
			() => {}
		);
	});

	const day = (ms: number) => new Date(ms).toLocaleDateString([], { month: 'short', day: 'numeric' });
	const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`;
	// Shown when above zero; caught and achievements always.
	const STATS: [string, string, string][] = [
		['caught', 'Pokémon caught', '🔴'],
		['achievements', 'Achievements', '⭐'],
		['badges', 'Badges won', '🏅'],
		['seen', 'Pokémon seen', '👀'],
		['linkWins', 'Link battles won', '⚔️'],
		['hallOfFame', 'Hall of Fame', '👑']
	];
	const stats = $derived(report ? STATS.filter(([k]) => k === 'caught' || k === 'achievements' || (report!.totals[k] ?? 0) > 0) : []);
	// The podium in its usual order: 2nd, 1st, 3rd.
	const podium = $derived(report ? [1, 0, 2].filter((i) => report!.top[i]).map((i) => ({ ...report!.top[i], place: i + 1 })) : []);
	const detail = (t: Top) =>
		[t.caught && plural(t.caught, 'caught', 'caught'), t.badges && plural(t.badges, 'badge'), t.achievements && plural(t.achievements, 'achievement')]
			.filter(Boolean)
			.join(' · ');
</script>

<dialog bind:this={dialog} tabindex="-1" aria-labelledby="weekly-h" onclick={(e) => e.target === dialog && dialog?.close()}>
	{#if report}
		<header class="hero">
			<div>
				<p class="kicker">Weekly report</p>
				<h2 id="weekly-h" class="pixel">{config.brand.players} of the week</h2>
				<p class="range">{day(report.from)} – {day(report.to)} · {players(report.players)} played</p>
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
								{#if t.place === 1}<span class="crown" aria-hidden="true">👑</span>{/if}
								<span class="ring"><Avatar user={t.user} size={t.place === 1 ? 64 : 48} /></span>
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

			<ul class="stats">
				{#each stats as [k, label, icon] (k)}
					<li>
						<span class="icon" aria-hidden="true">{icon}</span>
						<span><b>{(report.totals[k] ?? 0).toLocaleString()}</b><small>{label}</small></span>
					</li>
				{/each}
			</ul>

			<section class="card blackouts" aria-labelledby="weekly-bo">
				<div class="card-head">
					<span class="icon" aria-hidden="true">💀</span>
					<h3 id="weekly-bo"><b>{(report.totals.blackouts ?? 0).toLocaleString()}</b> {report.totals.blackouts === 1 ? 'blackout' : 'blackouts'}</h3>
				</div>
				{#if report.mostBlackouts}
					<dl>
						<div><dt>Most blacked out</dt><dd><Name user={report.mostBlackouts.name} /> · {plural(report.mostBlackouts.count, 'time')}</dd></div>
						{#if report.deadliest}<div><dt>Deadliest foe</dt><dd>{report.deadliest.name} · {plural(report.deadliest.count, 'win')}</dd></div>{/if}
					</dl>
				{:else}
					<p class="muted">Nobody blacked out. Brave week!</p>
				{/if}
			</section>

			{#if report.rarest}
				<section class="card rarest" aria-labelledby="weekly-rare">
					<div class="card-head">
						<span class="icon" aria-hidden="true">🏆</span>
						<h3 id="weekly-rare">Rarest of the week</h3>
						<span class="badge">{report.rarest.points} pts</span>
					</div>
					<p><b>{report.rarest.name}</b>, unlocked by <Name user={report.rarest.user} /></p>
				</section>
			{/if}

			<button type="button" class="done" onclick={() => dialog?.close()}>See you next Sunday</button>
		</div>
	{/if}
</dialog>

<style>
	dialog {
		position: fixed;
		inset: 0;
		margin: auto;
		width: min(580px, calc(100vw - 24px));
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
		color: var(--text);
	}
	.range {
		margin: 8px 0 0;
		color: var(--muted);
		font-size: 13px;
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
		gap: 16px;
		padding: 18px 22px 22px;
	}
	.sr {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip: rect(0 0 0 0);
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
		font-size: 22px;
		transform: rotate(-12deg);
	}
	.ring {
		display: flex;
		padding: 3px;
		border-radius: 50%;
		background: var(--metal);
		box-shadow: 0 0 18px color-mix(in srgb, var(--metal) 45%, transparent);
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
		height: 76px;
		font-size: 24px;
	}
	.p2 .step {
		height: 52px;
	}
	.p3 .step {
		height: 36px;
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
	.quiet {
		margin: 0;
		color: var(--muted);
		text-align: center;
	}

	.stats {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
		gap: 8px;
		margin: 0;
		padding: 0;
		list-style: none;
	}
	.stats li {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 10px 12px;
		border: 1px solid var(--border);
		border-radius: 12px;
		background: color-mix(in srgb, var(--muted) 7%, transparent);
	}
	.stats .icon {
		font-size: 20px;
	}
	.stats b {
		display: block;
		font-size: 20px;
		line-height: 1.1;
	}
	.stats small {
		color: var(--muted);
		font-size: 12px;
	}

	.card {
		padding: 12px 14px;
		border: 1px solid var(--tone);
		border-radius: 12px;
		background: color-mix(in srgb, var(--tone) 12%, transparent);
	}
	.blackouts {
		--tone: #d9474b;
	}
	.rarest {
		--tone: var(--r-legendary, #b07cff);
	}
	.card-head {
		display: flex;
		align-items: center;
		gap: 8px;
	}
	.card-head .icon {
		font-size: 20px;
	}
	h3 {
		flex: 1;
		margin: 0;
		font-size: 15px;
		font-weight: 700;
	}
	h3 b {
		font-size: 18px;
	}
	.badge {
		padding: 2px 8px;
		border-radius: 999px;
		background: var(--tone);
		color: #fff;
		font-size: 12px;
		font-weight: 800;
	}
	.card p {
		margin: 8px 0 0;
		font-size: 14px;
	}
	dl {
		display: grid;
		gap: 6px;
		margin: 10px 0 0;
	}
	dl div {
		display: flex;
		justify-content: space-between;
		gap: 12px;
		font-size: 14px;
	}
	dt {
		color: var(--muted);
		flex: none;
	}
	dd {
		margin: 0;
		font-weight: 700;
		text-align: right;
		min-width: 0;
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
	@media (max-width: 420px) {
		.hero,
		.body {
			padding-left: 16px;
			padding-right: 16px;
		}
		dl div {
			flex-direction: column;
			gap: 0;
		}
		dd {
			text-align: left;
		}
	}
</style>
