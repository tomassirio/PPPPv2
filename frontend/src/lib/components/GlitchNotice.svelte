<!-- AAAA++ notice (glitch in lib/eol.svelte.ts): once per player per browser on /play, after StirsNotice and before
     today's countdown and daily reward; /play?glitch opens it any time. Glitched MissingNo.-style counterpart to
     StirsNotice: says nothing plainly on purpose, hinting at those with nothing left to take from Mt. Silver. -->
<script lang="ts">
	import { session } from '#lib/session.svelte.ts';
	import { maybeShow } from '#lib/daily.svelte.ts';
	import { glitch, maybeShowCountdown } from '#lib/eol.svelte.ts';
	import { page } from '$app/state';

	let dialog = $state<HTMLDialogElement>();
	const me = $derived(session.me?.id);
	// /play?glitch opens it again, seen or not
	if (page.url.searchParams.has('glitch')) glitch.open = true;

	$effect(() => {
		if (glitch.open && !dialog?.open) {
			dialog?.showModal();
			dialog?.focus();
		}
		if (!glitch.open && dialog?.open) dialog.close();
	});

	function closed() {
		glitch.open = false;
		if (me && !maybeShowCountdown(me)) maybeShow(me);
	}
</script>

<dialog bind:this={dialog} tabindex="-1" aria-labelledby="glitch-h" onclose={closed}>
	<div class="static" aria-hidden="true"></div>
	<div class="scanlines" aria-hidden="true"></div>
	<div class="missingno" aria-hidden="true">
		<div class="eyes"><i></i><i></i></div>
		<span class="bar b1"></span>
		<span class="bar b2"></span>
		<span class="bar b3"></span>
	</div>
	<h2 id="glitch-h" class="pixel" data-text="Something broke on Mt. Silver">Something broke on Mt. Silver</h2>
	<p class="code pixel">ERR 0x79 · PKMN♂?♀</p>
	<p>The summit is tearing at the seams.</p>
	<p>Those who have nothing left to take from him may want to climb one last time.</p>
	<button type="button" class="ok pixel" onclick={() => dialog?.close()}>…++</button>
</dialog>

<style>
	dialog {
		position: fixed;
		inset: 0;
		margin: auto;
		box-sizing: border-box;
		width: min(420px, calc(100vw - 32px));
		padding: 28px 24px 20px;
		border: 2px solid #10f0e0;
		border-radius: 14px;
		background: radial-gradient(circle at 50% 30%, #240826, #07050c 72%);
		color: #eef8ff;
		text-align: center;
		box-shadow: 0 0 0 2px rgb(255 32 80 / 0.35), 0 0 60px rgb(16 240 224 / 0.25), 0 0 40px rgb(255 32 80 / 0.3);
		overflow: hidden;
	}
	dialog:focus {
		outline: none;
	}
	dialog:not([open]) {
		display: none;
	}
	dialog::backdrop {
		background: rgb(0 0 0 / 0.85);
	}
	.pixel {
		font-family: var(--pixel-font);
	}
	.missingno {
		position: relative;
		height: 64px;
		display: flex;
		justify-content: center;
		align-items: center;
	}
	.eyes {
		position: relative;
		display: flex;
		justify-content: center;
		gap: 22px;
		align-items: center;
		animation: jitter 3.4s steps(1) infinite;
	}
	.eyes i {
		width: 14px;
		height: 6px;
		background: #ff2050;
		box-shadow: 3px 0 0 #10f0e0, -3px 0 0 #ff2050, 0 0 14px rgb(255 32 80 / 0.85);
		animation: blink 4.2s steps(1) infinite;
	}
	.bar {
		position: absolute;
		height: 4px;
		background: repeating-linear-gradient(90deg, #10f0e0 0 4px, #ff2050 4px 8px, transparent 8px 12px);
		opacity: 0.7;
		pointer-events: none;
	}
	.b1 {
		width: 72px;
		top: 12px;
		left: 22%;
		animation: tear 2.7s steps(2) infinite;
	}
	.b2 {
		width: 54px;
		bottom: 10px;
		right: 20%;
		animation: tear 3.1s 0.4s steps(2) infinite reverse;
	}
	.b3 {
		width: 38px;
		top: 32px;
		right: 16%;
		animation: tear 1.9s 0.8s steps(2) infinite;
	}
	h2 {
		position: relative;
		margin: 12px 0 6px;
		font-size: 17px;
		color: #10f0e0;
		text-shadow: 2px 0 #ff2050, -2px 0 #10f0e0, 0 0 12px rgb(16 240 224 / 0.55);
		animation: skew 4.5s steps(1) infinite;
	}
	.code {
		position: relative;
		margin: 0 0 10px;
		font-size: 11px;
		letter-spacing: 0.14em;
		color: #ff4a70;
		opacity: 0.9;
	}
	p {
		position: relative;
		margin: 6px 0;
		font-size: 14px;
		color: #cfe0ea;
	}
	.ok {
		position: relative;
		margin-top: 16px;
		padding: 8px 26px;
		border: 1px solid #10f0e0;
		border-radius: 10px;
		background: transparent;
		color: #10f0e0;
		font-size: 14px;
		text-shadow: 1px 0 #ff2050;
		box-shadow: 2px 0 0 rgb(255 32 80 / 0.5);
		cursor: pointer;
	}
	.ok:focus-visible {
		outline: 2px solid #ff2050;
		outline-offset: 2px;
	}
	.scanlines {
		position: absolute;
		inset: 0;
		background: repeating-linear-gradient(0deg, rgb(16 240 224 / 0.06) 0 2px, transparent 2px 5px);
		pointer-events: none;
	}
	.static {
		position: absolute;
		inset: 0;
		background-image:
			radial-gradient(2px 1px at 18% 28%, #10f0e099 50%, transparent),
			radial-gradient(2px 1px at 74% 22%, #ff205099 50%, transparent),
			radial-gradient(1.5px 1.5px at 42% 78%, #ffffff66 50%, transparent),
			radial-gradient(2px 1px at 84% 64%, #10f0e088 50%, transparent);
		background-size: 110px 110px;
		animation: fall 4s steps(8) infinite;
		pointer-events: none;
	}
	@keyframes fall {
		to {
			background-position: 8px 110px;
		}
	}
	@keyframes jitter {
		0%, 88%, 100% {
			transform: translate(0, 0);
		}
		90% {
			transform: translate(3px, -1px);
		}
		93% {
			transform: translate(-4px, 1px);
		}
		96% {
			transform: translate(2px, 0);
		}
	}
	@keyframes tear {
		0%, 80%, 100% {
			transform: translateX(0);
			opacity: 0.55;
		}
		85% {
			transform: translateX(10px);
			opacity: 0.95;
		}
		92% {
			transform: translateX(-8px);
			opacity: 0.3;
		}
	}
	@keyframes skew {
		0%, 92%, 100% {
			transform: skewX(0deg);
		}
		94% {
			transform: skewX(-6deg) translateX(2px);
		}
		97% {
			transform: skewX(5deg) translateX(-2px);
		}
	}
	@keyframes blink {
		95% {
			transform: scaleY(0.15);
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.eyes,
		.eyes i,
		.bar,
		h2,
		.static {
			animation: none;
		}
	}
</style>
