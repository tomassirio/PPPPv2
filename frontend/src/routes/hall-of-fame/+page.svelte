<!-- /hall-of-fame: two tabs. Hall of Fame: every team that entered the game's Hall of Fame (from each Pib's battery
     save), grouped by Pib in the order they were inducted, their latest team first. Mt. Silver: every team that beat
     the trainer at the summit (kept as he fell), newest first, under his picture from the viewer's ROM
     (GET /hall-of-fame/red.png). He is "Red" to anyone who has not beaten him: the server sends the name the viewer may
     see (rival), and the tab itself only ever says Mt. Silver. Sprites from the viewer's ROM, framed by their Power
     Rating tier as the party cards are. A new medal (ACHIEVEMENT_UNLOCKED) or progress fetches it again. -->
<script lang="ts">
	import { config, title } from '#lib/config.svelte.ts';
	import SubPage from '#lib/components/SubPage.svelte';
	import Avatar from '#lib/components/Avatar.svelte';
	import Name from '#lib/components/Name.svelte';
	import { api } from '#lib/api.ts';
	import { on } from '#lib/events.ts';
	import { session } from '#lib/session.svelte.ts';

	type Mon = { species: number; name: string; nickname: string | null; level: number; shiny: boolean };
	type Entry = { user: string; kind: 'ELITE_FOUR' | 'RED'; number: number; at: number; team: Mon[] };
	type Tab = 'fame' | 'silver';

	let rival = $state('Red');
	let entries = $state<Entry[] | null>(null);
	let tab = $state<Tab>('fame');
	let tiers = $state<(string | null)[]>([]);
	let redPic = $state(true);

	const load = () =>
		api<{ rival: string; entries: Entry[] }>('GET', '/hall-of-fame').then(
			(h) => ((rival = h.rival), (entries = h.entries)),
			() => (entries ??= [])
		);
	$effect(() => {
		api<(string | null)[]>('GET', '/game/tiers').then((t) => (tiers = t), () => {});
		load();
		let t: ReturnType<typeof setTimeout> | undefined;
		const soon = () => {
			clearTimeout(t);
			t = setTimeout(load, 1500);
		};
		const offs = [on('ACHIEVEMENT_UNLOCKED', soon), on('PROGRESS', soon)];
		return () => {
			clearTimeout(t);
			offs.forEach((off) => off());
		};
	});

	const summit = $derived((entries ?? []).filter((e) => e.kind === 'RED'));
	// One group per Pib, in the order they first entered (their entry #1's date; undated last), newest entry first.
	const inducted = $derived.by(() => {
		const by = new Map<string, Entry[]>();
		for (const e of entries ?? []) if (e.kind === 'ELITE_FOUR') by.set(e.user, [...(by.get(e.user) ?? []), e]);
		const first = (list: Entry[]) => list.find((e) => e.number === 1)?.at || Number.MAX_SAFE_INTEGER;
		return [...by.entries()]
			.map(([user, list]) => ({ user, list: list.toSorted((a, b) => b.number - a.number) }))
			.sort((a, b) => first(a.list) - first(b.list));
	});
	const day = (at: number) => new Date(at).toLocaleDateString(undefined, { dateStyle: 'medium' });
	const when = (at: number) => (at ? new Date(at).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }) : 'Before records began');
	const inductedOn = (list: Entry[]) => list.find((e) => e.number === 1)?.at;
	// Snowflakes over the summit: fixed positions, so the scene is the same on every visit.
	const FLAKES = Array.from({ length: 24 }, (_, i) => ({ x: (i * 37) % 100, delay: (i * 0.7) % 9, size: 2 + (i % 3) }));
</script>

<svelte:head><title>{title('Hall of Fame')}</title></svelte:head>

{#snippet team(list: Mon[], big = false)}
	<ul class="team" class:big aria-label="Team">
		{#each list as m, i (i)}
			<li class="mon {tiers[m.species] ? `tier-card tier-${tiers[m.species]}` : ''}" title={m.nickname ? `${m.nickname} (${m.name})` : m.name}>
				<img src="/api/v1/game/icons/{m.species}.png" alt="" loading="lazy" />
				<span class="nick">{m.nickname ?? m.name}{#if m.shiny}<span class="shiny" aria-label="shiny"> ✦</span>{/if}</span>
				<span class="lv">Lv {m.level}</span>
			</li>
		{/each}
	</ul>
{/snippet}

<SubPage>
	<div class="tabs" role="tablist" aria-label="Hall of Fame">
		<button type="button" role="tab" id="tab-fame" aria-controls="panel-fame" aria-selected={tab === 'fame'} class="fame" onclick={() => (tab = 'fame')}>
			Hall of Fame <span class="n">{inducted.length}</span>
		</button>
		<button type="button" role="tab" id="tab-silver" aria-controls="panel-silver" aria-selected={tab === 'silver'} class="silver" onclick={() => (tab = 'silver')}>
			Mt. Silver <span class="n">{summit.length}</span>
		</button>
	</div>

	{#if entries === null}
		<p class="muted small">Loading the Hall of Fame…</p>
	{:else if tab === 'fame'}
		<div id="panel-fame" role="tabpanel" aria-labelledby="tab-fame" class="fame-panel">
			<header class="banner">
				<h1 class="pixel">Hall of Fame</h1>
				<p>The {config.brand.players} who beat the Elite Four, in the order they got there, with every team they entered with.</p>
			</header>
			{#if !inducted.length}
				<p class="muted small empty">No {config.brand.player} has beaten the Elite Four yet.</p>
			{:else}
				<ol class="inductees">
					{#each inducted as g, rank (g.user)}
						{@const latest = g.list[0]}
						{@const since = inductedOn(g.list)}
						<li class="inductee" class:me={g.user === session.me?.id}>
							<div class="who">
								<span class="rank pixel">{rank + 1}</span>
								<Avatar user={g.user} size={40} />
								<div class="col">
									<b><Name user={g.user} link /></b>
									<span class="muted xs">{since ? `Champion since ${day(since)}` : 'Champion'} · {g.list.length === 1 ? 'once' : `${g.list.length} times`}</span>
								</div>
							</div>
							<div class="entry">
								<span class="stamp pixel">#{latest.number}</span>
								<span class="muted xs">{when(latest.at)}</span>
							</div>
							{@render team(latest.team, true)}
							{#if g.list.length > 1}
								<details>
									<summary>Every entry ({g.list.length})</summary>
									<ol class="older">
										{#each g.list.slice(1) as e (e.number)}
											<li>
												<div class="entry">
													<span class="stamp pixel">#{e.number}</span>
													<span class="muted xs">{when(e.at)}</span>
												</div>
												{@render team(e.team)}
											</li>
										{/each}
									</ol>
								</details>
							{/if}
						</li>
					{/each}
				</ol>
			{/if}
		</div>
	{:else}
		<div id="panel-silver" role="tabpanel" aria-labelledby="tab-silver" class="silver-panel">
			<header class="summit">
				<div class="snow" aria-hidden="true">
					{#each FLAKES as f, i (i)}
						<span style:left="{f.x}%" style:animation-delay="-{f.delay}s" style:width="{f.size}px" style:height="{f.size}px"></span>
					{/each}
				</div>
				{#if redPic}
					<img class="red" src="/api/v1/hall-of-fame/red.png" alt="" onerror={() => (redPic = false)} />
				{/if}
				<div class="said">
					<h1 class="pixel">Mt. Silver</h1>
					<p>…</p>
					<p class="beaten">{summit.length === 0 ? `${rival} has never lost.` : `${rival} has lost ${summit.length === 1 ? 'once' : `${summit.length} times`}.`}</p>
				</div>
			</header>
			{#if !summit.length}
				<p class="muted small empty">No {config.brand.player} has reached the summit and won. Yet.</p>
			{:else}
				<ol class="climbs">
					{#each summit as e (`${e.user}|${e.number}`)}
						<li class="climb" class:me={e.user === session.me?.id}>
							<div class="who">
								<Avatar user={e.user} size={40} />
								<div class="col">
									<b><Name user={e.user} link /></b>
									<span class="beat pixel">Beat {rival}{e.number > 1 ? ` again (#${e.number})` : ''}</span>
									<span class="xs dim">{when(e.at)}{e.team.length === 1 ? ' · with one Pokémon' : ''}</span>
								</div>
							</div>
							{@render team(e.team, true)}
						</li>
					{/each}
				</ol>
			{/if}
		</div>
	{/if}
</SubPage>

<style>
	.pixel {
		font-family: var(--pixel-font);
	}
	p {
		margin: 0;
	}
	h1 {
		margin: 0;
		font-size: 20px;
	}
	ol,
	ul {
		list-style: none;
		margin: 0;
		padding: 0;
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
	.empty {
		padding: 16px 4px;
	}

	/* Tabs: gold for the Hall of Fame, ice for Mt. Silver. */
	.tabs {
		display: flex;
		gap: 6px;
		margin: 8px 0 12px;
		border-bottom: 1px solid var(--border);
	}
	.tabs button {
		padding: 8px 14px;
		border: none;
		border-bottom: 3px solid transparent;
		background: none;
		color: var(--muted);
		font: 600 14px var(--body-font);
		cursor: pointer;
	}
	.tabs button[aria-selected='true'] {
		color: var(--text);
	}
	.tabs .fame[aria-selected='true'] {
		border-color: var(--r-legendary);
	}
	.tabs .silver[aria-selected='true'] {
		border-color: var(--link);
	}
	.tabs .n {
		margin-left: 4px;
		font-size: 12px;
		color: var(--muted);
	}

	/* Teams: six framed sprites; big ones for the headline team. */
	.team {
		display: grid;
		grid-template-columns: repeat(6, minmax(0, 1fr));
		gap: 6px;
	}
	.mon {
		display: flex;
		flex-direction: column;
		align-items: center;
		padding: 4px 2px 6px;
		border-radius: 10px;
		text-align: center;
		min-width: 0;
		--frame-bg: var(--panel);
		background: var(--panel);
	}
	.mon img {
		width: 40px;
		height: 40px;
		image-rendering: pixelated;
	}
	.team.big .mon img {
		width: 56px;
		height: 56px;
	}
	.nick {
		font-size: 12px;
		font-weight: 600;
		max-width: 100%;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.lv {
		font-size: 11px;
		color: var(--muted);
	}
	.shiny {
		color: var(--r-legendary);
	}
	.who {
		display: flex;
		align-items: center;
		gap: 10px;
		min-width: 0;
	}
	.col {
		display: flex;
		flex-direction: column;
		min-width: 0;
		gap: 2px;
	}

	/* Hall of Fame: gold, like the game's own Hall of Fame screen. */
	.banner {
		padding: 14px 16px;
		border: 2px solid var(--r-legendary);
		border-radius: 12px;
		background: linear-gradient(135deg, color-mix(in oklab, var(--r-legendary) 22%, transparent), transparent 70%);
		margin-bottom: 4px;
	}
	.banner h1 {
		color: var(--r-legendary);
		letter-spacing: 2px;
		margin-bottom: 6px;
	}
	.banner p {
		font-size: 13px;
		color: var(--muted);
	}
	.inductee {
		display: grid;
		grid-template-columns: 240px 1fr;
		grid-template-areas: 'who team' 'entry team' 'more more';
		column-gap: 14px;
		row-gap: 4px;
		padding: 14px 4px;
		border-bottom: 1px solid var(--border);
	}
	.inductee.me {
		background: var(--accent-tint);
	}
	.inductee > .who {
		grid-area: who;
	}
	.inductee > .entry {
		grid-area: entry;
		padding-left: 34px;
	}
	.inductee > .team {
		grid-area: team;
		align-self: center;
	}
	.inductee > details {
		grid-area: more;
		margin-top: 6px;
	}
	.rank {
		width: 24px;
		text-align: right;
		color: var(--r-legendary);
		font-size: 14px;
	}
	.entry {
		display: flex;
		align-items: baseline;
		gap: 8px;
	}
	.stamp {
		font-size: 11px;
		color: var(--r-legendary);
	}
	summary {
		cursor: pointer;
		font-size: 13px;
		color: var(--link);
		width: fit-content;
	}
	.older {
		display: flex;
		flex-direction: column;
		gap: 10px;
		margin-top: 10px;
		padding-left: 12px;
		border-left: 2px solid color-mix(in oklab, var(--r-legendary) 50%, transparent);
	}
	.older .entry {
		margin-bottom: 4px;
	}

	/* Mt. Silver: a cold, dark summit with snow falling, whatever the theme. */
	.silver-panel {
		--ice: #cfe3f2;
		border-radius: 14px;
		overflow: hidden;
		background: linear-gradient(180deg, #0d1626, #18263b 260px, #1c2a40);
		color: #e8eef5;
	}
	.summit {
		position: relative;
		display: flex;
		align-items: flex-end;
		gap: 18px;
		min-height: 150px;
		padding: 18px 20px 0;
		overflow: hidden;
		background:
			linear-gradient(160deg, transparent 55%, #e6eef6 55.5%, #b9c9d9 75%) bottom / 100% 34px no-repeat,
			radial-gradient(ellipse at 70% 0%, #2a3d5c, transparent 60%);
	}
	.snow span {
		position: absolute;
		top: -6px;
		border-radius: 50%;
		background: #fff;
		opacity: 0.8;
		animation: fall 9s linear infinite;
	}
	@keyframes fall {
		to {
			transform: translate(-30px, 200px);
			opacity: 0.2;
		}
	}
	.red {
		position: relative;
		width: 112px;
		height: 112px;
		image-rendering: pixelated;
		margin-bottom: 18px;
	}
	.said {
		position: relative;
		padding-bottom: 46px;
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.said h1 {
		color: var(--ice);
		letter-spacing: 2px;
	}
	.said p {
		font: 12px var(--pixel-font);
		color: #9fb3c8;
	}
	.said .beaten {
		color: var(--ice);
	}
	.silver-panel .empty {
		color: #9fb3c8;
		padding: 18px 20px;
	}
	.climbs {
		display: flex;
		flex-direction: column;
	}
	.climb {
		display: grid;
		grid-template-columns: 240px 1fr;
		align-items: center;
		gap: 14px;
		padding: 14px 20px;
		border-top: 1px solid #2a3a52;
	}
	.climb.me {
		background: #22344f;
	}
	.climb :global(a) {
		color: #e8eef5;
	}
	.beat {
		font-size: 11px;
		color: #ff8a7a;
	}
	.dim {
		color: #9fb3c8;
	}
	.silver-panel .mon {
		--frame-bg: #142033;
		background: #142033;
	}
	.silver-panel .lv {
		color: #9fb3c8;
	}

	@media (prefers-reduced-motion: reduce) {
		.snow {
			display: none;
		}
	}
	@media (max-width: 760px) {
		.inductee,
		.climb {
			grid-template-columns: 1fr;
			grid-template-areas: 'who' 'entry' 'team' 'more';
		}
		.inductee > .entry {
			padding-left: 0;
		}
		.team,
		.team.big {
			grid-template-columns: repeat(3, minmax(0, 1fr));
		}
		.summit {
			padding: 14px 14px 0;
		}
		.red {
			width: 80px;
			height: 80px;
		}
		.climb {
			padding: 12px 14px;
		}
	}
</style>
