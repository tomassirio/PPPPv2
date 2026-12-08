<!-- One party member's stats sheet (profile party card click): the six stats as the game computed them, with each
     one's DV (0-15, fixed at birth) and Stat Exp (0-65535, earned battling: Gen 2's EVs); Sp. Atk and Sp. Def share
     the Special DV and Stat Exp. Friendship with its icon, Pokérus, shiny, and the species tier beside this one's
     quality stars (PartyMon.Detail: DVs 60 + Stat Exp 40 of 100). Above them the Pokédex card's facts and entry beside the
     picture (the viewer's own Pokédex, as the hover). Hidden Power only on the viewer's own Pokémon. One view, no tabs. -->
<script lang="ts">
	import { friendIcon, friendship, starText, TIER_NAMES, TYPE_COLORS, type ProfileMon } from '#lib/play.ts';
	import { feet, kilos, loadDex, metres, type DexEntry } from '#lib/dexhover.svelte.ts';

	let { mon = $bindable(null) }: { mon?: ProfileMon | null } = $props();
	let dialog = $state<HTMLDialogElement>();

	let entry = $state<DexEntry | null>(null);

	$effect(() => {
		if (mon && !dialog?.open) dialog?.showModal();
		if (!mon && dialog?.open) dialog.close();
	});
	// The species' Pokédex entry, as far as the viewer's own Pokédex knows it (as the hover's card).
	$effect(() => {
		const n = mon?.species;
		entry = null;
		if (n) loadDex(n).then((e) => mon?.species === n && (entry = e));
	});

	const ROWS = [
		{ name: 'HP', at: 0 },
		{ name: 'Attack', at: 1 },
		{ name: 'Defense', at: 2 },
		{ name: 'Speed', at: 3 },
		{ name: 'Sp. Atk', at: 4 },
		{ name: 'Sp. Def', at: 4 }
	];
	const d = $derived(mon?.detail ?? null);
	const dex = $derived(entry?.state ?? 'unseen');
	const top = $derived(d ? Math.max(1, ...d.stats) : 1);
</script>

<!-- A click on the backdrop lands on the dialog itself (its content is all in .sheet): close. -->
<!-- svelte-ignore a11y_click_events_have_key_events (Esc closes a modal dialog by itself) -->
<!-- svelte-ignore a11y_no_noninteractive_element_interactions -->
<dialog
	class={mon?.tier ? `tier-card tier-${mon.tier}` : null}
	bind:this={dialog} onclose={() => (mon = null)} onclick={(e) => e.target === dialog && dialog?.close()} aria-labelledby="mon-detail-h">
	{#if mon && d}
		<!-- The Pokédex card's look: a band in the tier's colours (Pokédex red below C), "No.250 Ho-Oh", the tier badge. -->
		<header class="band">
			<span class="no pixel">No.{String(mon.species).padStart(3, '0')}</span>
			<h2 id="mon-detail-h">
				{mon.nickname || mon.name}
				{#if mon.shiny}<span class="shiny" title="Shiny" aria-label="Shiny">✦</span>{/if}
				{#if d.pokerus === 'infected'}<span class="pkrs" title="Has Pokérus: Stat Exp doubles while it lasts">PKRS</span>{/if}
				{#if d.pokerus === 'cured'}<span class="cured" title="Had Pokérus: still earns double Stat Exp" aria-label="Pokérus cured">☺</span>{/if}
			</h2>
			{#if mon.tier}<span class="tier-tag tier-{mon.tier}" title="{TIER_NAMES[mon.tier]} tier · this one {d.quality}/100"
					>{mon.tier}<span class="tstars">{starText(d.stars)}</span></span
				>{/if}
			<button type="button" class="x" aria-label="Close" onclick={() => dialog?.close()}>×</button>
		</header>
		<div class="sheet">
		<!-- The Pokédex card's facts beside the picture, as far as the viewer's own Pokédex knows them. -->
		<div class="top">
			<div class="pic"><img src="/api/v1/game/icons/{mon.species}.png" alt="" /></div>
			<dl class="facts">
				<dt>Level</dt>
				<dd>{mon.level}{mon.nickname && mon.nickname !== mon.name ? ` · ${mon.name}` : ''}</dd>
				<dt>Category</dt>
				<dd>{dex === 'unseen' ? '???' : entry?.category ? `${entry.category} Pokémon` : '…'}</dd>
				<dt>Type</dt>
				<dd class="types">
					{#if dex !== 'unseen' && entry?.types}
						{#each entry.types as t (t)}<span class="type" style:--t={TYPE_COLORS[t] ?? 'var(--border)'}>{t}</span>{/each}
					{:else}???{/if}
				</dd>
				<dt>Height</dt>
				<dd>{#if dex === 'caught' && entry?.heightFeet != null}{feet(entry)} <span class="muted">· {metres(entry)} m</span>{:else}?′??″{/if}</dd>
				<dt>Weight</dt>
				<dd>{#if dex === 'caught' && entry?.weightPounds != null}{entry.weightPounds.toFixed(1)} lb <span class="muted">· {kilos(entry)} kg</span>{:else}???.? lb{/if}</dd>
				{#if d.hiddenPower}
					<dt>Hidden Power</dt>
					<dd class="types" title="Only you can see this">
						<span class="type" style:--t={TYPE_COLORS[d.hiddenPower.type] ?? 'var(--border)'}>{d.hiddenPower.type}</span>
						{d.hiddenPower.power}
					</dd>
				{/if}
			</dl>
		</div>
		<p class="entry" class:muted={dex !== 'caught'}>
			{#if dex === 'caught'}{entry?.text ?? '…'}{:else if dex === 'seen'}Catch it to read its Pokédex entry.{:else}Not in your Pokédex yet.{/if}
		</p>

		<div class="grades">
			{#if mon.tier}
				<div class="grade">
					<span class="tier-tag tier-{mon.tier}">{mon.tier}</span>
					<span><b>{TIER_NAMES[mon.tier]}</b><small class="muted">species tier</small></span>
				</div>
			{/if}
			<div class="grade">
				<span class="stars" aria-label="{d.stars} of 3 stars">{starText(d.stars)}</span>
				<span><b>{d.quality} / 100</b><small class="muted">this one: DVs and training</small></span>
			</div>
		</div>

		<table>
			<thead><tr><th scope="col">Stat</th><th scope="col" class="num">Value</th><th></th><th scope="col" class="num" title="Determinant values, 0-15">DV</th><th scope="col" class="num" title="Stat Exp, 0-65535: Gen 2's EVs">Stat Exp</th></tr></thead>
			<tbody>
				{#each ROWS as r, i (r.name)}
					<tr>
						<th scope="row">{r.name}</th>
						<td class="num">{d.stats[i]}</td>
						<td class="barcell"><span class="bar"><b style:width="{(d.stats[i] * 100) / top}%"></b></span></td>
						<td class="num" class:max={d.dvs[r.at] === 15}>{d.dvs[r.at]}</td>
						<td class="num" class:max={d.statExp[r.at] === 65535}>{d.statExp[r.at].toLocaleString()}</td>
					</tr>
				{/each}
			</tbody>
		</table>

		<div class="friend">
			<span><b>{friendIcon(d.happiness)} {friendship(d.happiness)}</b> <span class="muted">· friendship {d.happiness}/255</span></span>
		</div>
	</div>{/if}
</dialog>

<style>
	dialog {
		position: fixed;
		inset: 0;
		margin: auto;
		width: min(460px, calc(100vw - 16px));
		max-height: calc(100dvh - 32px);
		padding: 0;
		--frame-bg: var(--panel); /* the tier frame (app.css .tier-card) draws round the panel colour */
		border: 1px solid var(--border-strong);
		border-radius: 16px;
		background: var(--panel);
		color: var(--text);
		box-shadow: 0 20px 60px rgb(0 0 0 / 0.45);
		overflow: auto;
		box-sizing: border-box;
	}
	.sheet {
		padding: 18px;
	}
	dialog:not([open]) {
		display: none;
	}
	dialog::backdrop {
		background: rgb(8 11 13 / 0.6);
	}
	/* The frame: the party card's tier edge (app.css .tier-card sets --tier-edge, or --tier for E-C), thicker, as the
	   Pokédex card; Pokédex red for F. */
	dialog {
		--edge: var(--tier-edge, var(--tier, #c8281e));
		--ink: #fff;
	}
	dialog:global(.tier-card) {
		border-width: 3px !important;
	}
	dialog:global(.tier-F),
	dialog:not(:global(.tier-card)) {
		border: 3px solid #c8281e;
	}
	dialog:global(.tier-B),
	dialog:global(.tier-A),
	dialog:global(.tier-M) {
		--ink: #1d1f1c;
	}
	.band {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 8px 10px 8px 16px;
		background: var(--edge);
		color: var(--ink);
	}
	dialog:global(.tier-M) .band {
		animation: tier-turn 6s linear infinite;
	}
	dialog:global(.tier-S\+) {
		--ink: #ffe9a8;
	}
	dialog:global(.tier-S\+) .band {
		text-shadow: 0 1px 2px rgb(26 8 38 / 0.9);
		animation: tier-turn 4s linear infinite;
	}
	@media (prefers-reduced-motion: reduce) {
		dialog .band {
			animation: none !important;
		}
	}
	.no {
		font-size: 11px;
	}
	.band .tier-tag {
		position: static;
	}
	.band .shiny {
		color: inherit;
	}
	h2 {
		margin: 0;
		font-size: 16px;
		display: flex;
		align-items: center;
		gap: 6px;
		flex: 1;
		min-width: 0;
		white-space: nowrap;
	}
	.x {
		background: none;
		border: 0;
		color: inherit;
		font-size: 22px;
		line-height: 1;
		cursor: pointer;
		padding: 0 4px;
		border-radius: 6px;
	}
	.x:focus-visible {
		outline: 2px solid currentColor;
	}
	.shiny {
		color: var(--accent);
	}
	.pkrs {
		font-size: 10px;
		font-weight: 800;
		letter-spacing: 0.04em;
		padding: 1px 5px;
		border-radius: 4px;
		background: #b07ce8;
		color: #fff;
	}
	.cured {
		color: #b07ce8;
	}
	.top {
		display: grid;
		grid-template-columns: 88px 1fr;
		gap: 14px;
		align-items: center;
	}
	.pic {
		width: 88px;
		height: 88px;
		display: grid;
		place-items: center;
		border-radius: 8px;
		background: color-mix(in srgb, var(--text) 5%, transparent);
	}
	.pic img {
		width: 80px;
		height: 80px;
		image-rendering: pixelated;
	}
	.facts {
		margin: 0;
		display: grid;
		grid-template-columns: auto 1fr;
		gap: 3px 10px;
		font-size: 12px;
	}
	.facts dt {
		color: var(--muted);
	}
	.facts dd {
		margin: 0;
		font-weight: 600;
		min-width: 0;
	}
	.facts .muted {
		font-weight: 500;
	}
	.types {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 4px;
	}
	.type {
		padding: 1px 7px;
		border-radius: 999px;
		background: var(--t);
		color: #1d1f1c;
		font-size: 11px;
		font-weight: 700;
		text-transform: capitalize;
	}
	.entry {
		margin: 10px 0 14px;
		font-size: 13px;
		line-height: 1.45;
	}
	.entry.muted {
		font-style: italic;
	}
	.grades {
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 8px;
		margin: 0 0 12px;
	}
	.grade {
		display: flex;
		gap: 10px;
		align-items: center;
		padding: 10px;
		border: 1px solid var(--border);
		border-radius: 10px;
		background: var(--sunk);
	}
	.grade span:last-child {
		display: flex;
		flex-direction: column;
	}
	.grade small {
		font-size: 11px;
	}
	.grade .tier-tag {
		position: static;
	}
	.stars {
		color: var(--accent);
		font-size: 16px;
		letter-spacing: 1px;
		white-space: nowrap;
	}
	table {
		width: 100%;
		border-collapse: collapse;
		font-size: 13px;
	}
	th,
	td {
		padding: 5px 4px;
		text-align: left;
		font-weight: normal;
	}
	thead th {
		color: var(--muted);
		font-size: 11px;
		text-transform: uppercase;
		letter-spacing: 0.04em;
	}
	tbody th {
		color: var(--muted);
		white-space: nowrap;
	}
	.num {
		text-align: right;
		font-variant-numeric: tabular-nums;
		white-space: nowrap;
	}
	.max {
		color: var(--accent);
		font-weight: 700;
	}
	.barcell {
		width: 40%;
	}
	.bar {
		display: block;
		height: 6px;
		border-radius: 3px;
		background: var(--sunk);
		overflow: hidden;
	}
	.bar b {
		display: block;
		height: 100%;
		background: var(--accent);
	}
	.muted {
		color: var(--muted);
	}
	.friend {
		margin-top: 14px;
		display: flex;
		align-items: center;
		gap: 10px;
		font-size: 13px;
	}
</style>
