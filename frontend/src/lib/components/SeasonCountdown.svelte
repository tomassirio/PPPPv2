<!-- The season countdown (countdown in lib/eol.svelte.ts): the first time /play opens each day until the end, after the
     one-time notices and before the daily reward; /play?countdown opens it any time. Most days a card: the time left, a
     ball for each day of the season, the Pibs just above and below you, and your achievements closest to done. The
     last three days fill the window, after Majora's Mask: a "Dawn of the First Day" title card with a bell, then Mt.
     Silver (lib/nightsky.ts: clear dawn, rain, New Year's Eve) under a moon that is closer each day, everyone's lead
     Pokémon, the race for #1 and your season in numbers. Still open when time runs out, the moon bursts, a "Dawn of A New Day" card,
     and the end (GET /scoreboard/final), which also opens once for everyone who comes back later: sunrise, Ho-Oh, the top three on a podium with their teams, everyone else around it, your last team.
     Dev builds: /play?countdown=<seconds left> (GET /dev/countdown) shows any moment. Reduced motion: one still sky. -->
<script lang="ts">
	import { fade } from 'svelte/transition';
	import { page } from '$app/state';
	import { api } from '#lib/api.ts';
	import { loadPrefs } from '#lib/audio.ts';
	import { board, watchBoard } from '#lib/board.svelte.ts';
	import { buzz } from '#lib/buzz.svelte.ts';
	import { config } from '#lib/config.svelte.ts';
	import { dawnOf, seasonDay, timeLeft } from '#lib/countdown.ts';
	import { daily, maybeShow } from '#lib/daily.svelte.ts';
	import { EOL_AT, countdown, maybeShowCountdown, sawEnding } from '#lib/eol.svelte.ts';
	import { nightSky, type Stage } from '#lib/nightsky.ts';
	import { ms } from '#lib/motion.ts';
	import { nameOf } from '#lib/pictures.svelte.ts';
	import { bitCount, duration, ordinal, progressPct, score, type Profile, type ScoreRow } from '#lib/play.ts';
	import { session } from '#lib/session.svelte.ts';
	import { chime } from '#lib/teaser.ts';
	import nugget from '#lib/assets/items/nugget.png';
	import pokeBall from '#lib/assets/items/poke-ball.png';
	import Avatar from '#lib/components/Avatar.svelte';

	/** GET /scoreboard/final: EndOfService.Final. */
	type Final = { rows: ScoreRow[]; days: Record<string, number>; reigns: Record<string, number> };

	let dialog = $state<HTMLDialogElement>();
	let canvas = $state<HTMLCanvasElement>();
	let profile = $state<Profile | null>(null);
	const me = $derived(session.me?.id);

	const asked = page.url.searchParams.get('countdown');
	if (asked !== null) {
		if (import.meta.env.DEV && asked && Number(asked) >= 0) countdown.ahead = EOL_AT - Number(asked) * 1000 - Date.now();
		countdown.open = true;
	}

	const clock = () => Date.now() + countdown.ahead;
	let now = $state(clock());
	const left = $derived(EOL_AT - now);
	const calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
	/** Time just ran out: the moon bursts into white light, then the end. */
	let flash = $state(false);
	let over = $state(false);
	/** The standings as they were at the end: play goes on, and the live ones with it. */
	let final = $state.raw<Final | null>(null);
	const t = $derived(timeLeft(left));
	// Fixed when it opens, so a card open at midnight doesn't change under the reader.
	let dawn = $state<0 | 1 | 2 | 3>(0);
	const big = $derived(dawn > 0);
	const last = $derived(dawn === 3);
	/** The title card over the scene, for its first seconds. */
	let card = $state(false);
	const dayName = $derived(['', 'First', 'Second', 'Final'][dawn]);
	const plural = (x: number, unit: string) => `${x} ${unit}${x === 1 ? '' : 's'}`;
	// Today is one of the days; the final one counts in hours, then minutes.
	const remain = $derived(
		(!last ? plural(4 - dawn, 'Day') : left > 3_600_000 ? plural(Math.ceil(left / 3_600_000), 'Hour') : plural(Math.max(1, Math.ceil(left / 60_000)), 'Minute')) + ' Remain'
	);
	const season = $derived(seasonDay(now, EOL_AT));
	const pad = (n: number) => String(n).padStart(2, '0');
	const units = $derived([
		...(last ? [] : [{ n: String(t.days), l: t.days === 1 ? 'day' : 'days' }]),
		{ n: pad(t.hours), l: 'hours' },
		{ n: pad(t.minutes), l: 'min' },
		{ n: pad(t.seconds), l: 'sec' }
	]);
	const ends = new Date(EOL_AT).toLocaleString('en-GB', { weekday: 'long', day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit' });

	const rows = $derived((final?.rows ?? board.rows).filter((r) => score(r) > 0));
	const mine = $derived(rows.findIndex((r) => r.userId === me));
	const row = $derived<ScoreRow | undefined>(rows[mine]);
	const near = $derived(mine < 0 ? [] : rows.map((r, i) => ({ r, rank: i + 1 })).slice(Math.max(0, mine - 1), mine + 2));
	const race = $derived([...rows.slice(0, 3).map((r, i) => ({ r, rank: i + 1 })), ...(mine > 2 ? [{ r: rows[mine], rank: mine + 1 }] : [])]);
	const n = (x: number) => x.toLocaleString('en');
	const mon = (dex: number) => `/api/v1/game/icons/${dex}.png`;
	/** What a row's gap to yours means: "397 ahead of you". */
	const gap = (r: ScoreRow) => {
		if (!row || r.userId === me) return '';
		const d = score(r) - score(row);
		return d === 0 ? 'level with you' : `${n(Math.abs(d))} ${d > 0 ? 'ahead of' : 'behind'} you`;
	};
	const close = $derived(
		(profile?.achievements ?? [])
			.filter((a) => a.name && progressPct(a) != null && (a.progress ?? 0) > 0)
			.sort((x, y) => (progressPct(y) ?? 0) - (progressPct(x) ?? 0))
			.slice(0, 3)
	);
	const reign = $derived(final ? (me && final.reigns[me]) || 0 : profile?.reign ? profile.reign.to - profile.reign.from : 0);
	const lead = (r: ScoreRow | undefined) => r?.party.find((m) => !m.egg)?.species;
	// The crowd under the fireworks: the leaders in the middle.
	const crowd = $derived.by(() => {
		const all = rows.filter((r) => lead(r));
		const some = all.slice(0, 15);
		if (row && lead(row) && !some.includes(row)) some[some.length - 1] = row;
		const out: ScoreRow[] = [];
		some.forEach((r, i) => (i % 2 ? out.push(r) : out.unshift(r)));
		return out;
	});
	// The end: second, first, third, as they stand on the podium; the others on either side.
	const podium = $derived([1, 0, 2].filter((i) => rows[i]).map((i) => ({ r: rows[i], rank: i + 1 })));
	const others = $derived(crowd.filter((r) => rows.indexOf(r) > 2));
	const result = $derived.by(() => {
		if (!row) return '';
		const other = rows[mine ? mine - 1 : 1];
		const by = other ? `, ${n(Math.abs(score(other) - score(row)))} ${mine ? 'behind' : 'ahead of'} ${nameOf(other.userId)}` : '';
		return `${n(score(row))} points${by}.`;
	});
	const numbers = $derived(
		row
			? [
					// Snorlax, Hoothoot (it tells the time), a Poké Ball, the Plain Badge, a Nugget, Slowking with his crown
					[row.playTime?.split(':')[0], 'hours played', mon(143)],
					[(me && final?.days[me]) || daily.data?.days, 'days played', mon(163)],
					[row.caught, 'species caught', pokeBall],
					[bitCount(row.johtoBadges ?? 0) + bitCount(row.kantoBadges ?? 0), 'badges', '/api/v1/game/badges/2.png'],
					[row.achievementsUnlocked, 'achievements', nugget],
					[reign ? duration(reign) : null, 'longest run at #1', mon(199)]
				].filter(([v]) => v)
			: []
	);

	const loud = () => loadPrefs().on;
	const fanfare = () => loud() && chime([[523.3, 0.12], [659.3, 0.12], [784, 0.12], [1046.5, 0.3], [784, 0.12], [1046.5, 0.12], [1318.5, 1]], 0.07);
	$effect(() => {
		if (!countdown.open || !dialog || dialog.open) return;
		now = clock();
		dawn = dawnOf(now, EOL_AT);
		over = now >= EOL_AT;
		card = dawn > 0;
		dialog.showModal();
		dialog.focus();
		if (over) fanfare();
		else if (card && loud()) chime([[98, 1.6], [98, 1.6]], 0.09); // the clock tower's bell, twice
	});
	$effect(() => {
		if (!card) return;
		const off = setTimeout(() => (card = false), 4200);
		return () => clearTimeout(off);
	});
	$effect(() => {
		if (!countdown.open) return;
		const stop = watchBoard();
		if (me) api<Profile>('GET', `/players/${encodeURIComponent(me)}/profile`).then((p) => (profile = p), () => {});
		let shown = Math.ceil((EOL_AT - clock()) / 1000);
		const tick = setInterval(() => {
			now = clock();
			const s = Math.ceil((EOL_AT - now) / 1000);
			if (s === shown) return;
			shown = s;
			if (s > 0 && s <= 10 && loud()) chime([[880, 0.08]], 0.05);
			if (s === 0) {
				flash = true;
				if (loud()) chime([[55, 1.5]], 0.12);
				buzz([400]);
			}
		}, 200);
		return () => {
			stop();
			clearInterval(tick);
		};
	});
	$effect(() => {
		if (!flash) return;
		const off = setTimeout(() => {
			final = { rows: board.rows, days: {}, reigns: me && reign ? { [me]: reign } : {} }; // until the server's are in
			if (me && !countdown.ahead) sawEnding(me);
			over = card = true;
			flash = false;
			fanfare();
		}, calm ? 0 : 1700);
		return () => clearTimeout(off);
	});
	// The standings the server kept at the end: within seconds of it, long there for whoever comes later.
	$effect(() => {
		if (!over || !countdown.open) return;
		let off = 0;
		const get = () =>
			api<Final | undefined>('GET', '/scoreboard/final')
				.catch(() => undefined)
				.then((f) => {
					if (f) final = f;
					else if (off >= 0) off = window.setTimeout(get, 5000);
				});
		get();
		return () => {
			clearTimeout(off);
			off = -1;
		};
	});
	// The sky, 30 frames a second while one of the last three days' windows is open.
	$effect(() => {
		if (!dawn || !countdown.open || !canvas) return;
		const day: Stage = over ? 4 : dawn;
		const el = canvas;
		const sky = nightSky(el);
		let burst = false;
		const fit = () => {
			sky.resize(innerWidth, innerHeight, day);
			sky.draw(0, 0);
		};
		fit();
		addEventListener('resize', fit);
		let raf = 0, at = 0;
		const frame = (time: number) => {
			raf = requestAnimationFrame(frame);
			if (time - at < 32) return;
			at = time;
			const rest = EOL_AT - clock();
			if (rest <= 0 && day === 3 && !burst) {
				burst = true;
				sky.shatter();
			}
			sky.draw(time, day < 3 ? 0 : day === 4 ? 2.5 : rest < 60_000 ? 2 : 0.8);
		};
		if (!calm) {
			if (day === 3) sky.launch();
			raf = requestAnimationFrame(frame);
		}
		return () => {
			cancelAnimationFrame(raf);
			removeEventListener('resize', fit);
		};
	});
	// A tab left open overnight: the new day's countdown when they come back to it.
	$effect(() => {
		const back = () => {
			if (document.visibilityState === 'visible' && me && !daily.open) maybeShowCountdown(me);
		};
		document.addEventListener('visibilitychange', back);
		return () => document.removeEventListener('visibilitychange', back);
	});

	function closed() {
		countdown.open = false;
		if (me) maybeShow(me); // today's daily reward, held back while this was open
	}
</script>

{#snippet time()}
	<div class="clock" class:long={!last} class:hurry={last && left < 60_000} role="timer" aria-label="{last ? '' : `${t.days} days, `}{t.hours} hours and {t.minutes} minutes left">
		{#each units as u, i (u.l)}
			{#if i && big}<i aria-hidden="true">:</i>{/if}
			<span aria-hidden="true"><b>{u.n}</b><small>{u.l}</small></span>
		{/each}
	</div>
{/snippet}
{#snippet standing(list: { r: ScoreRow; rank: number }[])}
	<ol class="rows">
		{#each list as { r, rank } (r.userId)}
			<li class:me={r.userId === me}>
				<span class="rank">#{rank}</span>
				<Avatar user={r.userId} size={28} />
				<span class="who"><b>{r.userId === me ? 'You' : nameOf(r.userId)}</b>{#if gap(r)}<small>{gap(r)}</small>{/if}</span>
				<span class="pts">{n(score(r))}</span>
			</li>
		{/each}
	</ol>
{/snippet}

{#snippet watching(list: ScoreRow[])}
	<div class="crowd" aria-hidden="true">
		{#each list as r, i (r.userId)}
			<span class:mine={r.userId === me} class:far={Math.abs(i - (list.length - 1) / 2) > 4} style:--i={i}><img src={mon(lead(r)!)} alt="" /></span>
		{/each}
	</div>
{/snippet}

<dialog bind:this={dialog} class:last={big} tabindex="-1" aria-labelledby="count-h" onclose={closed}>
	{#if big}
		<canvas bind:this={canvas} aria-hidden="true"></canvas>
		<div class="night">
			<header>
				<h2 id="count-h">{over ? 'The season is over' : `Dawn of the ${dayName} Day`}</h2>
				{#if over}
					<p class="final">{mine === 0 ? 'You are the champion!' : mine > 0 ? `You finished ${ordinal(mine + 1)}` : `Thanks for playing ${config.brand.name}`}</p>
					<p>{result} Your Game Boy stays on: keep playing as long as you like.</p>
				{:else}
					{@render time()}
					<p>until the final snapshot, {last ? ends.split(' at ').pop() : `${ends},`} your time. What you earn before then counts.</p>
				{/if}
			</header>
			{#if over}
				<div class="hooh" aria-hidden="true"><img src={mon(250)} alt="" /></div>
				<div class="stage" class:wait={card}>
					{@render watching(others.slice(0, Math.ceil(others.length / 2)))}
					<ol class="podium" aria-label="Final standings">
						{#each podium as { r, rank } (r.userId)}
							<li class="p{rank}" class:me={r.userId === me} value={rank}>
								{#if lead(r)}<img class="star" src={mon(lead(r)!)} alt="" />{/if}
								<div class="block">
									<b class="place" aria-hidden="true">{rank}</b>
									<span class="name"><Avatar user={r.userId} size={24} /><b>{r.userId === me ? 'You' : nameOf(r.userId)}</b></span>
									<span class="pts">{n(score(r))}</span>
									<span class="team" aria-hidden="true">
										{#each r.party.filter((m) => !m.egg) as m, i (i)}<img src={mon(m.species)} alt="" />{/each}
									</span>
								</div>
							</li>
						{/each}
					</ol>
					{@render watching(others.slice(Math.ceil(others.length / 2)))}
				</div>
			{:else}
				{@render watching(crowd)}
			{/if}
			<div class="panels" class:one={over}>
				{#if race.length && !over}
					<section><h3>The race for #1</h3>{@render standing(race)}</section>
				{/if}
				{#if numbers.length}
					<section>
						<h3>Your season</h3>
						{#if over && row?.party.length}
							<div class="mine-team">
								{#each row.party as m, i (i)}<span><img src={mon(m.egg ? 253 : m.species)} alt="" /><small>{m.egg ? 'Egg' : `Lv ${m.level}`}</small></span>{/each}
							</div>
						{/if}
						<dl>
							{#each numbers as [v, l, src] (l)}<div><img src={String(src)} alt="" /><dt>{l}</dt><dd>{typeof v === 'number' ? n(v) : v}</dd></div>{/each}
						</dl>
					</section>
				{/if}
			</div>
			<button type="button" class="ok" onclick={() => dialog?.close()}>{over ? 'Keep playing' : 'Play'}</button>
		</div>
		{#if card}
			<!-- It goes by itself; a click only hurries it, and Escape closes the lot. -->
			<!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
			<div class="card" aria-hidden="true" out:fade={{ duration: ms(900) }} onclick={() => (card = false)}>
				<p>Dawn of</p>
				<p class="which">{over ? 'A New Day' : `The ${dayName} Day`}</p>
				{#if !over}<p>– {remain} –</p>{/if}
			</div>
		{/if}
		{#if flash}<div class="flash" aria-hidden="true"></div>{/if}
	{:else}
		<header>
			{#if lead(row)}<img src="/api/v1/game/icons/{lead(row)}.png" alt="" />{/if}
			<div>
				<h2 id="count-h">The season ends in</h2>
				{@render time()}
			</div>
		</header>
		<div class="body">
			<div class="balls" role="img" aria-label="Day {season.day} of {season.of}">
				{#each Array(season.of) as _, i (i)}
					<i class:gone={i + 1 < season.day} class:today={i + 1 === season.day} class:end={i + 1 === season.of}></i>
				{/each}
			</div>
			<p class="day">Day {season.day} of {season.of}. The final snapshot is on {ends}, your time.</p>
			{#if near.length}<h3>Around you</h3>{@render standing(near)}{/if}
			{#if close.length}
				<h3>Almost yours</h3>
				<ul class="close">
					{#each close as a (a.id)}
						<li>
							<span><b>{a.name}</b><small>{n(a.progress ?? 0)} / {n(a.goal ?? 0)}</small></span>
							<span class="bar"><i style:width="{progressPct(a)}%"></i></span>
							<span class="pts">+{a.points}</span>
						</li>
					{/each}
				</ul>
			{/if}
			<button type="button" class="ok" onclick={() => dialog?.close()}>Play</button>
		</div>
	{/if}
</dialog>

<style>
	dialog {
		position: fixed;
		inset: 0;
		margin: auto;
		box-sizing: border-box;
		width: min(460px, calc(100vw - 24px));
		max-height: calc(100dvh - 32px);
		padding: 0;
		border: 2px solid var(--border-strong);
		border-radius: 14px;
		background: var(--panel);
		color: var(--text);
		box-shadow: 0 16px 48px rgb(0 0 0 / 0.35);
		overflow: hidden auto;
	}
	dialog:focus {
		outline: none;
	}
	dialog:not([open]) {
		display: none;
	}
	dialog::backdrop {
		background: rgb(8 11 13 / 0.6);
	}
	img {
		image-rendering: pixelated;
	}
	h2,
	h3,
	p,
	ol,
	ul,
	dl,
	dd {
		margin: 0;
		padding: 0;
		list-style: none;
	}
	h2 {
		font: 400 14px/1.4 var(--pixel-font);
	}
	h3 {
		margin: 18px 0 6px;
		font-size: 14px;
		font-weight: 700;
	}
	small {
		color: var(--muted);
		font-size: 12px;
	}

	/* Most days */
	header {
		display: flex;
		align-items: center;
		gap: 14px;
		padding: 18px 20px;
		background: #1b2350;
		color: #fff;
	}
	header img {
		width: 88px;
		height: 88px;
		flex: none;
	}
	.clock {
		display: flex;
		gap: 14px;
		margin-top: 10px;
	}
	.clock span {
		display: grid;
		justify-items: center;
		gap: 4px;
	}
	.clock b {
		font: 400 26px/1 var(--pixel-font);
		color: #f2c14e;
	}
	.clock small {
		color: #c3caf0;
	}
	.body {
		padding: 16px 20px 18px;
	}
	.balls {
		display: grid;
		grid-template-columns: repeat(18, 1fr);
		gap: 5px;
	}
	.balls i {
		aspect-ratio: 1;
		border-radius: 50%;
		border: 1.5px solid #1d1f1c;
		background: radial-gradient(circle, #fff 0 16%, #1d1f1c 17% 27%, transparent 28%), linear-gradient(#e0382e 45%, #1d1f1c 45% 55%, #f4f4f0 55%);
	}
	.balls .gone {
		border-color: var(--border-strong);
		background: var(--sunk);
	}
	.balls .today {
		outline: 2px solid var(--accent-text);
		outline-offset: 1px;
	}
	/* The last one is a Master Ball. */
	.balls .end {
		background: radial-gradient(circle, #fff 0 16%, #1d1f1c 17% 27%, transparent 28%), linear-gradient(#7b3fc4 45%, #1d1f1c 45% 55%, #f4f4f0 55%);
	}
	.day {
		margin-top: 10px;
		font-size: 13px;
		color: var(--muted);
	}
	.rows li {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 6px 8px;
		border-radius: 8px;
	}
	.rows .me {
		background: var(--accent-tint);
	}
	.rank {
		width: 34px;
		font-weight: 700;
		color: var(--accent-text);
	}
	.who {
		flex: 1;
		min-width: 0;
		display: grid;
		font-size: 14px;
		line-height: 1.25;
	}
	.who b {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.pts {
		font-weight: 700;
		font-variant-numeric: tabular-nums;
	}
	.close li {
		display: grid;
		grid-template-columns: minmax(0, 1.3fr) 1fr 36px;
		align-items: center;
		gap: 10px;
		padding: 5px 8px;
		font-size: 14px;
	}
	.close li > span:first-child {
		display: grid;
		line-height: 1.25;
	}
	.close .pts {
		text-align: right;
		color: var(--accent-text);
	}
	.bar {
		height: 8px;
		border-radius: 4px;
		background: var(--sunk);
		overflow: hidden;
	}
	.bar i {
		display: block;
		height: 100%;
		background: var(--accent);
	}
	.ok {
		display: block;
		width: 100%;
		margin-top: 18px;
		padding: 12px;
		border: none;
		border-radius: 10px;
		background: var(--accent);
		color: #1a1400;
		font: 400 14px var(--pixel-font);
		cursor: pointer;
	}
	.ok:hover {
		background: var(--accent-hover);
	}
	.ok:focus-visible {
		outline: 3px solid var(--text);
		outline-offset: 2px;
	}

	/* The last three days: dark, whatever the theme. */
	.last {
		--text: #f4f2ff;
		--muted: #b9bde0;
		--accent-text: #ffd77a;
		--accent-tint: rgb(242 193 78 / 0.2);
		width: 100vw;
		max-width: none;
		height: 100dvh;
		max-height: none;
		border: none;
		border-radius: 0;
		background: #060818;
	}
	/* Majora's Mask's title card: white serif on black. */
	.card {
		position: fixed;
		inset: 0;
		z-index: 2;
		display: grid;
		align-content: center;
		justify-items: center;
		gap: clamp(10px, 3vh, 28px);
		background: #000;
		color: #fff;
		font: 400 clamp(18px, 3.4vw, 34px) / 1.2 Georgia, 'Times New Roman', serif;
		text-align: center;
	}
	.card p {
		animation: dawn 1.4s ease-out both;
	}
	.card .which {
		font-size: clamp(34px, 8vw, 88px);
	}
	.card p:last-child {
		animation-delay: 0.9s;
	}
	@keyframes dawn {
		from {
			opacity: 0;
		}
	}
	canvas {
		position: fixed;
		inset: 0;
		width: 100%;
		height: 100%;
		image-rendering: pixelated;
	}
	.night {
		position: relative;
		z-index: 0;
		box-sizing: border-box;
		min-height: 100%;
		display: flex;
		flex-direction: column;
		align-items: center;
		padding: clamp(24px, 6vh, 64px) 16px 24px;
	}
	.last header {
		display: block;
		padding: 0;
		background: none;
		text-align: center;
		text-shadow: 0 2px 0 #060818, 0 0 14px #060818;
	}
	.last h2 {
		font-size: clamp(20px, 4vw, 34px);
	}
	.last header p {
		max-width: 76ch;
		margin: 14px auto 0;
		text-wrap: balance;
		font-size: 15px;
		line-height: 1.45;
	}
	.last .final {
		font: 400 clamp(18px, 4.4vw, 40px) / 1.4 var(--pixel-font);
		color: #f2c14e;
		max-width: none;
	}
	.last .clock {
		justify-content: center;
		gap: clamp(4px, 1.2vw, 16px);
		margin-top: 18px;
	}
	.last .clock b,
	.last .clock i {
		font: 400 clamp(38px, 10vw, 104px) / 1 var(--pixel-font);
		color: #ffd24a;
		text-shadow: 0 0.06em 0 #a65a00, 0 0.12em 0 #060818, 0 0 0.5em rgb(255 190 60 / 0.55);
	}
	.last .clock small {
		font-size: 14px;
		margin-top: 8px;
	}
	.last .long b,
	.last .long i {
		font-size: clamp(27px, 7.6vw, 84px);
	}
	.last .hurry b,
	.last .hurry i {
		color: #ff6a5a;
		text-shadow: 0 0.06em 0 #7a1010, 0 0.12em 0 #060818, 0 0 0.5em rgb(255 70 50 / 0.7);
	}
	.crowd {
		display: flex;
		justify-content: center;
		margin-top: auto;
		padding-top: 28px;
	}
	.crowd span {
		position: relative;
		width: clamp(38px, 5.6vw, 72px);
		display: flex;
		justify-content: center;
		animation: hop 1.8s calc(var(--i) * -0.37s) ease-in-out infinite;
	}
	.crowd img {
		width: clamp(52px, 7vw, 88px);
		height: auto;
		aspect-ratio: 1;
	}
	.crowd .mine {
		z-index: 1;
	}
	.crowd .mine::before {
		content: '';
		position: absolute;
		top: -14px;
		border: 8px solid transparent;
		border-top-color: #ffd24a;
		border-bottom: 0;
	}
	/* The end */
	.flash {
		position: fixed;
		inset: 0;
		z-index: 2;
		background: #fff;
		animation: flash 1.7s ease-in both;
	}
	@keyframes flash {
		from,
		25% {
			opacity: 0;
		}
	}
	.stage {
		position: relative;
		display: flex;
		align-items: flex-end;
		justify-content: center;
		margin-top: auto;
		padding-top: 20px;
		width: 100%;
		overflow-x: clip;
	}
	.stage .crowd {
		flex: 1;
		min-width: 0;
		padding: 0;
		margin: 0;
	}
	.stage .crowd span {
		width: auto;
		flex: 0 1 72px;
		min-width: 0;
	}
	.stage .crowd img {
		width: clamp(44px, 5.4vw, 84px);
		flex: none;
	}
	.podium {
		display: flex;
		align-items: flex-end;
		margin: 0 clamp(4px, 1.5vw, 24px);
	}
	.podium li {
		width: clamp(104px, 14vw, 190px);
		display: grid;
		grid-template-columns: minmax(0, 1fr);
		justify-items: center;
		animation: rise 0.7s cubic-bezier(0.2, 1.3, 0.4, 1) both;
	}
	.p3 {
		--metal: #c9804a;
		--dark: #7a4522;
		--h: 118px;
		animation-delay: 0.3s;
	}
	.p2 {
		--metal: #c3cbdc;
		--dark: #6d7690;
		--h: 142px;
		animation-delay: 0.9s;
	}
	.p1 {
		--metal: #f5c542;
		--dark: #a86a10;
		--h: 174px;
		animation-delay: 1.6s;
	}
	/* Behind the title card nothing starts yet. */
	.podium li:is(.wait *) {
		animation-play-state: paused;
	}
	@keyframes rise {
		from {
			transform: translateY(60%);
			opacity: 0;
		}
	}
	.star {
		width: 112px;
		height: 112px;
		margin-bottom: -4px;
		filter: drop-shadow(0 0 10px rgb(255 240 190 / 0.7));
	}
	.p1 .star {
		width: 168px;
		height: 168px;
	}
	.block {
		box-sizing: border-box;
		width: 100%;
		min-height: var(--h);
		display: grid;
		grid-template-columns: minmax(0, 1fr);
		align-content: start;
		justify-items: center;
		gap: 5px;
		padding: 12px 6px 8px;
		background: #1c1a3a;
		border-top: 10px solid var(--metal);
		box-shadow: inset 0 4px 0 var(--dark), inset 4px 0 0 rgb(255 255 255 / 0.07), inset -4px 0 0 rgb(0 0 0 / 0.3);
	}
	.me .block {
		background: #3a2f4e;
	}
	.place {
		font: 400 26px/1 var(--pixel-font);
		color: var(--metal);
	}
	.p1 .place {
		font-size: 38px;
	}
	.name {
		display: flex;
		align-items: center;
		gap: 6px;
		max-width: 100%;
		font-size: 14px;
	}
	.name b {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.team {
		display: flex;
		flex-wrap: wrap;
		justify-content: center;
	}
	.team img {
		width: 26px;
		height: 26px;
	}
	.mine-team {
		display: flex;
		justify-content: space-around;
		margin-bottom: 10px;
	}
	.mine-team span {
		display: grid;
		justify-items: center;
	}
	.mine-team img {
		width: clamp(44px, 6vw, 60px);
		height: auto;
		aspect-ratio: 1;
	}
	/* Ho-Oh crosses the sky now and then, a rainbow behind it. */
	.hooh {
		position: fixed;
		top: 27vh;
		z-index: -1; /* under the words and the podium, over the sky */
		left: 100%;
		display: flex;
		align-items: center;
		animation: fly 16s 6s linear infinite;
	}
	.hooh img {
		position: relative;
		z-index: 1;
		width: 112px;
		height: 112px;
	}
	.hooh::after {
		content: '';
		width: 45vw;
		height: 28px;
		margin-left: -50px;
		background: linear-gradient(#ff5d5d 0 16.6%, #ff9f43 0 33.3%, #ffe066 0 50%, #7ddc84 0 66.6%, #6cc4f0 0 83.3%, #b07ce8 0);
		mask: linear-gradient(90deg, #000, transparent);
		opacity: 0.85;
	}
	@keyframes fly {
		60%,
		to {
			transform: translate(calc(-100vw - 100%), -8vh);
		}
	}
	.panels {
		display: grid;
		grid-template-columns: repeat(auto-fit, minmax(min(100%, 320px), 1fr));
		gap: 16px;
		width: min(860px, 100%);
	}
	.panels.one {
		grid-template-columns: 1fr;
	}
	.one dl {
		grid-template-columns: repeat(6, auto);
	}
	.panels section {
		padding: 14px 16px;
		border-radius: 12px;
		border: 1px solid #3a4180;
		background: rgb(12 14 36 / 0.88);
	}
	.panels h3 {
		margin: 0 0 8px;
		font-size: 15px;
	}
	dl {
		display: grid;
		grid-template-columns: repeat(3, 1fr);
		gap: 14px 8px;
	}
	dl div {
		display: grid;
		grid-template: 'img n' auto 'img l' auto / 44px 1fr;
		column-gap: 8px;
		align-items: center;
	}
	dl img {
		grid-area: img;
		width: 44px;
		height: 44px;
		object-fit: contain;
	}
	dt {
		grid-area: l;
		align-self: start;
		line-height: 1.2;
		font-size: 12px;
		color: var(--muted);
	}
	dd {
		grid-area: n;
		align-self: end;
		line-height: 1.1;
		font-size: 20px;
		font-weight: 800;
	}
	.last .ok {
		width: min(320px, 100%);
		font-size: 16px;
		padding: 14px;
	}
	/* A short window: a lower podium, so the button still fits. */
	@media (max-height: 820px) and (min-width: 641px) {
		.night {
			padding: 16px 16px 14px;
		}
		.last header p {
			margin-top: 8px;
		}
		.stage {
			padding-top: 6px;
		}
		.star {
			width: 72px;
			height: 72px;
		}
		.p1 .star {
			width: 100px;
			height: 100px;
		}
		.block {
			--h: 104px;
			padding-top: 8px;
			gap: 3px;
		}
		.p1 .block {
			--h: 122px;
		}
		.mine-team {
			margin-bottom: 4px;
		}
		.mine-team img {
			width: 44px;
		}
		.panels section {
			padding: 8px 16px;
		}
		.last .ok {
			margin-top: 10px;
			padding: 11px;
		}
	}
	@media (max-width: 640px) {
		header {
			padding: 16px;
			gap: 10px;
		}
		header img {
			width: 64px;
			height: 64px;
		}
		h2 {
			font-size: 12px;
		}
		.clock {
			gap: 10px;
		}
		.clock b {
			font-size: 22px;
		}
		.last h2 {
			font-size: clamp(13px, 4.3vw, 20px);
		}
		/* Room for the moon; the button stays in reach while the rest scrolls. */
		.crowd {
			padding-top: 150px;
		}
		dl,
		.one dl {
			grid-template-columns: repeat(2, 1fr);
		}
		.stage {
			flex-wrap: wrap;
			padding-top: 60px;
		}
		.podium {
			order: -1;
			width: 100%;
			justify-content: center;
			margin: 0 0 14px;
		}
		.star {
			width: 84px;
			height: 84px;
		}
		.p1 .star {
			width: 112px;
			height: 112px;
		}
		.stage .crowd {
			flex: 1 1 40%;
		}
		.stage .crowd img {
			width: 40px;
		}
		.last .ok {
			position: sticky;
			bottom: 16px;
			z-index: 1;
		}
		.crowd .far {
			display: none;
		}
	}
	@keyframes hop {
		0%,
		70%,
		100% {
			transform: none;
		}
		85% {
			transform: translateY(-7px);
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.crowd span,
		.podium li,
		.hooh,
		.card p {
			animation: none;
		}
	}
</style>
