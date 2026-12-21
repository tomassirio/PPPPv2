<!-- The last patch's notice (stirs in lib/eol.svelte.ts): once per player per browser on /play, after the end of service
     notice and before the daily reward. Says nothing plainly on purpose: the summit's guardian, inverted, in the dark. -->
<script lang="ts">
	import { session } from '#lib/session.svelte.ts';
	import { maybeShow } from '#lib/daily.svelte.ts';
	import { stirs } from '#lib/eol.svelte.ts';

	let dialog = $state<HTMLDialogElement>();
	const me = $derived(session.me?.id);

	$effect(() => {
		if (stirs.open && !dialog?.open) {
			dialog?.showModal();
			dialog?.focus();
		}
		if (!stirs.open && dialog?.open) dialog.close();
	});

	function closed() {
		stirs.open = false;
		if (me) maybeShow(me); // today's daily reward, held back while this was open
	}
</script>

<dialog bind:this={dialog} tabindex="-1" aria-labelledby="stirs-h" onclose={closed}>
	<div class="snow" aria-hidden="true"></div>
	<img src="/api/v1/hall-of-fame/aaaa-plus.png" alt="" />
	<h2 id="stirs-h" class="pixel">Something stirs on Mt. Silver</h2>
	<p>The summit is not as quiet as it was.</p>
	<p>Those who have stood there before may want to climb it again.</p>
	<p class="hint pixel">Hesitation is…</p>
	<button type="button" class="ok pixel" onclick={() => dialog?.close()}>…</button>
</dialog>

<style>
	dialog {
		position: fixed;
		inset: 0;
		margin: auto;
		width: min(420px, calc(100vw - 32px));
		padding: 28px 24px 20px;
		border: 2px solid #7a0f14;
		border-radius: 14px;
		background: radial-gradient(circle at 50% 30%, #2a0a0d, #0b0607 70%);
		color: #f3e9e9;
		text-align: center;
		box-shadow: 0 0 60px rgb(200 20 30 / 0.35);
		overflow: hidden;
	}
	dialog:focus {
		outline: none;
	}
	dialog:not([open]) {
		display: none;
	}
	dialog::backdrop {
		background: rgb(0 0 0 / 0.8);
	}
	.pixel {
		font-family: var(--pixel-font);
	}
	img {
		position: relative;
		width: 112px;
		height: 112px;
		image-rendering: pixelated;
		filter: drop-shadow(0 0 12px rgb(255 40 50 / 0.6));
		animation: breathe 3s ease-in-out infinite;
	}
	h2 {
		position: relative;
		margin: 12px 0 10px;
		font-size: 17px;
		color: #ff4a52;
		text-shadow: 0 0 10px rgb(255 40 50 / 0.6);
	}
	p {
		position: relative;
		margin: 6px 0;
		font-size: 14px;
		color: #d8c6c6;
	}
	.hint {
		margin-top: 16px;
		font-size: 12px;
		color: #ff4a52;
		opacity: 0.8;
	}
	.ok {
		position: relative;
		margin-top: 16px;
		padding: 8px 26px;
		border: 1px solid #ff4a52;
		border-radius: 10px;
		background: transparent;
		color: #ff4a52;
		font-size: 14px;
		cursor: pointer;
	}
	.ok:focus-visible {
		outline: 2px solid #ff4a52;
		outline-offset: 2px;
	}
	.snow {
		position: absolute;
		inset: 0;
		background-image: radial-gradient(1.5px 1.5px at 20% 30%, #fff8 50%, transparent), radial-gradient(1px 1px at 70% 20%, #fff6 50%, transparent),
			radial-gradient(1.5px 1.5px at 40% 80%, #fff5 50%, transparent), radial-gradient(1px 1px at 85% 60%, #fff7 50%, transparent);
		background-size: 120px 120px;
		animation: fall 6s linear infinite;
		pointer-events: none;
	}
	@keyframes fall {
		to {
			background-position: 0 120px;
		}
	}
	@keyframes breathe {
		50% {
			filter: drop-shadow(0 0 22px rgb(255 40 50 / 0.9));
		}
	}
	@media (prefers-reduced-motion: reduce) {
		img,
		.snow {
			animation: none;
		}
	}
</style>
