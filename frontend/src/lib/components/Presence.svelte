<!-- "N online" in the top bar; hover, focus or tap shows who, each row a link to their profile. Live via PRESENCE events. A green dot: their Game Boy
     is running (the scoreboard's online); yellow "Idle": a tab open but the console paused (away, or another page). -->
<script lang="ts">
	import { initialsOf } from '#lib/pictures.svelte.ts';
	import Name from '#lib/components/Name.svelte';
	import { api } from '#lib/api.ts';
	import { on, onOpen } from '#lib/events.ts';
	import { board, watchBoard } from '#lib/board.svelte.ts';

	type Viewer = { id: string; name: string; picture: string | null };
	let viewers = $state<Viewer[]>([]);
	let open = $state(false);
	let broken = $state(new Set<string>());
	$effect(() => watchBoard());
	const playing = $derived(new Set(board.rows.filter((r) => r.online).map((r) => r.userId)));

	function load() {
		api<Viewer[]>('GET', '/presence')
			.then((v) => {
				viewers = v;
			})
			.catch(() => {});
	}

	$effect(() => {
		load();
		const offs = [
			on('PRESENCE', (v: Viewer[]) => {
				viewers = v;
			}),
			onOpen(load) // our own stream is registered by now, so the list includes us
		];
		return () => offs.forEach((off) => off());
	});

</script>

<div class="presence" class:open role="presentation" onmouseleave={() => (open = false)}>
	<button
		type="button"
		aria-expanded={open}
		aria-controls="presence-list"
		aria-label="{viewers.length} online"
		onclick={() => (open = !open)}
		onkeydown={(e) => e.key === 'Escape' && (open = false)}
	>
		<span class="dot" aria-hidden="true"></span>
		{viewers.length}<span class="word"> online</span>
	</button>
	<ul id="presence-list" aria-label="Connected players">
		{#each viewers as v (v.id)}
			<li>
				<a href="/pib/{encodeURIComponent(v.id)}" onclick={() => (open = false)}>
				{#if v.picture && !broken.has(v.id)}
					<img src={v.picture} alt="" referrerpolicy="no-referrer" onerror={() => (broken = new Set(broken).add(v.id))} />
				{:else}
					<span class="initials" aria-hidden="true">{initialsOf(v.id)}</span>
				{/if}
				<span class="name"><Name user={v.id} /></span>
				{#if playing.has(v.id)}<span class="state on" title="Playing">●</span>{:else}<span class="state idle" title="Tab open, Game Boy paused">Idle</span>{/if}
				</a>
			</li>
		{:else}
			<li class="empty">Nobody yet</li>
		{/each}
	</ul>
</div>

<style>
	.presence {
		position: relative;
	}
	button {
		display: inline-flex;
		align-items: center;
		gap: 8px;
		height: 32px;
		padding: 0 12px;
		border: 1px solid var(--border);
		border-radius: 999px;
		background: transparent;
		color: var(--text);
		font-size: 13px;
		font-weight: 600;
		white-space: nowrap;
	}
	button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	/* Phones: just the dot and the count. */
	@media (max-width: 760px) {
		.word {
			display: none;
		}
		button {
			padding: 0 10px;
		}
	}
	.dot {
		width: 8px;
		height: 8px;
		border-radius: 50%;
		background: #3ecf6e;
		box-shadow: 0 0 0 3px color-mix(in oklab, #3ecf6e, transparent 75%);
	}
	ul {
		display: none;
		position: absolute;
		top: 100%;
		right: 0; /* open leftward from the button's right edge, so it never runs off the window */
		z-index: 10;
		margin: 0;
		padding: 8px;
		min-width: 220px;
		max-width: calc(100vw - 32px);
		box-sizing: border-box;
		max-height: 320px;
		overflow-y: auto;
		list-style: none;
		background: var(--panel);
		border: 1px solid var(--border);
		border-radius: 12px;
		box-shadow: 0 12px 32px rgb(0 0 0 / 0.25);
		translate: 0 6px;
	}
	.presence:hover ul,
	.presence:focus-within ul,
	.open ul {
		display: block;
	}
	.presence::after {
		/* invisible hover bridge over the 6px gap */
		content: '';
		position: absolute;
		left: 0;
		right: 0;
		top: 100%;
		height: 8px;
	}
	.state {
		margin-left: auto;
		font-size: 11px;
		font-weight: 700;
	}
	.state.on {
		color: #3ecf6e;
	}
	.state.idle {
		padding: 1px 7px;
		border-radius: 999px;
		background: color-mix(in srgb, #e8b931 18%, transparent);
		color: #d9a514;
	}
	li {
		font-size: 14px;
	}
	li.empty {
		padding: 6px 8px;
	}
	/* The whole row opens their profile. */
	a {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 6px 8px;
		border-radius: 8px;
		color: inherit;
		text-decoration: none;
	}
	a:hover {
		background: color-mix(in srgb, var(--text) 8%, transparent);
	}
	a:focus-visible {
		outline: 2px solid var(--accent, currentColor);
		outline-offset: -2px;
	}
	img,
	.initials {
		width: 28px;
		height: 28px;
		border-radius: 50%;
		flex: none;
	}
	.initials {
		display: flex;
		align-items: center;
		justify-content: center;
		background: #2a9d8f;
		color: #fff;
		font-size: 11px;
		font-weight: 700;
	}
	.name {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.empty {
		color: var(--muted);
	}
</style>
