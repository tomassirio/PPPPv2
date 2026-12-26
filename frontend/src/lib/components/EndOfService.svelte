<!-- The end of service notice (lib/eol.svelte.ts): opens once per player per browser on /play, before the daily reward
     (which it hands over to when closed) and the weekly report. Worded for before and after the end. Pictures are the
     player's own cartridge's (Ho-Oh over the date; one Pokémon per line; Unown and Smeargle are out: their white insides reach the edge, so the server's cut-out makes holes in them). -->
<script lang="ts">
	import { config } from '#lib/config.svelte.ts';
	import { session } from '#lib/session.svelte.ts';
	import { maybeShow } from '#lib/daily.svelte.ts';
	import { EOL_AT, eol, maybeShowCountdown, maybeShowEol, maybeShowGlitch, maybeShowStirs } from '#lib/eol.svelte.ts';
	// The Konami prima donna. The server draws only normal colours, so this one is Crystal's shiny palette baked in.
	import shinyJigglypuff from '#lib/assets/shiny-jigglypuff.png';

	let dialog = $state<HTMLDialogElement>();
	const me = $derived(session.me?.id);
	const ended = Date.now() >= EOL_AT;
	const days = Math.ceil((EOL_AT - Date.now()) / 86_400_000);
	const fmt = (timeZone?: string) =>
		new Date(EOL_AT).toLocaleString('en-GB', { timeZone, weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
	const argentina = fmt('America/Argentina/Buenos_Aires');
	const local = fmt();
	const icon = (n: number) => `/api/v1/game/icons/${n}.png`;

	const P = config.brand.player;
	const lines = $derived([
		{
			src: icon(25),
			head: 'Your Game Boy stays on',
			text: `You can keep playing for as long as you like${ended ? '' : ' after the season ends'}: your save, trades and link battles all keep working.`
		},
		{
			src: shinyJigglypuff,
			head: ended ? 'The final snapshot was taken' : 'A final snapshot at the end',
			text: `At that moment ${ended ? 'we saved' : 'we save'} every ${P}'s progress. Points, rank and achievements earned afterwards don't count toward the final standings.`
		},
		{
			src: icon(251),
			head: 'Your run carries into PPPPv3',
			text: 'Rewards in the next game are based on where you stood in that snapshot.'
		},
		{
			src: icon(137),
			head: 'The End of Life Report',
			text: `Everyone who played gets the story of the whole run: the final standings, the Hall of Fame and a card for every ${P}.`
		}
	]);

	$effect(() => {
		if (!me) return;
		maybeShowEol(me);
		if (!eol.open && !maybeShowStirs(me) && !maybeShowGlitch(me)) maybeShowCountdown(me); // seen before: the next one at once
	});
	$effect(() => {
		if (eol.open && !dialog?.open) {
			dialog?.showModal();
			dialog?.focus();
		}
		if (!eol.open && dialog?.open) dialog.close();
	});

	function closed() {
		eol.open = false;
		if (me && !maybeShowStirs(me) && !maybeShowGlitch(me) && !maybeShowCountdown(me)) maybeShow(me); // the last patch's notices, today's countdown, the daily reward
	}
</script>

<dialog bind:this={dialog} tabindex="-1" aria-labelledby="eol-h" aria-describedby="eol-when" onclose={closed}>
	<header>
		<img class="hooh" src={icon(250)} alt="" />
		<div>
			<h2 id="eol-h" class="pixel">{ended ? 'The season is over' : 'The season is ending'}</h2>
			<p id="eol-when">
				<b>{argentina}</b> Argentina{#if !ended && days > 0}{' '}<span class="soon">{days === 1 ? 'tomorrow' : `in ${days} days`}</span>{/if}
			</p>
			{#if local !== argentina}<p class="muted">{local} your time</p>{/if}
		</div>
	</header>
	<p class="intro">{ended ? `Thanks for playing ${config.brand.name}! Here's what happened at the end.` : `Thanks for playing ${config.brand.name}! Here's what happens next.`}</p>
	<ul>
		{#each lines as l (l.head)}
			<li>
				<img src={l.src} alt="" />
				<span><b>{l.head}</b>{l.text}</span>
			</li>
		{/each}
	</ul>
	<button type="button" class="ok pixel" onclick={() => dialog?.close()}>OK</button>
</dialog>

<style>
	dialog {
		position: fixed;
		inset: 0;
		margin: auto;
		width: min(480px, calc(100vw - 32px));
		max-height: calc(100dvh - 48px);
		padding: 0;
		border: 3px double var(--r-legendary);
		border-radius: 14px;
		background: var(--panel);
		color: var(--text);
		box-shadow: 0 16px 48px rgb(0 0 0 / 0.35);
		overflow: hidden auto;
	}
	dialog:focus {
		outline: none;
	}
	dialog:not([open]) {
		display: none;
	}
	dialog::backdrop {
		background: rgb(8 11 13 / 0.6);
	}
	img {
		image-rendering: pixelated;
	}
	.pixel {
		font-family: var(--pixel-font);
	}
	header {
		display: flex;
		align-items: center;
		gap: 14px;
		padding: 18px 20px 16px;
		background: linear-gradient(160deg, color-mix(in srgb, #e8603a 22%, transparent), color-mix(in srgb, var(--r-legendary) 8%, transparent));
		border-bottom: 1px solid color-mix(in srgb, var(--text) 12%, transparent);
	}
	.hooh {
		width: 84px;
		height: 84px;
		flex: none;
	}
	h2 {
		margin: 0 0 6px;
		font-size: 18px;
		color: var(--accent-text);
	}
	p {
		margin: 0;
		font-size: 14px;
	}
	.muted {
		color: var(--muted);
		font-size: 12px;
		margin-top: 2px;
	}
	.soon {
		padding: 1px 7px;
		border-radius: 999px;
		background: color-mix(in srgb, var(--accent) 20%, transparent);
		color: var(--accent-text);
		font-size: 12px;
		font-weight: 700;
		white-space: nowrap;
	}
	.intro {
		padding: 14px 20px 0;
	}
	ul {
		list-style: none;
		margin: 0;
		padding: 6px 14px 8px;
	}
	li {
		display: flex;
		align-items: center;
		gap: 12px;
		padding: 6px;
		font-size: 13.5px;
		line-height: 1.4;
		color: var(--muted);
	}
	li img {
		width: 48px;
		height: 48px;
		flex: none;
	}
	li b {
		display: block;
		margin-bottom: 1px;
		color: var(--text);
		font-size: 14.5px;
	}
	.ok {
		display: block;
		margin: 4px 20px 18px auto;
		padding: 10px 22px;
		border: none;
		border-radius: 10px;
		background: var(--accent);
		color: var(--on-accent, #1a1400);
		font-size: 14px;
		cursor: pointer;
	}
	.ok:focus-visible {
		outline: 2px solid var(--accent-text);
		outline-offset: 2px;
	}
</style>
