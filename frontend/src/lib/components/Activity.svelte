<!-- The activity feed, newest first (each player's name links to their profile): badges, catches, levels (pictures: FeedIcon).
     One Pib's catches (or sightings) in a row fold into one row (groupFeed). Each row takes its tier (entryRarity:
     catches the Pokémon's Power Rating, the rest tierOf): rare and up get a coloured edge, legendary a sparkle, and the
     points sit in a chip of that colour. A new row arrives with its tier's animation (arriveTier); times tick.
     limit: how many rows (the "Latest activity" strip shows one); events: show these instead of everyone's (a
     profile's recent feed). full (the Activity panel): filter chips, day breaks, and the chat's six faces on each row
     (POST /activity/reactions, FEED_REACTION; not on your own). A link battle is one entry, the winner's, told the
     same to everyone ("Ash beat Misty in a link battle", never "You"); older LINK_LOSS entries are left out. -->
<script lang="ts">
	import { feature } from '#lib/config.svelte.ts';
	import Name from '#lib/components/Name.svelte';
	import { board, watchBoard } from '#lib/board.svelte.ts';
	import FeedIcon from '#lib/components/FeedIcon.svelte';
	import { game, loadTiers, tiers, watchGame } from '#lib/game.svelte.ts';
	import {
		activityText,
		ago,
		dayLabel,
		entryRarity,
		FEED_FILTERS,
		feedId,
		groupFeed,
		inFeedFilter,
		listNames,
		RARITIES,
		type FeedFilter,
		type ScoreEvent
	} from '#lib/play.ts';
	import { nameOf } from '#lib/pictures.svelte.ts';
	import { session } from '#lib/session.svelte.ts';
	import { arriveTier } from '#lib/motion.ts';
	import { api } from '#lib/api.ts';
	import { on, onOpen } from '#lib/events.ts';
	import { REACTIONS } from '#lib/chat/messages.ts';

	let { limit = Infinity, label, events, full = false }: { limit?: number; label?: string; events?: ScoreEvent[]; full?: boolean } = $props();
	$effect(() => watchBoard());
	$effect(() => watchGame()); // species and badge names for the icons
	$effect(loadTiers);

	let now = $state(Date.now());
	$effect(() => {
		const tick = setInterval(() => (now = Date.now()), 15_000);
		return () => clearInterval(tick);
	});

	let filter = $state<FeedFilter>('all');
	const me = $derived(session.me?.id);

	// Keyed by the row's newest entry, so a new row animates in instead of relabelling the list.
	const rows = $derived.by(() => {
		const list = (events ?? board.activity).filter((e) => e.type !== 'LINK_LOSS' && (!full || inFeedFilter(filter, e, me)));
		const names = game.summary?.collection?.names ?? [];
		const seen: Record<string, number> = {};
		return groupFeed(list)
			.slice(0, limit)
			.map((group) => {
				const e = group[0];
				const k = feedId(e);
				seen[k] = (seen[k] ?? 0) + 1;
				const rarity = RARITIES[Math.max(...group.map((x) => RARITIES.indexOf(entryRarity(x, names, tiers.list))))];
				return { e, group, rarity, points: group.reduce((n, x) => n + x.points, 0), id: k, key: `${k}:${seen[k]}` };
			});
	});

	// Reactions (full only): entry id -> reaction -> user ids, for the newest entries; live through FEED_REACTION.
	let reactions = $state<Record<string, Record<string, string[]>>>({});
	let picking = $state<string | null>(null);
	$effect(() => {
		if (!full || !feature('feed-reactions')) return;
		const load = () =>
			api<Record<string, Record<string, string[]>>>('GET', '/activity/reactions?limit=100').then(
				(r) => (reactions = r),
				() => {}
			);
		load();
		const offs = [on('FEED_REACTION', (r: { id: string; reactions: Record<string, string[]> }) => (reactions[r.id] = r.reactions)), onOpen(load)];
		return () => offs.forEach((off) => off());
	});
	function react(id: string, reaction: string) {
		picking = null;
		api<Record<string, string[]>>('POST', '/activity/reactions', { id, reaction }).then(
			(r) => (reactions[id] = r),
			() => {}
		);
	}
	const mineOn = (id: string) => REACTIONS.find((r) => reactions[id]?.[r.id]?.includes(me ?? ''))?.id;
</script>

{#if full}
	<div class="filters" role="group" aria-label="Show">
		{#each FEED_FILTERS as f (f.id)}
			<button type="button" class="chip" aria-pressed={filter === f.id} onclick={() => (filter = f.id)}>{f.label}</button>
		{/each}
	</div>
{/if}
{#if rows.length}
	<ul class="feed" aria-label={label}>
		{#each rows as { e, group, rarity, points, id, key }, i (key)}
			{@const you = e.user === me && e.type !== 'LINK_WIN'}
			{@const own = e.user === me}
			{@const day = full ? dayLabel(e.at, now) : ''}
			{#if full && (i === 0 || dayLabel(rows[i - 1].e.at, now) !== day)}
				<li class="day">{day}</li>
			{/if}
			<li class="row r-{rarity}" in:arriveTier={{ tier: rarity }}>
				<span class="icons" class:stack={group.length > 1}>
					{#each group.slice(0, 3) as g (feedId(g))}<FeedIcon e={g} />{/each}
				</span>
				<span class="body">
					<span
						><b><Name user={e.user} link colored label={you ? 'You' : undefined} /></b>
						{#if group.length > 1}{e.type === 'CAUGHT' ? 'caught' : 'saw'}
							{listNames(group.map((g) => g.detail))}{:else if e.type === 'LINK_WIN' && e.detail}beat <b><Name user={e.detail} link colored /></b> in a link battle{:else if e.type === 'ACHIEVEMENT' && e.detail}unlocked
							<a class="ach" href="/pib/{encodeURIComponent(e.user)}?ach={encodeURIComponent(e.detail)}">{e.detail}</a>{:else}{activityText(e, '', (u) => (u === me && e.type !== 'LINK_WIN' ? 'you' : nameOf(u))).trim()}{/if}
						<span class="muted">· {ago(now - e.at)}</span></span
					>
					{#if full && feature('feed-reactions') && (Object.keys(reactions[id] ?? {}).length || picking === id)}
						<span class="faces" role="group" aria-label="Reactions">
							{#each REACTIONS.filter((r) => reactions[id]?.[r.id]?.length) as r (r.id)}
								{@const mine = reactions[id][r.id].includes(me ?? '')}
								<button type="button" class="face" class:on={mine} aria-pressed={mine} disabled={own} title={r.label} aria-label="{r.label}, {reactions[id][r.id].length}" onclick={() => react(id, r.id)}
									><img src={r.src} alt="" /><span>{reactions[id][r.id].length}</span></button
								>
							{/each}
							{#if picking === id}
								{#each REACTIONS.filter((r) => !reactions[id]?.[r.id]?.length) as r (r.id)}
									<button type="button" class="face pick" title={r.label} aria-label={r.label} onclick={() => react(id, r.id)}><img src={r.src} alt="" /></button>
								{/each}
							{/if}
						</span>
					{/if}
				</span>
				<span class="end">
					{#if points}<span class="pts">+{points}</span>{/if}
					{#if rarity === 'legendary'}<span class="sparkle" aria-hidden="true">✦</span>{/if}
					{#if full && !own && feature('feed-reactions')}
						<button
							type="button"
							class="react"
							class:open={picking === id}
							class:has={!!mineOn(id)}
							aria-expanded={picking === id}
							aria-label="React"
							title="React"
							onclick={() => (picking = picking === id ? null : id)}><img src={REACTIONS[0].src} alt="" /></button
						>
					{/if}
				</span>
			</li>
		{/each}
	</ul>
{:else}
	<p class="muted">{full && filter !== 'all' ? 'Nothing here yet.' : 'Nothing yet. Badges, catches and levels show up here.'}</p>
{/if}

<style>
	.ach {
		color: inherit;
		font-weight: 600;
		text-decoration: underline;
		text-decoration-color: color-mix(in srgb, currentColor 35%, transparent);
		text-underline-offset: 2px;
	}
	.ach:hover {
		text-decoration-color: currentColor;
	}
	.ach:focus-visible {
		outline: 2px solid var(--accent-text);
		outline-offset: 2px;
		border-radius: 3px;
	}
	.filters {
		display: flex;
		gap: 6px;
		overflow-x: auto;
		scrollbar-width: none;
		margin: 0 0 12px;
		flex: none;
	}
	.chip {
		flex: none;
		padding: 4px 11px;
		border: 1px solid var(--border);
		border-radius: 999px;
		background: transparent;
		color: var(--muted);
		font: inherit;
		font-size: 12px;
		font-weight: 600;
		cursor: pointer;
	}
	.chip[aria-pressed='true'] {
		background: var(--accent);
		border-color: var(--accent);
		color: var(--on-accent, #1a1400);
	}
	.chip:focus-visible,
	.face:focus-visible,
	.react:focus-visible {
		outline: 2px solid var(--accent-text);
		outline-offset: 2px;
	}
	.feed {
		margin: 0;
		padding: 0;
		list-style: none;
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.day {
		font-size: 11px;
		font-weight: 700;
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
		padding-top: 4px;
	}
	.day:first-child {
		padding-top: 0;
	}
	.row {
		--c: var(--r-common);
		border-radius: 8px;
		display: flex;
		align-items: flex-start;
		gap: 10px;
		font-size: 13px;
		line-height: 19px;
		min-width: 0;
		overflow-wrap: anywhere;
	}
	.r-uncommon {
		--c: var(--r-uncommon);
	}
	.r-rare {
		--c: var(--r-rare);
	}
	.r-epic {
		--c: var(--r-epic);
	}
	.r-legendary {
		--c: var(--r-legendary);
	}
	/* Rare and up stand out: an edge and a light wash of their colour. */
	.r-rare,
	.r-epic,
	.r-legendary {
		padding: 6px 8px 6px 7px;
		margin: 0 -8px 0 -10px;
		border-left: 3px solid var(--c);
		background: color-mix(in oklab, var(--c) 10%, transparent);
	}
	.icons {
		flex: none;
		display: flex;
	}
	.icons.stack > :global(*:not(:first-child)) {
		margin-left: -14px;
	}
	.body {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.end {
		flex: none;
		display: flex;
		align-items: center;
		gap: 4px;
	}
	.pts {
		padding: 0 7px;
		border-radius: 999px;
		background: color-mix(in oklab, var(--c) 18%, transparent);
		color: color-mix(in oklab, var(--c), var(--text) 35%);
		font-size: 11px;
		font-weight: 700;
		line-height: 18px;
		white-space: nowrap;
	}
	.sparkle {
		color: var(--c);
		font-size: 12px;
		animation: twinkle 1.6s ease-in-out infinite;
	}
	@keyframes twinkle {
		50% {
			opacity: 0.3;
			scale: 0.7;
		}
	}
	.react {
		display: grid;
		place-items: center;
		width: 24px;
		height: 24px;
		padding: 0;
		border: none;
		border-radius: 50%;
		background: transparent;
		cursor: pointer;
		opacity: 0.45;
	}
	.react img {
		width: 16px;
		height: 16px;
		filter: grayscale(1);
	}
	.react:hover,
	.react.open,
	.react.has {
		opacity: 1;
	}
	.react.open img,
	.react:hover img {
		filter: none;
	}
	.faces {
		display: flex;
		flex-wrap: wrap;
		gap: 4px;
	}
	.face {
		display: inline-flex;
		align-items: center;
		gap: 3px;
		height: 24px;
		padding: 0 6px;
		border: 1px solid var(--border);
		border-radius: 999px;
		background: var(--sunk);
		color: var(--text);
		font: inherit;
		font-size: 11px;
		font-weight: 700;
		cursor: pointer;
	}
	.face img {
		width: 16px;
		height: 16px;
	}
	.face.on {
		border-color: var(--accent);
		background: color-mix(in oklab, var(--accent) 22%, transparent);
	}
	.face:disabled {
		cursor: default;
	}
	.face.pick {
		padding: 0 4px;
	}
	p {
		margin: 0;
	}
	.muted {
		font-size: 13px;
		color: var(--muted);
	}
	@media (prefers-reduced-motion: reduce) {
		.sparkle {
			animation: none;
		}
	}
</style>
