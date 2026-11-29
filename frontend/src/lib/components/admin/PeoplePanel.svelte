<!-- Everyone in one table: the allowlist (GET /admin/users: who may sign in, their role, mute and ban) joined with
     the scoreboard (GET /scoreboard, SCOREBOARD_CHANGED: their game, points) and who has a tab open (presence). Bots are scoreboard players
     with no allowlist entry (seeded test runs): they cannot sign in, so they have no role, mute, ban or remove.
     Filter All / People / Bots; Manage opens the player's admin page; the ⋯ menu holds the rest (role, mute for 10 min /
     1 h / 1 day, ban, reset, remove). One compact row per person on every size. -->
<script lang="ts">
	import { onMount } from 'svelte';
	import { api } from '#lib/api.ts';
	import { on, onOpen } from '#lib/events.ts';
	import { color, type Cartridge } from '#lib/cartridges.ts';
	import type { ScoreRow } from '#lib/play.ts';
	import { nameOf, needPicture } from '#lib/pictures.svelte.ts';
	import { act } from './admin.svelte';
	import Pager from './Pager.svelte';

	type Role = 'PLAYER' | 'ADMIN';
	type User = { id: string; role: Role; banned: boolean; mutedUntil: number | null };
	type Person = { id: string; user: User | null; row: ScoreRow | null };
	type Filter = 'all' | 'people' | 'bots';

	let users = $state<User[]>([]);
	let rows = $state<ScoreRow[]>([]);
	// Online = a tab open (GET /presence, PRESENCE), the same list as the top bar's "N online".
	let present = $state(new Set<string>());
	let names = $state<Record<string, string>>({});
	let tints = $state<Record<string, string>>({}); // cartridge id -> its version colour
	let email = $state('');
	let role = $state<Role>('PLAYER');
	let filter = $state<Filter>('all');
	const PER_PAGE = 15;
	let page = $state(0);

	// Online first, then by points.
	const everyone = $derived.by(() => {
		const byId = new Map<string, Person>();
		for (const u of users) byId.set(u.id, { id: u.id, user: u, row: null });
		for (const r of rows) byId.set(r.userId, { id: r.userId, user: byId.get(r.userId)?.user ?? null, row: r });
		const pts = (p: Person) => p.row?.points ?? -1;
		return [...byId.values()].sort((a, b) => Number(present.has(b.id)) - Number(present.has(a.id)) || pts(b) - pts(a));
	});
	const counts = $derived({ all: everyone.length, people: everyone.filter((p) => p.user).length, bots: everyone.filter((p) => !p.user).length });
	const listed = $derived(filter === 'all' ? everyone : everyone.filter((p) => (filter === 'bots' ? !p.user : !!p.user)));
	const shown = $derived(listed.slice(page * PER_PAGE, (page + 1) * PER_PAGE));
	$effect(() => shown.forEach((p) => needPicture(p.id))); // their nicknames

	async function loadUsers() {
		const list = await act('Load users', () => api<User[]>('GET', '/admin/users'), undefined, true);
		if (list) users = list;
	}
	onMount(async () => {
		loadUsers();
		rows = (await act('Load players', () => api<ScoreRow[]>('GET', '/scoreboard'), undefined, true)) ?? [];
		const carts = await act('Load cartridges', () => api<Cartridge[]>('GET', '/admin/cartridges'), undefined, true);
		names = Object.fromEntries((carts ?? []).map((c) => [c.id, c.name]));
		tints = Object.fromEntries((carts ?? []).flatMap((c) => (color(c) ? [[c.id, color(c)!]] : [])));
	});
	// Someone let in from Access requests joins the list; scores and who is online stay live.
	$effect(() => on('ACCESS_REQUESTS', loadUsers));
	$effect(() => on('SCOREBOARD_CHANGED', (r: ScoreRow[]) => (rows = r)));
	const setPresent = (v: { id: string }[]) => (present = new Set(v.map((x) => x.id)));
	$effect(() => {
		const load = () => api<{ id: string }[]>('GET', '/presence').then(setPresent, () => {});
		const offs = [on('PRESENCE', setPresent), onOpen(load)];
		load();
		return () => offs.forEach((off) => off());
	});

	const enc = encodeURIComponent;
	const until = (ms: number) => new Date(ms).toLocaleString([], { dateStyle: 'short', timeStyle: 'short' });

	// Runs an action that returns no body, then reloads the allowlist.
	async function change(label: string, fn: () => Promise<unknown>, confirmText?: string) {
		if (await act(label, () => fn().then(() => true), confirmText)) await loadUsers();
	}
	async function add(e: SubmitEvent) {
		e.preventDefault();
		await change(`Add ${email}`, () => api('POST', '/admin/allowlist', { email, role }));
		email = '';
	}
	async function reset(id: string) {
		await act(
			`Reset ${id}`,
			() => api('DELETE', `/admin/players/${enc(id)}`),
			`Reset ${id}? This deletes their game choice, save, points and activity. They pick a game again. It cannot be undone.`
		);
	}
	const MUTES: [number, string][] = [[10, '10 min'], [60, '1 hour'], [1440, '1 day']];
	// Closes the ⋯ menu it was picked from.
	const shut = (e: Event) => (e.currentTarget as HTMLElement).closest('details')?.removeAttribute('open');

	function pick(f: Filter) {
		filter = f;
		page = 0;
	}
</script>

<section class="panel" aria-labelledby="people-h">
	<div class="people-head">
		<h2 id="people-h" class="pixel">People</h2>
		<div class="filters" role="group" aria-label="Show">
			{#each [['all', 'All'], ['people', 'People'], ['bots', 'Bots']] as const as [f, label] (f)}
				<button type="button" aria-pressed={filter === f} onclick={() => pick(f)}>{label} <span class="n">{counts[f]}</span></button>
			{/each}
		</div>
		<form class="add row" onsubmit={add}>
			<input type="email" required bind:value={email} autocomplete="off" placeholder="Add by email" aria-label="Email to add" />
			<span class="role-pick" role="radiogroup" aria-label="Role for new person">
				{#each [['PLAYER', 'Player'], ['ADMIN', 'Admin']] as const as [r, label] (r)}
					<button type="button" role="radio" aria-checked={role === r} onclick={() => (role = r)}>{label}</button>
				{/each}
			</span>
			<button class="primary">Add</button>
		</form>
	</div>

	<ul class="people-list">
		{#each shown as p (p.id)}
			<li class:bot={!p.user}>
				<span
					class="dot"
					class:on={present.has(p.id) && p.row?.online}
					class:idle={present.has(p.id) && !p.row?.online}
					title={present.has(p.id) ? (p.row?.online ? 'Playing' : 'Idle: tab open, Game Boy paused') : 'Offline'}
				></span>
				<div class="who">
					<b class="name"
						><a href="/admin/players/{enc(p.id)}">{nameOf(p.id)}</a>{#if p.user?.role === 'ADMIN'}<span class="tag">Admin</span>{/if}{#if !p.user}<span
								class="tag bot-tag"
								title="On the scoreboard but not on the allowlist: cannot sign in">Bot</span
							>{/if}{#if p.user?.banned}<span class="tag danger-tag">Banned</span>{/if}{#if p.user?.mutedUntil}<span
								class="tag"
								title="Muted until {until(p.user.mutedUntil)}">Muted</span
							>{/if}</b
					>
					<span class="email">{p.id}</span>
					{#if p.row?.game}<span class="game" style:--game={tints[p.row.game] ?? null}
							>{(names[p.row.game] ?? p.row.game).replace(/^Pokémon /, '')}</span
						>{/if}
					<span class="sr">{present.has(p.id) ? (p.row?.online ? 'Playing' : 'Idle') : 'Offline'}</span>
				</div>
				<span class="pts">{p.row ? p.row.points.toLocaleString() : '–'}<small> pts</small></span>
				<a class="manage" href="/admin/players/{enc(p.id)}">Manage</a>
				<details class="more">
					<summary aria-label="More for {p.id}">⋯</summary>
					<div class="menu">
						{#if p.user}
							{@const u = p.user}
							<button
								type="button"
								onclick={(e) => {
									shut(e);
									change(`Make ${p.id} ${u.role === 'ADMIN' ? 'a player' : 'an admin'}`, () =>
										api('PUT', `/admin/allowlist/${enc(p.id)}`, { role: u.role === 'ADMIN' ? 'PLAYER' : 'ADMIN' })
									);
								}}>{u.role === 'ADMIN' ? 'Make player' : 'Make admin'}</button
							>
							{#if u.mutedUntil}
								<button type="button" onclick={(e) => (shut(e), change(`Unmute ${p.id}`, () => api('DELETE', `/admin/users/${enc(p.id)}/mute`)))}>Unmute</button>
							{:else}
								{#each MUTES as [minutes, label] (minutes)}
									<button type="button" onclick={(e) => (shut(e), change(`Mute ${p.id}`, () => api('POST', `/admin/users/${enc(p.id)}/mute`, { minutes })))}
										>Mute {label}</button
									>
								{/each}
							{/if}
							{#if u.banned}
								<button type="button" onclick={(e) => (shut(e), change(`Unban ${p.id}`, () => api('DELETE', `/admin/users/${enc(p.id)}/ban`)))}>Unban</button>
							{:else}
								<button type="button" class="danger" onclick={(e) => (shut(e), change(`Ban ${p.id}`, () => api('POST', `/admin/users/${enc(p.id)}/ban`), `Ban ${p.id}?`))}
									>Ban</button
								>
							{/if}
						{/if}
						{#if p.row}<button type="button" class="danger" onclick={(e) => (shut(e), reset(p.id))}>Reset run</button>{/if}
						{#if p.user}
							<button
								type="button"
								class="danger"
								disabled={p.user.role === 'ADMIN'}
								title={p.user.role === 'ADMIN' ? 'Make them a player first' : undefined}
								onclick={(e) => {
									shut(e);
									change(`Remove ${p.id}`, () => api('DELETE', `/admin/allowlist/${enc(p.id)}`), `Remove ${p.id}? They lose access, and their game choice, save, points and activity are deleted. It cannot be undone.`);
								}}>Remove</button
							>
						{/if}
					</div>
				</details>
			</li>
		{:else}
			<li class="muted empty">{filter === 'bots' ? 'No bots.' : 'Nobody yet.'}</li>
		{/each}
	</ul>
	<Pager bind:page total={listed.length} perPage={PER_PAGE} label="People pages" noun="people" />
</section>

<style>
	.people-head {
		display: flex;
		align-items: center;
		gap: 10px 12px;
		flex-wrap: wrap;
	}
	.filters {
		display: flex;
		gap: 4px;
	}
	.filters button {
		height: 30px !important;
		padding: 0 12px !important;
		border-radius: 999px !important;
		border: 1px solid var(--border) !important;
		background: none;
		color: var(--muted);
		font-weight: 600;
	}
	.filters button[aria-pressed='true'] {
		border-color: var(--accent-text) !important;
		color: var(--accent-text);
		background: var(--accent-tint);
	}
	.n {
		font-weight: 400;
		opacity: 0.8;
	}
	.add {
		flex: 1 1 300px;
		justify-content: flex-end;
		align-items: center !important;
		flex-wrap: nowrap !important;
		gap: 6px !important;
	}
	.add input {
		flex: 1;
		min-width: 0;
		max-width: 320px;
	}
	.people-list {
		margin: 0;
		padding: 0;
		list-style: none;
	}
	.people-list li {
		position: relative;
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 10px 8px;
		border-radius: 10px;
		border-bottom: 1px solid var(--border);
	}
	.people-list li:last-child {
		border-bottom: none;
	}
	.empty {
		justify-content: center;
		padding: 16px !important;
	}
	.dot {
		flex: none;
		width: 9px;
		height: 9px;
		border-radius: 50%;
		background: color-mix(in srgb, var(--muted) 45%, transparent);
	}
	.dot.idle {
		background: #e8b931;
		box-shadow: 0 0 0 3px rgb(232 185 49 / 0.2);
	}
	.dot.on {
		background: #3fae4a;
		box-shadow: 0 0 0 3px rgb(63 174 74 / 0.2);
	}
	.who {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-direction: column;
		gap: 1px;
	}
	.name {
		display: flex;
		align-items: center;
		gap: 6px;
		min-width: 0;
		white-space: nowrap;
		overflow: hidden;
	}
	li.bot .name {
		color: var(--muted);
	}
	.email {
		font-size: 12px;
		color: var(--muted);
		overflow-wrap: anywhere;
	}
	/* The game as a chip in its version's colour. */
	.game {
		align-self: flex-start;
		margin-top: 3px;
		padding: 1px 8px;
		border-radius: 999px;
		border: 1px solid color-mix(in srgb, var(--game, var(--muted)) 70%, transparent);
		background: color-mix(in srgb, var(--game, var(--muted)) 16%, transparent);
		color: color-mix(in srgb, var(--game, var(--muted)) 75%, var(--text));
		font-size: 11px;
		font-weight: 700;
	}
	.sr {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip: rect(0 0 0 0);
	}
	.pts {
		flex: none;
		font-weight: 700;
		font-variant-numeric: tabular-nums;
	}
	.pts small {
		color: var(--muted);
		font-weight: 400;
	}
	.manage {
		flex: none;
		padding: 5px 10px;
		border: 1px solid var(--border-strong);
		border-radius: 8px;
		color: var(--text);
		font-size: 13px;
		font-weight: 600;
		text-decoration: none;
	}
	.manage:hover {
		border-color: var(--accent-text);
	}
	.more {
		position: relative;
		flex: none;
	}
	.more summary {
		display: grid;
		place-items: center;
		width: 32px;
		height: 30px;
		border: 1px solid var(--border-strong);
		border-radius: 8px;
		list-style: none;
		cursor: pointer;
		font-weight: 800;
		user-select: none;
	}
	.more summary::-webkit-details-marker {
		display: none;
	}
	.more[open] summary {
		border-color: var(--accent-text);
	}
	.menu {
		position: absolute;
		right: 0;
		top: calc(100% + 4px);
		z-index: 10;
		display: flex;
		flex-direction: column;
		min-width: 160px;
		padding: 4px;
		border: 1px solid var(--border-strong);
		border-radius: 10px;
		background: var(--panel);
		box-shadow: 0 8px 24px rgb(0 0 0 / 0.3);
	}
	.menu button {
		height: 34px !important;
		padding: 0 10px !important;
		border: none !important;
		border-radius: 6px !important;
		text-align: left;
		white-space: nowrap;
	}
	.menu button:hover:not(:disabled) {
		background: var(--border);
	}
	.tag {
		display: inline-flex;
		align-items: center;
		padding: 1px 7px;
		border-radius: 999px;
		border: 1px solid var(--border-strong);
		font-size: 10px;
		font-weight: 700;
		color: var(--muted);
	}
	.danger-tag {
		border-color: var(--danger);
		color: var(--danger);
	}
	.bot-tag {
		border-style: dashed;
	}
	.name a {
		color: inherit;
		text-decoration: none;
		overflow: hidden;
		text-overflow: ellipsis;
	}
	.name a:hover {
		text-decoration: underline;
	}
	/* The whole row opens their admin page (the name's link stretched over it); the buttons stay on top. */
	.name a::after {
		content: '';
		position: absolute;
		inset: 0;
	}
	.people-list li:hover {
		background: color-mix(in srgb, var(--muted) 6%, transparent);
	}
	.manage,
	.more {
		position: relative;
		z-index: 1;
	}
	/* New person's role: a two-way switch (a native select's pop-up lands in odd places on phones). */
	.role-pick {
		flex: none;
		box-sizing: border-box;
		height: 36px;
		display: inline-flex;
		align-items: center;
		padding: 2px;
		gap: 2px;
		border: 1px solid var(--border-strong);
		border-radius: 10px;
	}
	.role-pick button {
		height: 30px !important;
		flex: 1;
		padding: 0 10px !important;
		border: none !important;
		border-radius: 7px !important;
		background: none;
		color: var(--muted);
		font-weight: 600;
		cursor: pointer;
	}
	.role-pick button[aria-checked='true'] {
		background: var(--accent-tint, var(--sunk));
		color: var(--accent-text);
	}
	/* Phones: one line each, the name opens Manage. Adding someone: the email on its own line, then the role and Add
	   sharing the next, on the same grid as the list. */
	@media (max-width: 760px) {
		.add {
			flex: 1 1 100% !important;
			display: grid !important;
			grid-template-columns: 1fr auto;
			gap: 8px !important;
		}
		.add input {
			grid-column: 1 / -1;
			width: 100%;
			box-sizing: border-box;
		}
		.add .role-pick {
			width: 100%;
		}
		.add input {
			max-width: none;
		}
		.manage {
			display: none !important;
		}

	}
</style>
