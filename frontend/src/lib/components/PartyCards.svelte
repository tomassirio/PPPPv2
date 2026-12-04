<!-- A party as cards (the profile's Overview, the admin player page): each member's tier and stars, sprite, name,
     item, types, friendship, HP, stats with "More ›" (MonDetail, its whole sheet), moves with their cards on hover or
     focus; free slots stay as dashed places. hpPercents: the scoreboard's HP for members stored without max HP.
     fill: the six slots share the height the parent gives. data-squeeze marks what a parent's fitDrops may compact. Columns follow its own width (3, 2, then 1). -->
<script lang="ts">
	import DexCard from '#lib/components/DexCard.svelte';
	import MonDetail from '#lib/components/MonDetail.svelte';
	import { DexHover } from '#lib/dexhover.svelte.ts';
	import { hpColor, TYPE_COLORS, TIER_NAMES, friendship, friendIcon, starText, type ProfileMon } from '#lib/play.ts';

	let { party, hpPercents, fill = false }: { party: ProfileMon[]; hpPercents?: (number | null | undefined)[]; fill?: boolean } = $props();

	const dexHover = new DexHover(); // hovering a party member: its Pokédex card, as far as the viewer's Pokédex knows it
	let sheet = $state<ProfileMon | null>(null); // the party member whose stats sheet is open
	const monNote = (m: { level: number; status: string | null; shiny: boolean }) =>
		[`Lv ${m.level}`, m.status, m.shiny && 'shiny'].filter(Boolean).join(' · ');
</script>

<div class="cards" class:fill data-squeeze="2">
<ul class="mons" data-squeeze="1">
	{#each party as m, i (i)}
		{@const pct = m.maxHp ? Math.round(((m.hp ?? 0) * 100) / m.maxHp) : (hpPercents?.[i] ?? null)}
		<li
			class="mcard {m.tier ? `tier-card tier-${m.tier}` : ''}"
			onpointerenter={m.egg ? undefined : (e) => e.pointerType === 'mouse' && dexHover.show(m.species, e.currentTarget, { side: 'above', note: monNote(m) })}
			onpointerleave={() => dexHover.hide()}
		>
			{#if m.tier}<span class="tier-tag tier-{m.tier}" title="{TIER_NAMES[m.tier]} tier{m.detail ? ` · this one ${m.detail.quality}/100` : ''}"
					>{m.tier}{#if m.detail}<span class="tstars">{starText(m.detail.stars)}</span>{/if}</span
				>{/if}
			{#if m.detail}<button type="button" class="msheet" aria-label="Stats of {m.nickname || m.name}" onclick={() => (sheet = m)}></button>{/if}
			<div class="row">
				<span class="mon" class:fnt={m.status === 'FNT'}>
					{#if m.egg}<span class="egg"></span>{:else}<img src="/api/v1/game/icons/{m.species}.png" alt="" onerror={(e) => ((e.currentTarget as HTMLImageElement).style.visibility = 'hidden')} />{/if}
				</span>
				<div class="grow">
					{#if m.egg}
						<b>Egg</b>
						<div class="muted xs">It's making sounds inside</div>
					{:else}
						<div class="between">
							<b class="mname"
								>{m.nickname || m.name}{#if m.shiny}<span class="shiny" title="Shiny">✦</span>{/if}{#if m.detail?.pokerus === 'infected'}<span class="pkrs" title="Pokérus">PKRS</span>{:else if m.detail?.pokerus === 'cured'}<span class="cured" title="Pokérus cured">☺</span>{/if}</b
							><span class="xs">Lv {m.level}</span>
						</div>
						<div class="muted xs ell">{m.nickname && m.nickname !== m.name ? `${m.name} · ` : ''}{m.item ?? 'No item'}</div>
						{#if m.types.length || m.detail}
							<div class="types">
								{#each m.types as t (t)}<span class="type" style:--t={TYPE_COLORS[t.toLowerCase()] ?? 'var(--border)'}>{t}</span>{/each}
								{#if m.detail}<span class="friend" title="Friendship: {friendship(m.detail.happiness)}">{friendIcon(m.detail.happiness)} {m.detail.happiness}/255</span>{/if}
							</div>
						{/if}
					{/if}
				</div>
			</div>
			{#if !m.egg}
				<div class="col tight">
					<div class="between xs">
						<span class="muted">HP</span>
						<span class="row tight"
							>{#if m.status}<span class="st st-{m.status}">{m.status}</span>{/if}{#if m.maxHp}<span class="num">{m.hp} / {m.maxHp}</span>{:else if pct != null}<span
									class="num">{pct}%</span
								>{/if}</span
						>
					</div>
					{#if pct != null}<span class="bar"><b style:width="{pct}%" style:background={hpColor(pct)}></b></span>{/if}
				</div>
				{#if m.detail}
					<dl class="mstats" aria-label="Stats">
						{#each ['Atk', 'Def', 'Spd', 'SpA', 'SpD'] as l, k (l)}<div><dt>{l}</dt><dd>{m.detail.stats[k + 1]}</dd></div>{/each}
						<div class="more" aria-hidden="true"><dt>More</dt><dd>›</dd></div>
					</dl>
				{/if}
				{#if m.moves.length}
					<ul class="moves" aria-label="Moves" onpointerenter={() => dexHover.hide()}>
						{#each m.moves as mv, k (k)}
							{@const t = m.moveTypes?.[k]}
							{@const info = m.detail?.moves?.[k]}
							<!-- svelte-ignore a11y_no_noninteractive_tabindex (focus shows the move's card to keyboard users) -->
							<li class:typed={!!t} style:--t={t ? (TYPE_COLORS[t] ?? null) : null} title={info ? undefined : t ? `${mv} · ${t}` : mv} tabindex={info ? 0 : undefined}>
								<span class="mvname">{mv}</span>
								{#if info}
									<span class="mvtip" role="tooltip">
										<b>{mv}</b>
										<span class="mvrow"
											>{#if t}<span class="type" style:--t={TYPE_COLORS[t] ?? 'var(--border)'}>{t}</span>{/if}<span class="cat">{info.category}</span></span
										>
										<span class="mvnums">
											<span><small>Power</small>{info.power ?? '—'}</span>
											<span><small>Accuracy</small>{info.accuracy}%</span>
											<span><small>PP</small>{info.pp}/{info.maxPp}</span>
										</span>
										{#if info.description}<span class="mvdesc">{info.description}</span>{/if}
									</span>
								{/if}
							</li>
						{/each}
					</ul>
				{/if}
			{/if}
		</li>
	{/each}
	{#each Array(Math.max(0, 6 - party.length)) as _, i (i)}
		<li class="mcard empty" aria-hidden="true"><div class="row"><span class="mon"></span><span class="muted small">Empty</span></div></li>
	{/each}
</ul>
{#if dexHover.card}<DexCard {...dexHover.card} />{/if}
<MonDetail bind:mon={sheet} />
</div>

<style>
	.cards {
		container-type: inline-size;
		min-width: 0;
	}
	.cards.fill {
		flex: 1;
		display: flex;
		flex-direction: column;
	}
	.fill .mons {
		flex: 1;
		grid-auto-rows: 1fr;
	}
	ul {
		margin: 0;
		padding: 0;
		list-style: none;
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
	.num {
		font-variant-numeric: tabular-nums;
	}
	.row {
		display: flex;
		align-items: center;
		gap: 12px;
		min-width: 0;
	}
	.tight {
		gap: 4px;
	}
	.col {
		display: flex;
		flex-direction: column;
		gap: 16px;
		min-width: 0;
	}
	.col.tight {
		gap: 6px;
	}
	.between {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
		flex-wrap: wrap;
	}
	.grow {
		flex: 1;
		min-width: 0;
	}
	.ell {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	/* Pastel type labels with dark ink: the same in both themes. */
	.type {
		font-size: 10px;
		font-weight: 700;
		letter-spacing: 0.04em;
		text-transform: uppercase;
		padding: 2px 6px;
		border-radius: 4px;
		background: var(--t);
		color: #1d1f1c;
	}
	.st {
		padding: 1px 5px;
		border-radius: 4px;
		background: var(--danger);
		color: #fff;
		font-size: 10px;
		font-weight: 700;
	}
	.st-PSN {
		background: #9b5bb5;
	}
	.st-PAR {
		background: #c99a12;
	}
	.bar {
		display: block;
		height: 6px;
		border-radius: 3px;
		background: var(--border);
		overflow: hidden;
	}
	.bar b {
		display: block;
		height: 100%;
	}
	/* Short of room (the profile's fitDrops): first the stat rows go (the sheet still has them), then half the moves. */
	.mons:global(.squeezed) .mstats {
		display: none;
	}
	.cards:global(.squeezed) .moves li:nth-child(n + 3) {
		display: none;
	}
	.mons {
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		gap: 12px;
	}
	/* Free party slots stay visible: six places, filled or not. */
	.mcard.empty {
		background: none;
		border-style: dashed;
		justify-content: center;
	}
	.mcard.empty .mon {
		border-radius: 9px;
		border: 1px dashed var(--border-strong);
		box-sizing: border-box;
	}
	.mname {
		white-space: nowrap; /* names and nicknames are 10 letters at most: shown whole */
	}
	.mname .shiny {
		margin-left: 6px;
		color: var(--accent);
	}
	.mstats {
		display: grid;
		grid-template-columns: repeat(5, 1fr) auto;
		gap: 4px;
		margin: 0;
	}
	/* The stats row ends in "More ›": the card opens its stats sheet. */
	.mstats .more {
		padding: 3px 8px;
		color: var(--accent);
		background: color-mix(in srgb, var(--accent) 14%, var(--sunk));
	}
	.mstats .more dt {
		color: inherit;
	}
	.mcard:has(.msheet:hover) .more {
		background: color-mix(in srgb, var(--accent) 26%, var(--sunk));
	}
	.mstats div {
		display: flex;
		flex-direction: column;
		align-items: center;
		padding: 3px 0;
		border-radius: 6px;
		background: var(--sunk);
	}
	.mstats dt {
		font-size: 10px;
		color: var(--muted);
	}
	.mstats dd {
		margin: 0;
		font-size: 12px;
		font-weight: 700;
		font-variant-numeric: tabular-nums;
	}
	.mname .pkrs {
		margin-left: 5px;
		font-size: 9px;
		font-weight: 800;
		padding: 1px 4px;
		border-radius: 4px;
		background: #b07ce8;
		color: #fff;
		vertical-align: 2px;
	}
	.mname .cured {
		margin-left: 6px;
		color: #b07ce8;
	}
	.friend {
		font-size: 11px;
		color: #ff5a8a;
		white-space: nowrap;
	}
	/* The whole card opens its stats sheet; moves and the rest stay readable under it. */
	.msheet {
		position: absolute;
		inset: 0;
		height: auto; /* not a page's generic button size (admin.css) */
		padding: 0;
		z-index: 0;
		background: none;
		border: 0;
		border-radius: inherit;
		cursor: pointer;
	}
	.msheet:hover {
		background: color-mix(in srgb, var(--text) 4%, transparent);
	}
	.msheet:focus-visible {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	.mcard {
		--frame-bg: var(--sunk);
		border: 1px solid var(--border);
		border-radius: 10px;
		padding: 12px;
		display: flex;
		flex-direction: column;
		gap: 10px;
		background: var(--sunk);
		min-width: 0;
	}
	.mon {
		position: relative;
		flex: none;
		display: grid; /* the sprite centred in its slot */
		place-items: center;
		width: 44px;
		height: 44px;
	}
	.mon img {
		display: block;
		width: 100%;
		height: 100%;
		image-rendering: pixelated;
	}
	.mon.fnt img {
		filter: grayscale(1);
		opacity: 0.45;
	}
	.egg {
		position: absolute;
		inset: 18% 24%;
		border-radius: 50% 50% 46% 46% / 60% 60% 40% 40%;
		background: #f4f1e8;
		box-shadow: inset 0 0 0 1px rgb(0 0 0 / 0.25);
	}
	.types {
		display: flex;
		gap: 4px;
		flex-wrap: wrap;
		margin-top: 5px;
	}
	.moves {
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 4px;
	}
	.moves {
		position: relative;
		z-index: 1; /* over the card's stats-sheet button, so moves can be hovered */
	}
	.moves li {
		position: relative;
		font-size: 12px;
		padding: 3px 7px;
		border-radius: 5px;
		border: 1px solid var(--border);
		background: var(--panel);
		min-width: 0;
	}
	.mvname {
		display: block;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.moves li:focus-visible {
		outline: 2px solid var(--accent);
		outline-offset: 1px;
	}
	/* A move's card over it on hover or focus: type, category, power, accuracy, PP, the game's description. */
	.mvtip {
		display: none;
		position: absolute;
		bottom: calc(100% + 6px);
		left: 50%;
		transform: translateX(-50%);
		z-index: 5;
		width: 220px;
		padding: 10px;
		border-radius: 10px;
		border: 1px solid color-mix(in srgb, var(--t, var(--border)) 60%, var(--border));
		background: var(--panel);
		box-shadow: 0 10px 30px rgb(0 0 0 / 0.4);
		font-weight: normal;
		white-space: normal;
		flex-direction: column;
		gap: 6px;
		pointer-events: none;
	}
	.moves li:hover .mvtip,
	.moves li:focus .mvtip {
		display: flex;
	}
	/* A clicked (focused) move keeps its card; hovering other moves opens nothing until it closes (a click elsewhere). */
	.mons:has(.moves li:focus) .moves li:not(:focus):hover .mvtip {
		display: none;
	}
	/* Each move's card opens over its own column, inside the party card's edges. */
	.moves li:nth-child(odd) .mvtip {
		left: 0;
		transform: none;
	}
	.moves li:nth-child(even) .mvtip {
		left: auto;
		right: 0;
		transform: none;
	}
	.moves li:focus {
		outline: 2px solid var(--accent);
		outline-offset: 1px;
	}
	.mvtip {
		max-width: calc(100vw - 48px);
	}
	.mvtip b {
		font-size: 13px;
	}
	.mvrow {
		display: flex;
		gap: 6px;
		align-items: center;
	}
	.mvrow .cat {
		font-size: 11px;
		color: var(--muted);
		text-transform: capitalize;
	}
	.mvnums {
		display: grid;
		grid-template-columns: repeat(3, 1fr);
		gap: 4px;
	}
	.mvnums span {
		display: flex;
		flex-direction: column;
		align-items: center;
		padding: 4px 0;
		border-radius: 6px;
		background: var(--sunk);
		font-weight: 700;
		font-variant-numeric: tabular-nums;
	}
	.mvnums small {
		font-size: 10px;
		font-weight: normal;
		color: var(--muted);
	}
	.mvdesc {
		font-size: 12px;
		color: var(--muted);
		line-height: 1.35;
	}
	/* A move in its type's colour: tinted fill, the colour as a left edge. */
	.moves li.typed {
		border-color: color-mix(in srgb, var(--t) 55%, var(--border));
		border-left: 4px solid var(--t);
		background: color-mix(in srgb, var(--t) 22%, var(--panel));
		font-weight: 600;
	}
	@container (max-width: 640px) {
		.mons {
			grid-template-columns: repeat(2, minmax(0, 1fr));
		}
	}
	@container (max-width: 380px) {
		.mons {
			grid-template-columns: minmax(0, 1fr);
		}
	}
</style>
