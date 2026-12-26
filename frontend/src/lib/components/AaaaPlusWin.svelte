<!-- A win over AAAA+ on Mt. Silver (backend AAAA_PLUS_WIN, the player's own): a full-screen celebration. Light rays
     turn behind the reward's picture, which bursts in with sparkles; the win number, the 11 rewards as balls (this
     one lit last), where it arrives, a fanfare (unless their sound is off) and a buzz. Past the 11th: AAAA+ bows.
     Closes on Claim, Escape or a click outside the card. Reduced motion: no movement. -->
<script lang="ts">
	import { on } from '#lib/events.ts';
	import { session } from '#lib/session.svelte.ts';
	import { buzz } from '#lib/buzz.svelte.ts';
	import { loadPrefs } from '#lib/audio.ts';
	import { chime } from '#lib/teaser.ts';

	type Win = { user: string; number: number; total?: number; reward?: string; dex?: number; shiny?: boolean; plusPlus?: boolean };
	let win = $state<Win | null>(null);
	let dialog = $state<HTMLDialogElement>();

	$effect(() => {
		const celebrate = (w: Win) => {
			if (w.user !== session.me?.id) return;
			win = w;
			if (loadPrefs().on) {
				// A victory fanfare on the console's square waves: up the arpeggio, then the long top note.
				chime([[392, 0.12], [523.3, 0.12], [659.3, 0.12], [784, 0.24], [659.3, 0.12], [784, 0.12], [1046.5, 0.7]], 0.07);
			}
			buzz([40, 40, 40, 40, 120, 60, 200]);
		};
		const offs = [
			on('AAAA_PLUS_WIN', (w: Win) => celebrate(w)),
			on('AAAA_PLUS_PLUS_WIN', (w: Win) => celebrate({ ...w, plusPlus: true }))
		];
		return () => offs.forEach((off) => off());
	});
	$effect(() => {
		if (win && dialog && !dialog.open) dialog.showModal();
	});

	function close() {
		dialog?.close();
		win = null;
	}
</script>

{#if win}
	<dialog bind:this={dialog} class="aaaa-win" aria-labelledby="aaaa-win-title" onclose={() => (win = null)}
		onclick={(e) => e.target === dialog && close()}>
		<div class="card" class:glitch={win.plusPlus}>
			<p class="kicker">{win.plusPlus ? 'Mt. Silver · 0x79' : 'Mt. Silver'}</p>
			<h2 id="aaaa-win-title">{win.plusPlus ? 'AAAA++ defeated!' : 'AAAA+ defeated!'}</h2>
			<p class="count">Win #{win.number}</p>
			<div class="stage" aria-hidden={!win.reward}>
				<div class="rays"></div>
				{#if win.reward && win.dex}
					<img class="reward" src="/api/v1/game/icons/{win.dex}.png" alt={win.reward} width="112" height="112" />
					{#each Array(10) as _, i (i)}<span class="spark" style="--i:{i}"></span>{/each}
				{:else}
					<img class="reward bow" class:strip={win.plusPlus} src="/api/v1/hall-of-fame/{win.plusPlus ? 'aaaa-plus-plus.png?strip' : 'aaaa-plus.png'}" alt={win.plusPlus ? 'AAAA++' : 'AAAA+'} width="112" height="112" />
				{/if}
			</div>
			{#if win.plusPlus}
				{#if win.reward}
					<p class="got"><strong>Shiny {win.reward} ✦</strong> is yours!</p>
					<p class="fine">Lv 50 · knows Tri Attack · arriving in your party or a PC box · your trainer now walks glitched, for everyone to see</p>
				{:else}
					<p class="got">0x79 broken again. <strong>AAAA++ glitches before you.</strong></p>
				{/if}
			{:else if win.reward}
				<p class="got"><strong>{win.reward}</strong> is yours!</p>
				<p class="fine">Lv 10 · arriving in a moment in your party, or in a PC box if it's full · 1 in 8192 it's shiny</p>
			{:else}
				<p class="got">Every reward is yours. <strong>AAAA+ bows to you.</strong></p>
			{/if}
			{#if win.total}
				<ol class="balls" aria-label="{Math.min(win.number, win.total)} of {win.total} rewards won">
					{#each Array(win.total) as _, i (i)}
						<li class:won={i < win.number} class:now={i === win.number - 1}></li>
					{/each}
				</ol>
			{/if}
			<button type="button" class="claim" onclick={close}>{win.reward ? 'Claim!' : 'GG'}</button>
		</div>
	</dialog>
{/if}

<style>
	.aaaa-win {
		border: none;
		padding: 0;
		background: transparent;
		max-width: min(26rem, 92vw);
		overflow: visible;
	}
	.aaaa-win::backdrop {
		background: radial-gradient(circle at 50% 40%, rgb(150 0 20 / 0.55), rgb(0 0 0 / 0.85));
		animation: fade 0.4s ease-out;
	}
	.card {
		position: relative;
		text-align: center;
		padding: 1.5rem 1.5rem 1.25rem;
		border-radius: 1rem;
		color: #fff;
		background: linear-gradient(160deg, #2a0710, #12030a 60%, #2a0710);
		border: 2px solid #ff3355;
		box-shadow: 0 0 0 4px rgb(255 51 85 / 0.2), 0 0 48px rgb(255 30 60 / 0.55);
		animation: pop 0.5s cubic-bezier(0.2, 1.6, 0.4, 1);
	}
	.card.glitch {
		background: linear-gradient(160deg, #140826, #080612 60%, #1c081a);
		border-color: #10f0e0;
		box-shadow: 0 0 0 4px rgb(16 240 224 / 0.2), 0 0 48px rgb(255 32 80 / 0.55);
	}
	.card.glitch h2 {
		color: #10f0e0;
		text-shadow: 2px 0 #ff2050, -2px 0 #10f0e0, 0 2px 0 #000;
	}
	.kicker {
		margin: 0;
		font-size: 0.75rem;
		letter-spacing: 0.2em;
		text-transform: uppercase;
		color: #ff8fa0;
	}
	h2 {
		margin: 0.25rem 0 0;
		font-family: var(--pixel-font);
		font-size: clamp(1.4rem, 6vw, 2rem);
		color: #ff2a4a;
		text-shadow: 0 0 12px rgb(255 40 70 / 0.9), 0 2px 0 #000;
	}
	.count {
		margin: 0.25rem 0 0;
		font-family: var(--pixel-font);
		color: #ffd24a;
	}
	.stage {
		position: relative;
		width: 11rem;
		height: 11rem;
		margin: 0.5rem auto;
		display: grid;
		place-items: center;
	}
	.rays {
		position: absolute;
		inset: -1.5rem;
		border-radius: 50%;
		background: repeating-conic-gradient(rgb(255 210 74 / 0.35) 0 10deg, transparent 10deg 20deg);
		mask: radial-gradient(circle, #000 30%, transparent 70%);
		animation: turn 12s linear infinite;
	}
	.reward {
		position: relative;
		width: 7rem;
		height: 7rem;
		image-rendering: pixelated;
		filter: drop-shadow(0 0 10px rgb(255 230 140 / 0.9));
		animation: burst 0.8s 0.2s cubic-bezier(0.2, 1.8, 0.4, 1) both, bob 2.4s 1s ease-in-out infinite;
	}
	/* 60 pictures side by side (backend AaaaPlusPlus.glitched), 50 ms each. */
	.strip {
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
	.bow {
		filter: drop-shadow(0 0 10px rgb(255 40 70 / 0.9));
	}
	.spark {
		position: absolute;
		width: 0.5rem;
		height: 0.5rem;
		background: #ffe680;
		clip-path: polygon(50% 0, 62% 38%, 100% 50%, 62% 62%, 50% 100%, 38% 62%, 0 50%, 38% 38%);
		transform: rotate(calc(var(--i) * 36deg)) translateY(-4.5rem);
		animation: sparkle 1.6s calc(var(--i) * 0.12s + 0.4s) ease-in-out infinite;
		opacity: 0;
	}
	.got {
		margin: 0.25rem 0 0;
		font-size: 1.15rem;
	}
	.got strong {
		color: #ffd24a;
	}
	.fine {
		margin: 0.25rem 0 0;
		font-size: 0.8rem;
		color: #ffb3bf;
	}
	.balls {
		display: flex;
		justify-content: center;
		gap: 0.3rem;
		list-style: none;
		padding: 0;
		margin: 0.9rem 0 0;
	}
	.balls li {
		width: 0.85rem;
		height: 0.85rem;
		border-radius: 50%;
		border: 2px solid #5a1a26;
		background: linear-gradient(#3a0d16 50%, #24070e 50%);
	}
	.balls li.won {
		border-color: #000;
		background: linear-gradient(#ff2a4a 45%, #000 45% 55%, #fff 55%);
	}
	.balls li.now {
		box-shadow: 0 0 8px 2px #ffd24a;
		animation: pop 0.6s 0.9s cubic-bezier(0.2, 1.8, 0.4, 1) both;
	}
	.claim {
		margin-top: 1rem;
		font: inherit;
		font-family: var(--pixel-font);
		font-size: 1rem;
		padding: 0.6rem 2rem;
		border-radius: 999px;
		border: 2px solid #000;
		color: #1a0508;
		background: linear-gradient(#ffe680, #ffb020);
		cursor: pointer;
		box-shadow: 0 4px 0 #8a4b00;
	}
	.claim:focus-visible {
		outline: 3px solid #fff;
		outline-offset: 3px;
	}
	@keyframes fade {
		from {
			opacity: 0;
		}
	}
	@keyframes pop {
		from {
			transform: scale(0.6);
			opacity: 0;
		}
	}
	@keyframes burst {
		from {
			transform: scale(0) rotate(-30deg);
		}
	}
	@keyframes bob {
		50% {
			transform: translateY(-6px);
		}
	}
	@keyframes turn {
		to {
			transform: rotate(1turn);
		}
	}
	@keyframes sparkle {
		0%,
		100% {
			opacity: 0;
			scale: 0.4;
		}
		50% {
			opacity: 1;
			scale: 1.2;
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.card,
		.reward,
		.strip,
		.rays,
		.spark,
		.balls li.now,
		.aaaa-win::backdrop {
			animation: none;
		}
		.spark {
			opacity: 0.8;
		}
	}
</style>
