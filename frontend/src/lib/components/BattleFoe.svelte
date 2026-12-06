<!-- The Pokémon the player is fighting (battle.svelte.ts, BATTLE_FOE): name, level, tier, types, item, HP, the six
     stats with each DV as a bar, how good the DVs are, Hidden Power, its moves. mode: "docked" in the Link cable card's
     slot on desktop and tablets (that card hides meanwhile); "chip" under the screen on phones (the name; a tap opens
     the window); "window" over the Game Boy screen on phones, Minimize folds it back to the chip. Text only. -->
<script lang="ts">
	import { session } from '#lib/session.svelte.ts';
	import { TYPE_COLORS } from '#lib/play.ts';
	import { battle, watchFoe } from '#lib/battle.svelte.ts';

	let { mode }: { mode: 'docked' | 'chip' | 'window' } = $props();
	$effect(() => watchFoe(session.me?.id));

	const foe = $derived(battle.foe);
	const STATS = ['HP', 'Attack', 'Defense', 'Speed', 'Sp. Atk', 'Sp. Def'];
	const DV_OF = [0, 1, 2, 3, 4, 4]; // Sp. Atk and Sp. Def share the Special DV
	const cap = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);
	const hpColor = (f: { hp: number; maxHp: number }) => (f.hp * 2 > f.maxHp ? 'var(--hp-ok)' : f.hp * 5 > f.maxHp ? 'var(--hp-mid)' : 'var(--hp-low)');
</script>

{#snippet type(t: string)}
	<span class="type" style:--t={TYPE_COLORS[t] ?? 'var(--border)'}>{cap(t)}</span>
{/snippet}

{#if foe && mode === 'chip'}
	<button type="button" class="foe-chip" aria-expanded={battle.open} aria-label="{foe.name} Lv {foe.level}: stats and DVs" title="{foe.name} Lv {foe.level}" onclick={() => (battle.open = !battle.open)}>
		<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"
			><circle cx="11" cy="11" r="7" /><path d="M20 20l-4-4" /></svg
		>
		<span class="label">{foe.name}</span>
	</button>
{:else if foe && (mode === 'docked' || battle.open)}
	<aside class="foe" class:takeover={mode === 'docked'} class:docked={mode === 'docked'} class:window={mode === 'window'} aria-label="The Pokémon you are fighting">
		<header>
			<img class="mon" src="/api/v1/game/icons/{foe.species}.png" alt="" />
			<div class="who">
				<span class="muted">{foe.wild ? 'Wild' : "Trainer's"}{foe.item ? ` · holds ${foe.item}` : ''}</span>
				<b>{foe.name} <span class="lv">Lv {foe.level}</span>{#if foe.shiny}<span class="shiny" title="Shiny"> ✦</span>{/if}</b>
				<span class="types">{#each foe.types as t (t)}{@render type(t)}{/each}{#if foe.tier}<span class="tier">Tier {foe.tier}</span>{/if}</span>
			</div>
			{#if mode === 'window'}<button type="button" class="min" onclick={() => (battle.open = false)}>Minimize</button>{/if}
		</header>
		<div class="hp">
			<span class="bar"><span style:width="{foe.maxHp ? (foe.hp * 100) / foe.maxHp : 0}%" style:background={hpColor(foe)}></span></span>
			<span class="muted">{foe.hp}/{foe.maxHp}{foe.status ? ` · ${foe.status}` : ''}</span>
		</div>
		<table>
			<caption class="sr-only">Stats and DVs</caption>
			<thead><tr><th scope="col">Stat</th><th scope="col">Value</th><th scope="col">DV</th></tr></thead>
			<tbody>
				{#each STATS as s, i (s)}
					{@const dv = foe.dvs[DV_OF[i]]}
					<tr>
						<th scope="row">{s}</th>
						<td class="num">{foe.stats[i]}</td>
						<td class="dv"><span class="dvbar" aria-hidden="true"><span style:width="{(dv * 100) / 15}%" class:max={dv === 15}></span></span><b>{dv}</b></td>
					</tr>
				{/each}
			</tbody>
		</table>
		<p class="facts">
			<span>DVs <b>{foe.dvTotal}/75</b> <span class="stars" aria-label="{foe.stars} of 3 stars">{'★'.repeat(foe.stars)}{'☆'.repeat(3 - foe.stars)}</span></span>
			<span>Hidden Power {@render type(foe.hiddenPower.type)} <b>{foe.hiddenPower.power}</b></span>
		</p>
		{#if foe.moves.length}
			<ul class="moves">
				{#each foe.moves as m, i (i)}
					<li title={m.description ?? ''}>
						<span class="name pixel">{m.name}</span>
						{@render type(m.type)}
						<span class="muted">{m.power ?? '—'} pow · {m.accuracy}% · PP {m.pp}/{m.maxPp}</span>
					</li>
				{/each}
			</ul>
		{/if}
	</aside>
{/if}

<style>
	p {
		margin: 0;
	}
	.muted {
		color: var(--muted);
	}
	.pixel {
		font-family: var(--pixel-font);
	}
	.foe {
		display: flex;
		flex-direction: column;
		gap: 10px;
		padding: 14px 16px;
		background: var(--panel);
		color: var(--text);
		border: 1px solid var(--border-strong);
		border-radius: 14px;
		font-size: 13px;
		box-sizing: border-box;
	}
	header {
		display: flex;
		align-items: center;
		gap: 10px;
	}
	.mon {
		width: 48px;
		height: 48px;
		image-rendering: pixelated;
		background: var(--sunk);
		border-radius: 8px;
	}
	.who {
		display: flex;
		flex-direction: column;
		gap: 2px;
		min-width: 0;
	}
	.who b {
		font-size: 16px;
	}
	.lv {
		font-weight: 500;
		color: var(--muted);
	}
	.shiny {
		color: var(--accent-text);
	}
	.types {
		display: flex;
		gap: 6px;
		align-items: center;
	}
	.type {
		font-size: 11px;
		font-weight: 600;
		padding: 1px 8px;
		border-radius: 999px;
		background: var(--t);
		color: #1d1f1c;
	}
	.tier {
		font-size: 11px;
		color: var(--muted);
	}
	.min,
	.foe-chip {
		font: inherit;
		cursor: pointer;
		color: var(--text);
		background: var(--sunk);
		border: 1px solid var(--border-strong);
		border-radius: 999px;
	}
	.min {
		margin-left: auto;
		padding: 6px 12px;
		min-height: 36px;
	}
	.min:focus-visible,
	.foe-chip:focus-visible {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	.hp {
		display: flex;
		align-items: center;
		gap: 10px;
	}
	.bar,
	.dvbar {
		flex: 1;
		height: 6px;
		border-radius: 3px;
		background: var(--sunk);
		overflow: hidden;
	}
	.bar > span,
	.dvbar > span {
		display: block;
		height: 100%;
	}
	.dvbar > span {
		background: var(--link);
	}
	.dvbar > span.max {
		background: var(--accent);
	}
	table {
		border-collapse: collapse;
		width: 100%;
	}
	thead {
		display: none;
	}
	th,
	td {
		padding: 3px 0;
		text-align: left;
		font-weight: 400;
	}
	tbody th {
		color: var(--muted);
		width: 30%;
	}
	.num {
		font-weight: 700;
		width: 18%;
	}
	.dv {
		display: flex;
		align-items: center;
		gap: 8px;
	}
	.dv b {
		width: 2ch;
		text-align: right;
	}
	.facts {
		display: flex;
		justify-content: space-between;
		flex-wrap: wrap;
		gap: 6px 12px;
		align-items: center;
	}
	.stars {
		color: var(--accent-text);
	}
	.moves {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(2, minmax(0, 1fr));
		gap: 6px;
	}
	.moves li {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 4px 6px;
		padding: 6px 8px;
		background: var(--sunk);
		border: 1px solid var(--border);
		border-radius: 8px;
		font-size: 11px;
		min-width: 0;
	}
	.moves .name {
		font-size: 9px;
		width: 100%;
		overflow-wrap: anywhere;
	}
	.foe-chip {
		display: inline-flex;
		align-items: center;
		gap: 4px;
		height: 24px;
		max-width: 96px;
		padding: 0 8px;
		font-size: 11px;
		font-weight: 600;
		white-space: nowrap;
		border-color: var(--danger);
		flex: 0 1 auto;
		min-width: 0;
	}
	.foe-chip svg {
		flex: none;
	}
	.foe-chip .label {
		overflow: hidden;
		text-overflow: ellipsis;
	}
	/* Window: a card in the middle of the screen, no scrim (the controller stays usable); mount it outside the page. */
	.window {
		position: fixed;
		top: 50%;
		left: 50%;
		translate: -50% -50%;
		width: min(420px, calc(100vw - 24px));
		max-height: calc(100dvh - 96px);
		overflow-y: auto;
		z-index: 35;
		box-shadow: 0 16px 48px rgb(0 0 0 / 0.45);
		padding: 10px 12px;
		gap: 8px;
		font-size: 12px;
	}
	.window .mon {
		width: 36px;
		height: 36px;
	}
	/* Each mode where it belongs: docked on desktop/tablets, chip and window on phones. */
	.docked {
		box-shadow: none;
	}
	.foe-chip,
	.window {
		display: none;
	}
	@media (max-width: 760px), (orientation: landscape) and (max-height: 520px) {
		.docked {
			display: none;
		}
		.foe-chip {
			display: inline-flex;
		}
		.window {
			display: flex;
		}
	}
</style>
