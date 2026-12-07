<!-- /hall-of-fame: every team that entered the Hall of Fame (the game's own record, from each Pib's battery save) and
     every team that beat Mt. Silver's trainer (kept as he fell), newest first (GET /hall-of-fame). He is "Red" to
     anyone who has not beaten him yet: the server sends the name the viewer may see (rival). Sprites from the viewer's
     ROM, framed by their Power Rating tier as the party cards are. A new medal (ACHIEVEMENT_UNLOCKED) or progress
     fetches it again. -->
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
	type Filter = 'all' | 'ELITE_FOUR' | 'RED';

	let rival = $state('Red');
	let entries = $state<Entry[] | null>(null);
	let filter = $state<Filter>('all');
	let tiers = $state<(string | null)[]>([]);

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

	const shown = $derived((entries ?? []).filter((e) => filter === 'all' || e.kind === filter));
	const count = (kind: Entry['kind']) => (entries ?? []).filter((e) => e.kind === kind).length;
	const when = (at: number) => (at ? new Date(at).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }) : 'Before records began');
	const what = (e: Entry) => (e.kind === 'ELITE_FOUR' ? `Hall of Fame #${e.number}` : `Beat ${rival}${e.number > 1 ? ` · win #${e.number}` : ''}`);
	const FILTERS = $derived<[Filter, string][]>([
		['all', 'All'],
		['ELITE_FOUR', `Elite Four (${count('ELITE_FOUR')})`],
		['RED', `${rival} on Mt. Silver (${count('RED')})`]
	]);
</script>

<svelte:head><title>{title('Hall of Fame')}</title></svelte:head>

<SubPage>
	<div class="head">
		<h1 class="pixel">Hall of Fame</h1>
		<p class="muted small">Every team that beat the Elite Four, and every team that beat {rival} on Mt. Silver.</p>
	</div>

	<div class="chips" role="group" aria-label="Show">
		{#each FILTERS as [f, label] (f)}
			<button type="button" aria-pressed={filter === f} onclick={() => (filter = f)}>{label}</button>
		{/each}
	</div>

	{#if entries === null}
		<p class="muted small">Loading the Hall of Fame…</p>
	{:else if !shown.length}
		<p class="muted small">No {config.brand.player} has made it here yet.</p>
	{:else}
		<ol class="entries">
			{#each shown as e (`${e.user}|${e.kind}|${e.number}`)}
				<li class="entry {e.kind === 'RED' ? 'red' : 'e4'}" class:me={e.user === session.me?.id}>
					<div class="who">
						<Avatar user={e.user} size={36} />
						<div class="col">
							<b><Name user={e.user} link /></b>
							<span class="kind">{what(e)}</span>
							<span class="muted xs">{when(e.at)}</span>
						</div>
					</div>
					<ul class="team" aria-label="Team">
						{#each e.team as m, i (i)}
							<li class="mon {tiers[m.species] ? `tier-card tier-${tiers[m.species]}` : ''}" title={m.nickname ? `${m.nickname} (${m.name})` : m.name}>
								<img src="/api/v1/game/icons/{m.species}.png" alt="" loading="lazy" />
								<span class="nick">{m.nickname ?? m.name}{#if m.shiny}<span class="shiny" aria-label="shiny"> ✦</span>{/if}</span>
								<span class="muted xs">Lv {m.level}</span>
							</li>
						{/each}
					</ul>
				</li>
			{/each}
		</ol>
	{/if}
</SubPage>

<style>
	.head {
		margin: 8px 0 10px;
	}
	h1 {
		margin: 0 0 6px;
		font-size: 20px;
	}
	.pixel {
		font-family: var(--pixel-font);
	}
	p {
		margin: 0;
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
	.chips {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
		margin-bottom: 10px;
	}
	.chips button {
		padding: 5px 12px;
		border: 1px solid var(--border-strong);
		border-radius: 999px;
		background: none;
		color: var(--text);
		font: 600 13px var(--body-font);
		cursor: pointer;
	}
	.chips button[aria-pressed='true'] {
		background: var(--accent-tint);
		border-color: var(--accent-text);
	}
	ol,
	ul {
		list-style: none;
		margin: 0;
		padding: 0;
	}
	.entry {
		display: grid;
		grid-template-columns: 220px 1fr;
		align-items: center;
		gap: 14px;
		padding: 12px 4px 12px 12px;
		border-top: 1px solid var(--border);
		border-left: 3px solid var(--hof, var(--border-strong));
	}
	.entry.e4 {
		--hof: var(--r-legendary);
	}
	.entry.red {
		--hof: var(--danger);
	}
	.entry.me {
		background: var(--accent-tint);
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
	}
	.kind {
		font: 12px var(--pixel-font);
		color: color-mix(in oklab, var(--hof), var(--text) 35%);
		margin: 3px 0 2px;
	}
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
		width: 56px;
		height: 56px;
		image-rendering: pixelated;
	}
	.nick {
		font-size: 12px;
		font-weight: 600;
		max-width: 100%;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.shiny {
		color: var(--r-legendary);
	}
	@media (max-width: 760px) {
		.entry {
			grid-template-columns: 1fr;
			gap: 8px;
		}
		.team {
			grid-template-columns: repeat(3, minmax(0, 1fr));
		}
	}
</style>
