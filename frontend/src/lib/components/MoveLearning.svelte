<!-- The move a Pokémon is learning (MOVE_LEARNING from backend MoveLearning): while the game asks "Delete an older
     move?" and "Which move should be forgotten?", a card with the new move's type, category, power, accuracy, PP and
     the ROM's description, and the four it knows; the one under the game's cursor is outlined and opened, with how the
     new one compares. Once learned, a short "learned" card. docked: in the Link cable card's slot, in its place
     (desktop and tablets); else floating across the top (phones, where that
     panel is a tab), with Hide. /play mounts one of each; each shows only where it belongs. Text only, never HTML. -->
<script lang="ts">
	import { on } from '#lib/events.ts';
	import { session } from '#lib/session.svelte.ts';
	import { TYPE_COLORS } from '#lib/play.ts';

	type Move = { name: string; type: string; category: string; power: number | null; accuracy: number; pp: number; maxPp: number; description: string | null };
	type Learning = {
		user: string;
		state: 'asking' | 'choosing' | 'closed' | 'learned';
		species?: number;
		mon?: string;
		level?: number;
		move?: Move;
		moves?: Move[];
		cursor?: number;
	};

	let { user, docked = false }: { user?: string; docked?: boolean } = $props();
	const whose = $derived(user ?? session.me?.id);

	let open = $state<Learning | null>(null);
	let learned = $state<Learning | null>(null);
	let hidden = $state(false);
	let closing: ReturnType<typeof setTimeout> | undefined;
	let fading: ReturnType<typeof setTimeout> | undefined;

	$effect(() =>
		on('MOVE_LEARNING', (e: Learning) => {
			if (e.user !== whose) return;
			if (e.state === 'learned') {
				learned = e;
				clearTimeout(fading);
				fading = setTimeout(() => (learned = null), 6000);
			} else if (e.state === 'closed') {
				// "Stop learning X?" closes it for a moment before asking again: wait a little before hiding.
				clearTimeout(closing);
				closing = setTimeout(() => (open = null), 1500);
			} else {
				clearTimeout(closing);
				if (!open) hidden = false;
				open = e;
				learned = null;
			}
		})
	);

	const cap = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);
	const pow = (m: Move) => m.power ?? '—';
	function compare(next: Move, old: Move): string {
		if (next.power != null && old.power == null) return `▲ ${next.name} does damage, ${old.name} doesn't`;
		if (next.power == null && old.power != null) return `▼ ${next.name} does no damage`;
		if (next.power == null || old.power == null) return '';
		const d = next.power - old.power;
		return d > 0 ? `▲ ${next.name} has ${d} more power` : d < 0 ? `▼ ${next.name} has ${-d} less power` : `${next.name} has the same power`;
	}
</script>

{#snippet stats(m: Move, big = false)}
	<span class="stats" class:big>
		<span><span class="k">Pow</span> <b>{pow(m)}</b></span>
		<span><span class="k">Acc</span> <b>{m.accuracy}%</b></span>
		<span><span class="k">PP</span> <b>{m.pp === m.maxPp ? m.maxPp : `${m.pp}/${m.maxPp}`}</b></span>
	</span>
{/snippet}
{#snippet type(m: Move)}
	<span class="type" style:--t={TYPE_COLORS[m.type] ?? 'var(--border)'}>{cap(m.type)}</span>
{/snippet}

{#if open?.move && !docked}
	{@const nu = open.move}
	{@const sel = open.cursor != null && open.cursor >= 0 ? open.moves?.[open.cursor] : undefined}
	<!-- Phones: over the Game Boy screen only, so the controller stays free; the four in a 2x2 grid. -->
	<aside class="learning compact" class:hidden aria-label="Learning a move" aria-live="polite">
		<header>
			{#if open.species}<img class="mon" src="/api/v1/game/icons/{open.species}.png" alt="" />{/if}
			<p class="who"><span class="muted">{open.mon} Lv {open.level}</span> <b>learning {nu.name}</b></p>
			<button type="button" class="hide" onclick={() => (hidden = !hidden)} aria-expanded={!hidden}>{hidden ? 'Show' : 'Hide'}</button>
		</header>
		{#if !hidden}
			<section class="new" style:--t={TYPE_COLORS[nu.type] ?? 'var(--border)'}>
				<p class="row">
					<span class="name pixel">{nu.name}</span>
					{@render type(nu)}<span class="cat">{cap(nu.category)}</span>
				</p>
				{@render stats(nu)}
				{#if nu.description}<p class="desc">{nu.description}</p>{/if}
			</section>
			<ul class="grid">
				{#each open.moves ?? [] as m, i (i)}
					<li class:on={sel === m}>
						<span class="name pixel">{m.name}</span>
						<span class="muted">{cap(m.type)} · Pow {pow(m)} · PP {m.pp}</span>
					</li>
				{/each}
			</ul>
			{#if sel}
				<p class="picked">
					<span>{sel.description ?? ''}</span>
					{#if compare(nu, sel)}<b class="delta" class:worse={compare(nu, sel).startsWith('▼') || compare(nu, sel).includes('no damage')}>{compare(nu, sel)}</b>{/if}
				</p>
			{:else}
				<p class="muted">Say Yes in the game to pick the one to forget.</p>
			{/if}
		{/if}
	</aside>
{:else if open?.move}
	{@const nu = open.move}
	{@const sel = open.cursor != null && open.cursor >= 0 ? open.moves?.[open.cursor] : undefined}
	<aside class="learning" class:docked class:hidden aria-label="Learning a move" aria-live="polite">
		<header>
			{#if open.species}<img class="mon" src="/api/v1/game/icons/{open.species}.png" alt="" />{/if}
			<div class="who">
				<span class="muted">{open.mon} · Lv {open.level}</span>
				<b>Trying to learn {nu.name}</b>
			</div>
			{#if !docked}<button type="button" class="hide" onclick={() => (hidden = !hidden)} aria-expanded={!hidden}>{hidden ? 'Show' : 'Hide'}</button>{/if}
		</header>
		{#if !hidden}
			<section class="new" style:--t={TYPE_COLORS[nu.type] ?? 'var(--border)'}>
				<p class="row">
					<span class="tag">New</span>
					<span class="name pixel">{nu.name}</span>
					<span class="end">{@render type(nu)}<span class="cat">{cap(nu.category)}</span></span>
				</p>
				{@render stats(nu, true)}
				{#if nu.description}<p class="desc">{nu.description}</p>{/if}
			</section>
			<p class="sub">
				<b>{open.state === 'choosing' ? 'Which one to forget?' : 'Forget one of these?'}</b>
				{#if open.state === 'choosing'}<span class="muted">Follows the cursor in the game</span>{/if}
			</p>
			<ul class="known">
				{#each open.moves ?? [] as m, i (i)}
					{@const cur = sel === m}
					<li class:on={cur}>
						<p class="row">
							<span class="name pixel">{m.name}</span>
							<span class="end">{@render type(m)}<span class="cat muted">{cap(m.category)}</span></span>
						</p>
						{@render stats(m)}
						{#if cur}
							{#if m.description}<p class="desc more">{m.description}</p>{/if}
							{#if compare(nu, m)}<p class="delta" class:worse={compare(nu, m).startsWith('▼') || compare(nu, m).includes('no damage')}>{compare(nu, m)}</p>{/if}
						{/if}
					</li>
				{/each}
			</ul>
		{/if}
	</aside>
{:else if learned?.move}
	{@const m = learned.move}
	<aside class="learning learned" class:docked aria-live="polite" aria-label="Move learned" style:--t={TYPE_COLORS[m.type] ?? 'var(--border)'}>
		<p class="row">
			<span class="muted">{learned.mon} learned</span>
			<span class="name pixel">{m.name}</span>
			<span class="end">{@render type(m)}<button type="button" class="x" aria-label="Dismiss" onclick={() => (learned = null)}>×</button></span>
		</p>
		<p class="row muted"><span>{cap(m.category)}</span>{@render stats(m)}</p>
		{#if m.description}<p class="desc">{m.description}</p>{/if}
	</aside>
{/if}

<style>
	/* Docked: in the Link cable card's place (it hides while this shows), as tall as it needs. */
	.learning.docked {
		box-shadow: none;
	}
	@media not ((max-width: 760px) or ((orientation: landscape) and (max-height: 520px))) {
		:global(.slot:has(> .learning.docked) > :not(.learning)) {
			display: none;
		}
	}
	/* Not docked: phones only (below), over the Game Boy screen (place in its positioned slot). */
	.learning:not(.docked) {
		display: none;
		position: absolute;
		inset: 0 0 auto;
		max-height: 100%;
		overflow-y: auto;
		z-index: 6;
		border-radius: 10px;
	}
	.learning {
		box-sizing: border-box;
		padding: 14px 16px;
		display: flex;
		flex-direction: column;
		gap: 10px;
		background: var(--panel);
		color: var(--text);
		border: 1px solid var(--border-strong);
		border-radius: 14px;
		box-shadow: 0 12px 32px rgb(0 0 0 / 0.35);
		font-size: 13px;
	}
	.learning.hidden {
		gap: 0;
	}
	p {
		margin: 0;
	}
	.muted {
		color: var(--muted);
	}
	.pixel {
		font-family: var(--pixel-font);
	}
	header {
		display: flex;
		align-items: center;
		gap: 10px;
	}
	.mon {
		width: 40px;
		height: 40px;
		image-rendering: pixelated;
		background: var(--sunk);
		border-radius: 8px;
	}
	.who {
		display: flex;
		flex-direction: column;
		min-width: 0;
	}
	.who b {
		font-size: 16px;
	}
	.hide,
	.x {
		margin-left: auto;
		background: none;
		border: 1px solid var(--border);
		color: var(--muted);
		border-radius: 8px;
		padding: 6px 10px;
		cursor: pointer;
		font: inherit;
		min-height: 32px;
	}
	.x {
		border: 0;
		font-size: 18px;
		padding: 0 6px;
	}
	.hide:focus-visible,
	.x:focus-visible {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	.row {
		display: flex;
		align-items: center;
		gap: 8px;
		flex-wrap: wrap;
	}
	.end {
		margin-left: auto;
		display: flex;
		align-items: center;
		gap: 8px;
	}
	.new {
		border: 2px solid var(--t);
		background: color-mix(in srgb, var(--t) 12%, var(--panel));
		border-radius: 12px;
		padding: 12px 14px;
		display: flex;
		flex-direction: column;
		gap: 8px;
	}
	.new .name {
		font-size: 15px;
	}
	.tag {
		font-size: 11px;
		font-weight: 700;
		letter-spacing: 1px;
		text-transform: uppercase;
		color: var(--accent-text);
	}
	.type {
		font-size: 11px;
		font-weight: 600;
		padding: 2px 8px;
		border-radius: 999px;
		background: var(--t);
		color: #1d1f1c;
	}
	.cat {
		font-size: 12px;
	}
	.stats {
		display: flex;
		gap: 12px;
		margin-left: auto;
		color: var(--muted);
	}
	.stats b {
		color: var(--text);
	}
	.stats.big {
		margin-left: 0;
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		gap: 8px;
	}
	.stats.big > span {
		background: var(--sunk);
		border-radius: 8px;
		padding: 6px 10px;
		display: flex;
		flex-direction: column;
	}
	.stats.big b {
		font-size: 18px;
	}
	.desc {
		color: var(--text);
	}
	.sub {
		display: flex;
		justify-content: space-between;
		align-items: baseline;
		gap: 8px;
		flex-wrap: wrap;
	}
	.known {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.known li {
		border: 1px solid var(--border);
		background: var(--sunk);
		border-radius: 10px;
		padding: 8px 12px;
	}
	.known li.on {
		border-color: var(--accent);
		background: var(--accent-tint);
	}
	.known .name {
		font-size: 11px;
	}
	.known li {
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.known .stats {
		margin-left: 0;
	}
	.more {
		margin-top: 2px;
		padding-top: 8px;
		border-top: 1px solid var(--border);
	}
	.delta {
		font-weight: 600;
		color: var(--grass);
	}
	.delta.worse {
		color: var(--danger);
	}
	.learned {
		border-color: var(--t);
		gap: 6px;
	}
	.learned .name {
		font-size: 13px;
	}
	/* Phones: floating across the top of the screen, under the header; Hide folds it to its first line. */
	.compact header .who {
		font-size: 12px;
		line-height: 1.3;
	}
	.compact .mon {
		width: 28px;
		height: 28px;
	}
	.compact .new {
		padding: 8px 10px;
		gap: 4px;
	}
	.compact .stats {
		margin-left: 0;
	}
	.grid {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(2, minmax(0, 1fr));
		gap: 6px;
	}
	.grid li {
		display: flex;
		flex-direction: column;
		gap: 4px;
		padding: 6px 8px;
		border: 1px solid var(--border);
		background: var(--sunk);
		border-radius: 8px;
		font-size: 11px;
		min-width: 0;
	}
	.grid li.on {
		border-color: var(--accent);
		background: var(--accent-tint);
	}
	.grid .name {
		font-size: 9px;
		overflow-wrap: anywhere;
	}
	.picked {
		display: flex;
		flex-direction: column;
		gap: 2px;
	}
	@media (max-width: 760px), (orientation: landscape) and (max-height: 520px) {
		.learning.docked {
			display: none;
		}
		.learning:not(.docked) {
			display: flex;
		}
		.learning {
			padding: 8px 10px;
			gap: 6px;
			font-size: 12px;
		}
	}
</style>
