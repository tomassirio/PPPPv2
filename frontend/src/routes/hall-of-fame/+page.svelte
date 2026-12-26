<!-- /hall-of-fame: three tabs, each a scene with its trainer's picture from the viewer's ROM
     (GET /hall-of-fame/{lance|red}.png) and its own palette for the light and dark themes.
     Hall of Fame: the Indigo Plateau's hall in gold light, every Pib who entered the game's Hall of Fame (from their
     battery save) in the order they got there, their latest team up front and every other entry under a fold.
     Mt. Silver: the summit in the snow, every team that beat its trainer (kept as he fell), newest first. He is "Red"
     to anyone who has not beaten him: the server sends the name the viewer may see (rival), and the tab then has that name
     too (AAAA, AAAA+, AAAA++). AAAA+: Mt. Silver's AAAA+ (PPPPv2's last patch) on a blood-red summit, his picture inverted as he fights
     (/hall-of-fame/aaaa-plus.png), every win newest first with what it paid out, and each Pib's count of the 11
     rewards. Counted apart from Mt. Silver. Hidden (tab, wins, picture) until the viewer has seen him: the server's plus. Sprites framed by their Power Rating tier as the party cards are. A new medal (ACHIEVEMENT_UNLOCKED)
     or progress fetches it again. -->
<script lang="ts">
	import { config, title } from '#lib/config.svelte.ts';
	import SubPage from '#lib/components/SubPage.svelte';
	import Avatar from '#lib/components/Avatar.svelte';
	import Name from '#lib/components/Name.svelte';
	import { api } from '#lib/api.ts';
	import { on } from '#lib/events.ts';
	import { session } from '#lib/session.svelte.ts';

	type Mon = { species: number; name: string; nickname: string | null; level: number; shiny: boolean };
	type Entry = {
		user: string;
		kind: 'ELITE_FOUR' | 'RED' | 'AAAA_PLUS' | 'AAAA_PLUS_PLUS';
		number: number;
		at: number;
		team: Mon[];
		reward?: string | null;
		rewardDex?: number | null;
	};
	type Tab = 'fame' | 'silver' | 'plus' | 'plus2';
	const REWARDS = 11;

	let rival = $state('Red');
	let seen = $state(false); // the viewer has met AAAA+: only then his tab
	let seenPP = $state(false); // the viewer has unlocked/seen AAAA++: only then his tab
	let entries = $state<Entry[] | null>(null);
	let tab = $state<Tab>('fame');
	let tiers = $state<(string | null)[]>([]);
	let pics = $state({ lance: true, red: true, 'aaaa-plus': true, 'aaaa-plus-plus': true });

	const load = () =>
		api<{ rival: string; entries: Entry[]; plus: boolean; plusPlus?: boolean }>('GET', '/hall-of-fame').then(
			(h) => ((rival = h.rival), (entries = h.entries), (seen = h.plus), (seenPP = !!h.plusPlus)),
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
		const offs = [on('ACHIEVEMENT_UNLOCKED', soon), on('PROGRESS', soon), on('AAAA_PLUS_WIN', soon), on('AAAA_PLUS_PLUS_WIN', soon)];
		return () => {
			clearTimeout(t);
			offs.forEach((off) => off());
		};
	});

	// Who waits there, by name only for a viewer who knows it: then the three read AAAA, AAAA+, AAAA++.
	const silver = $derived(rival === 'Red' ? 'Mt. Silver' : rival);
	const summit = $derived((entries ?? []).filter((e) => e.kind === 'RED'));
	const plus = $derived((entries ?? []).filter((e) => e.kind === 'AAAA_PLUS'));
	const plus2 = $derived((entries ?? []).filter((e) => e.kind === 'AAAA_PLUS_PLUS'));
	// Each Pib's wins over AAAA+ (their most is their number: wins count up from 1).
	const plusWins = $derived.by(() => {
		const by = new Map<string, number>();
		for (const e of plus) by.set(e.user, Math.max(by.get(e.user) ?? 0, e.number));
		return by;
	});
	const fameCount = $derived((entries ?? []).filter((e) => e.kind === 'ELITE_FOUR').length);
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
	const times = (n: number) => (n === 1 ? 'once' : n === 2 ? 'twice' : `${n} times`);
	// Falling snow and rising sparkles: fixed positions, so a scene looks the same on every visit.
	const SPECKS = Array.from({ length: 26 }, (_, i) => ({ x: (i * 37) % 100, delay: (i * 0.7) % 9, size: 2 + (i % 3) }));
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

{#snippet scene(who: 'lance' | 'red' | 'aaaa-plus' | 'aaaa-plus-plus', heading: string, lines: string[])}
	<header class="stage">
		<div class="specks" aria-hidden="true">
			{#each SPECKS as f, i (i)}
				<span style:left="{f.x}%" style:animation-delay="-{f.delay}s" style:width="{f.size}px" style:height="{f.size}px"></span>
			{/each}
		</div>
		{#if pics[who]}
			<img class="trainer" class:strip={who === 'aaaa-plus-plus'} src="/api/v1/hall-of-fame/{who}.png{who === 'aaaa-plus-plus' ? '?strip' : ''}" alt="" onerror={() => (pics[who] = false)} />
		{/if}
		<div class="said">
			<h1 class="pixel">{heading}</h1>
			{#each lines as line, i (i)}<p class="pixel">{line}</p>{/each}
		</div>
	</header>
{/snippet}

<SubPage>
	<div class="tabs" role="tablist" aria-label="Hall of Fame">
		<button type="button" role="tab" id="tab-fame" aria-controls="panel-fame" aria-selected={tab === 'fame'} class="fame" onclick={() => (tab = 'fame')}>
			Hall of Fame <span class="n">{inducted.length}</span>
		</button>
		<button type="button" role="tab" id="tab-silver" aria-controls="panel-silver" aria-selected={tab === 'silver'} class="silver" onclick={() => (tab = 'silver')}>
			{silver} <span class="n">{summit.length}</span>
		</button>
		{#if seen}
			<button type="button" role="tab" id="tab-plus" aria-controls="panel-plus" aria-selected={tab === 'plus'} class="plus" onclick={() => (tab = 'plus')}>
				AAAA+ <span class="n">{plus.length}</span>
			</button>
		{/if}
		{#if seenPP}
			<button type="button" role="tab" id="tab-plus2" aria-controls="panel-plus2" aria-selected={tab === 'plus2'} class="plus2" onclick={() => (tab = 'plus2')}>
				AAAA++ <span class="n">{plus2.length}</span>
			</button>
		{/if}
	</div>

	{#if entries === null}
		<p class="muted small">Loading the Hall of Fame…</p>
	{:else if tab === 'fame'}
		<div id="panel-fame" role="tabpanel" aria-labelledby="tab-fame" class="panel fame">
			{@render scene('lance', 'Hall of Fame', [
				inducted.length === 0
					? 'Nobody has made it yet.'
					: `${inducted.length} ${inducted.length === 1 ? config.brand.player : config.brand.players} beat the Elite Four, ${fameCount} ${fameCount === 1 ? 'time' : 'times'} in all.`
			])}
			{#if !inducted.length}
				<p class="empty">No {config.brand.player} has beaten the Elite Four yet.</p>
			{:else}
				<ol>
					{#each inducted as g, rank (g.user)}
						{@const latest = g.list[0]}
						{@const since = g.list.find((e) => e.number === 1)?.at}
						<li class="row" class:me={g.user === session.me?.id}>
							<div class="who">
								<span class="rank pixel">{rank + 1}</span>
								<Avatar user={g.user} size={40} />
								<div class="col">
									<b><Name user={g.user} link /></b>
									<span class="title pixel">Champion{g.list.length > 1 ? ` x${g.list.length}` : ''}</span>
									<span class="xs dim">{since ? `Since ${day(since)}` : 'Since before records began'}</span>
								</div>
							</div>
							<div class="teams">
								<span class="xs dim">Entry #{latest.number} · {when(latest.at)}</span>
								{@render team(latest.team, true)}
								{#if g.list.length > 1}
									<details>
										<summary>Every entry ({g.list.length})</summary>
										<ol class="older">
											{#each g.list.slice(1) as e (e.number)}
												<li>
													<span class="xs dim">Entry #{e.number} · {when(e.at)}</span>
													{@render team(e.team)}
												</li>
											{/each}
										</ol>
									</details>
								{/if}
							</div>
						</li>
					{/each}
				</ol>
			{/if}
		</div>
	{:else if tab === 'plus' && seen}
		<div id="panel-plus" role="tabpanel" aria-labelledby="tab-plus" class="panel silver plus">
			{@render scene('aaaa-plus', 'AAAA+', ['The pibgrimage is not over............', plus.length === 0 ? 'He has never lost.' : `He has lost ${times(plus.length)}.`])}
			{#if !plus.length}
				<p class="empty">No {config.brand.player} has beaten AAAA+. Beat AAAA once, then climb back up.</p>
			{:else}
				<ol>
					{#each plus as e (`${e.user}|${e.number}`)}
						<li class="row" class:me={e.user === session.me?.id}>
							<div class="who">
								<Avatar user={e.user} size={40} />
								<div class="col">
									<b><Name user={e.user} link /></b>
									<span class="title pixel">Beat AAAA+{e.number > 1 ? ` x${e.number}` : ''}</span>
									<span class="xs dim">{when(e.at)} · rewards {Math.min(plusWins.get(e.user) ?? 0, REWARDS)} / {REWARDS}</span>
								</div>
							</div>
							<div class="teams">
								{#if e.reward && e.rewardDex}
									<span class="reward" title="Win #{e.number}'s reward">
										<img src="/api/v1/game/icons/{e.rewardDex}.png" alt="" loading="lazy" />
										<span>Won <b>{e.reward}</b></span>
									</span>
								{/if}
								{@render team(e.team, true)}
							</div>
						</li>
					{/each}
				</ol>
			{/if}
		</div>
	{:else if tab === 'plus2' && seenPP}
		<div id="panel-plus2" role="tabpanel" aria-labelledby="tab-plus2" class="panel silver plus2">
			{@render scene('aaaa-plus-plus', 'AAAA++', ['0x79 PKMN♂?♀... SUMMIT ERR++', plus2.length === 0 ? 'Nobody has survived Lv 121.' : `He has been broken ${times(plus2.length)}.`])}
			{#if !plus2.length}
				<p class="empty">No {config.brand.player} has defeated AAAA++ yet. Claim all 11 AAAA+ rewards and climb back up.</p>
			{:else}
				<ol>
					{#each plus2 as e (`${e.user}|${e.number}`)}
						<li class="row" class:me={e.user === session.me?.id}>
							<div class="who">
								<Avatar user={e.user} size={40} />
								<div class="col">
									<b><Name user={e.user} link /></b>
									<span class="title pixel">Beat AAAA++{e.number > 1 ? ` x${e.number}` : ''}</span>
									<span class="xs dim">{when(e.at)} · Lv 121 · walks glitched</span>
								</div>
							</div>
							<div class="teams">
								{#if e.reward && e.rewardDex}
									<span class="reward" title="First win reward">
										<img src="/api/v1/game/icons/{e.rewardDex}.png" alt="" loading="lazy" />
										<span>Won <b>Shiny {e.reward} ✦</b></span>
									</span>
								{/if}
								{@render team(e.team, true)}
							</div>
						</li>
					{/each}
				</ol>
			{/if}
		</div>
	{:else}
		<div id="panel-silver" role="tabpanel" aria-labelledby="tab-silver" class="panel silver">
			{@render scene('red', silver, ['…', summit.length === 0 ? `${rival} has never lost.` : `${rival} has lost ${times(summit.length)}.`])}
			{#if !summit.length}
				<p class="empty">No {config.brand.player} has reached the summit and won. Yet.</p>
			{:else}
				<ol>
					{#each summit as e (`${e.user}|${e.number}`)}
						<li class="row" class:me={e.user === session.me?.id}>
							<div class="who">
								<Avatar user={e.user} size={40} />
								<div class="col">
									<b><Name user={e.user} link /></b>
									<span class="title pixel">Beat {rival}{e.number > 1 ? ' again' : ''}</span>
									<span class="xs dim">{when(e.at)}{e.number > 1 ? ` · win #${e.number}` : ''}{e.team.length === 1 ? ' · one Pokémon' : ''}</span>
								</div>
							</div>
							<div class="teams">{@render team(e.team, true)}</div>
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
	.tabs .plus[aria-selected='true'] {
		color: #ff2a4a;
		border-color: #ff2a4a;
	}
	.tabs .plus2[aria-selected='true'] {
		color: #10f0e0;
		border-color: #ff2050;
		text-shadow: 1px 0 #ff2050, -1px 0 #10f0e0;
	}
	/* AAAA++: glitched MissingNo. summit, the same in both themes. */
	.panel.silver.plus2,
	:global(:root[data-theme='light']) .panel.silver.plus2 {
		--bg: #0c0a14;
		--fg: #eef8ff;
		--dim: #8ea6b8;
		--line: #28203d;
		--me: #1d1433;
		--tile: #08060e;
		--head: #10f0e0;
		--title: #ff2050;
		--speck: #10f0e0;
		--sky: repeating-linear-gradient(0deg, rgb(16 240 224 / 0.05) 0 2px, transparent 2px 6px),
			radial-gradient(ellipse at 70% 0%, #3b0d2c, transparent 60%), linear-gradient(180deg, #06040b, #0c0a14);
		--floor: linear-gradient(160deg, transparent 50%, #2a1038 50.5%, #12081e 80%);
	}
	/* 60 pictures side by side (backend AaaaPlusPlus.glitched), 50 ms each; still, on a glitched one, with reduced motion. */
	.trainer.strip {
		object-fit: cover;
		object-position: calc(100% * 2 / 59) 0;
		animation: strip 3s steps(60, jump-none) infinite;
	}
	@keyframes strip {
		from {
			object-position: 0 0;
		}
		to {
			object-position: 100% 0;
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.trainer.strip {
			animation: none;
		}
	}
	@media (prefers-color-scheme: light) {
		:global(:root:not([data-theme='dark'])) .panel.silver.plus2 {
			--bg: #0c0a14;
			--fg: #eef8ff;
			--dim: #8ea6b8;
			--line: #28203d;
			--me: #1d1433;
			--tile: #08060e;
			--head: #10f0e0;
			--title: #ff2050;
			--speck: #10f0e0;
			--sky: repeating-linear-gradient(0deg, rgb(16 240 224 / 0.05) 0 2px, transparent 2px 6px),
				radial-gradient(ellipse at 70% 0%, #3b0d2c, transparent 60%), linear-gradient(180deg, #06040b, #0c0a14);
			--floor: linear-gradient(160deg, transparent 50%, #2a1038 50.5%, #12081e 80%);
		}
	}
	/* AAAA+: Mt. Silver in blood red, the same in both themes. */
	.panel.silver.plus,
	:global(:root[data-theme='light']) .panel.silver.plus {
		--bg: #1d0a10;
		--fg: #fbe9ec;
		--dim: #c99aa3;
		--line: #3d1620;
		--me: #3a121c;
		--tile: #140509;
		--head: #ff4a63;
		--title: #ffd24a;
		--speck: #ff6b80;
		--sky: radial-gradient(ellipse at 70% 0%, #6b1022, transparent 60%), linear-gradient(180deg, #0f0306, #1d0a10);
		--floor: linear-gradient(160deg, transparent 50%, #5a1424 50.5%, #2a0810 80%);
	}
	@media (prefers-color-scheme: light) {
		:global(:root:not([data-theme='dark'])) .panel.silver.plus {
			--bg: #1d0a10;
			--fg: #fbe9ec;
			--dim: #c99aa3;
			--line: #3d1620;
			--me: #3a121c;
			--tile: #140509;
			--head: #ff4a63;
			--title: #ffd24a;
			--speck: #ff6b80;
			--sky: radial-gradient(ellipse at 70% 0%, #6b1022, transparent 60%), linear-gradient(180deg, #0f0306, #1d0a10);
			--floor: linear-gradient(160deg, transparent 50%, #5a1424 50.5%, #2a0810 80%);
		}
	}
	.reward {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		margin-bottom: 6px;
		padding: 2px 10px 2px 2px;
		border-radius: 999px;
		border: 1px solid #ffd24a;
		background: rgb(255 210 74 / 0.12);
		font-size: 13px;
	}
	.reward img {
		width: 28px;
		height: 28px;
		image-rendering: pixelated;
	}
	.tabs .n {
		margin-left: 4px;
		font-size: 12px;
		color: var(--muted);
	}

	/* A scene: its palette in custom properties (dark here, light in the theme blocks at the end). --sky: the
	   stage's backdrop; --rays: light falling into the hall; --floor: what the trainer stands on (carpet, snow);
	   --speck: sparkles or snow; --bg/--line/--me: the list; --tile: inside each Pokémon's frame; --head/--title:
	   the scene's own colours. */
	.panel {
		border-radius: 14px;
		overflow: hidden;
		background: var(--bg);
		color: var(--fg);
		border: 1px solid var(--line);
	}
	.panel.fame {
		--bg: #1c1424;
		--fg: #f3ecde;
		--dim: #c5b6a2;
		--line: #3a2c3c;
		--me: #2e2236;
		--tile: #221a2c;
		--head: #f2c14e;
		--title: #f2c14e;
		--speck: #ffe08a;
		--sky: radial-gradient(ellipse at 50% -10%, #6b4a1e 0%, transparent 60%), linear-gradient(180deg, #2a1838, #1c1424);
		--floor: linear-gradient(180deg, #9b2335, #6e1626);
		--rays: repeating-conic-gradient(from 180deg at 50% -20%, #ffd46a22 0deg 6deg, transparent 6deg 14deg);
	}
	.panel.silver {
		--bg: #18263b;
		--fg: #e8eef5;
		--dim: #9fb3c8;
		--line: #2a3a52;
		--me: #22344f;
		--tile: #142033;
		--head: #cfe3f2;
		--title: #ff8a7a;
		--speck: #ffffff;
		--sky: radial-gradient(ellipse at 70% 0%, #2a3d5c, transparent 60%), linear-gradient(180deg, #0d1626, #18263b);
		--floor: linear-gradient(160deg, transparent 50%, #e6eef6 50.5%, #b9c9d9 80%);
		--rays: linear-gradient(transparent, transparent);
	}
	.stage {
		position: relative;
		display: flex;
		align-items: flex-end;
		gap: 18px;
		min-height: 150px;
		padding: 18px 20px 0;
		overflow: hidden;
		background: var(--floor) bottom / 100% 30px no-repeat, var(--rays), var(--sky);
	}
	.specks span {
		position: absolute;
		top: -6px;
		border-radius: 50%;
		background: var(--speck);
		opacity: 0.8;
		animation: fall 9s linear infinite;
	}
	.fame .specks span {
		top: auto;
		bottom: 20px;
		animation-name: rise;
		box-shadow: 0 0 4px var(--speck);
	}
	@keyframes fall {
		to {
			transform: translate(-30px, 200px);
			opacity: 0.2;
		}
	}
	@keyframes rise {
		to {
			transform: translate(10px, -160px);
			opacity: 0;
		}
	}
	.trainer {
		position: relative;
		width: 112px;
		height: 112px;
		image-rendering: pixelated;
		margin-bottom: 14px;
	}
	.said {
		position: relative;
		padding-bottom: 44px;
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.said h1 {
		margin: 0;
		font-size: 20px;
		color: var(--head);
		letter-spacing: 2px;
	}
	.said p {
		font-size: 12px;
		color: var(--dim);
	}
	.said p:last-child {
		color: var(--fg);
	}
	.empty {
		padding: 18px 20px;
		font-size: 13px;
		color: var(--dim);
	}
	.dim {
		color: var(--dim);
	}

	/* The list: one row per Pib (Hall of Fame) or per win (Mt. Silver). */
	.row {
		display: grid;
		grid-template-columns: 250px 1fr;
		align-items: center;
		gap: 14px;
		padding: 14px 20px;
		border-top: 1px solid var(--line);
	}
	.row.me {
		background: var(--me);
	}
	.row :global(a) {
		color: var(--fg);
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
		gap: 3px;
	}
	.rank {
		width: 22px;
		text-align: right;
		color: var(--head);
		font-size: 14px;
	}
	.title {
		font-size: 11px;
		color: var(--title);
	}
	.teams {
		display: flex;
		flex-direction: column;
		gap: 6px;
		min-width: 0;
	}
	summary {
		cursor: pointer;
		font-size: 13px;
		color: var(--head);
		width: fit-content;
	}
	.older {
		display: flex;
		flex-direction: column;
		gap: 10px;
		margin-top: 10px;
		padding-left: 12px;
		border-left: 2px solid var(--line);
	}
	.older li {
		display: flex;
		flex-direction: column;
		gap: 4px;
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
		--frame-bg: var(--tile);
		background: var(--tile);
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
		color: var(--dim);
	}
	.shiny {
		color: var(--r-legendary);
	}

	/* Light theme (picked, or the OS's under Auto): the hall in daylight gold, the summit on a bright winter day. */
	:global(:root[data-theme='light']) .panel.fame {
		--bg: #fbf5e8;
		--fg: #2b2118;
		--dim: #7a6a55;
		--line: #eadcc0;
		--me: #f5e7c4;
		--tile: #fffaf0;
		--head: #9a6a00;
		--title: #a4192d;
		--speck: #e0a800;
		--sky: radial-gradient(ellipse at 50% -10%, #ffe7a3 0%, transparent 65%), linear-gradient(180deg, #fff1cf, #fbf5e8);
		--floor: linear-gradient(180deg, #c8323f, #9b2335);
		--rays: repeating-conic-gradient(from 180deg at 50% -20%, #ffffff66 0deg 6deg, transparent 6deg 14deg);
	}
	:global(:root[data-theme='light']) .panel.silver {
		--bg: #eef4fa;
		--fg: #1b2a3d;
		--dim: #5d7189;
		--line: #d3e0ec;
		--me: #dde9f5;
		--tile: #ffffff;
		--head: #1f4d7a;
		--title: #c0392b;
		--speck: #8fa9c4;
		--sky: radial-gradient(ellipse at 70% 0%, #ffffff, transparent 60%), linear-gradient(180deg, #bcd3ea, #eef4fa);
		--floor: linear-gradient(160deg, transparent 50%, #ffffff 50.5%, #dbe6f0 80%);
	}
	@media (prefers-color-scheme: light) {
		:global(:root:not([data-theme='dark'])) .panel.fame {
			--bg: #fbf5e8;
			--fg: #2b2118;
			--dim: #7a6a55;
			--line: #eadcc0;
			--me: #f5e7c4;
			--tile: #fffaf0;
			--head: #9a6a00;
			--title: #a4192d;
			--speck: #e0a800;
			--sky: radial-gradient(ellipse at 50% -10%, #ffe7a3 0%, transparent 65%), linear-gradient(180deg, #fff1cf, #fbf5e8);
			--floor: linear-gradient(180deg, #c8323f, #9b2335);
			--rays: repeating-conic-gradient(from 180deg at 50% -20%, #ffffff66 0deg 6deg, transparent 6deg 14deg);
		}
		:global(:root:not([data-theme='dark'])) .panel.silver {
			--bg: #eef4fa;
			--fg: #1b2a3d;
			--dim: #5d7189;
			--line: #d3e0ec;
			--me: #dde9f5;
			--tile: #ffffff;
			--head: #1f4d7a;
			--title: #c0392b;
			--speck: #8fa9c4;
			--sky: radial-gradient(ellipse at 70% 0%, #ffffff, transparent 60%), linear-gradient(180deg, #bcd3ea, #eef4fa);
			--floor: linear-gradient(160deg, transparent 50%, #ffffff 50.5%, #dbe6f0 80%);
		}
	}

	@media (prefers-reduced-motion: reduce) {
		.specks {
			display: none;
		}
	}
	@media (max-width: 760px) {
		.row {
			grid-template-columns: 1fr;
			padding: 12px 14px;
		}
		.team,
		.team.big {
			grid-template-columns: repeat(3, minmax(0, 1fr));
		}
		.stage {
			padding: 14px 14px 0;
		}
		.trainer {
			width: 80px;
			height: 80px;
		}
	}
</style>
