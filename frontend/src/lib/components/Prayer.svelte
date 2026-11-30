<!-- A player's prayer (PRAYER {text, at, user}: to their own tabs and to admins) rising off that player's Game Boy
     screen in soft gold and fading away (user: whose screen this is; an admin watching it sees it too). The answer,
     if god gives one, comes as a GodMessage. Text only, never HTML. -->
<script lang="ts">
	import { on } from '#lib/events.ts';
	import { prayerWait } from '#lib/chat/prayer.svelte.ts';
	import { session } from '#lib/session.svelte.ts';

	let { user }: { user: string | undefined } = $props();
	type Message = { text: string; at: number; user: string };
	let current = $state<Message | null>(null);

	$effect(() =>
		on('PRAYER', (m: Message) => {
			if (m.user === user && m.at !== current?.at) current = m;
		})
	);

	// Prayed too soon: a soft gold card on their own screen saying how long god needs.
	const WAIT_MS = 4_500;
	let wait = $state<{ title: string; rest: string; at: number } | null>(null);
	$effect(() => {
		const { text, at } = prayerWait;
		if (!at || user !== session.me?.id || Date.now() - at > 1000) return;
		const cut = text.indexOf('…');
		wait = cut < 0 ? { title: text, rest: '', at } : { title: text.slice(0, cut + 1), rest: text.slice(cut + 1).trim(), at };
		const t = setTimeout(() => (wait = null), WAIT_MS);
		return () => clearTimeout(t);
	});

	const RISE_MS = 6_000;
	$effect(() => {
		if (!current) return;
		const t = setTimeout(() => (current = null), RISE_MS);
		return () => clearTimeout(t);
	});
</script>

<div class="slot" role="status" aria-live="polite">
	{#if wait}
		{#key wait.at}
			<div class="wait" style:--show="{WAIT_MS}ms">
				<span class="halo" aria-hidden="true">🙏</span>
				<span class="words"><b>{wait.title}</b>{#if wait.rest}<small>{wait.rest}</small>{/if}</span>
			</div>
		{/key}
	{/if}
	{#if current}
		{#key current.at}
			<p style:--rise="{RISE_MS}ms"><span aria-hidden="true">🙏</span> {current.text}</p>
		{/key}
	{/if}
</div>

<style>
	/* Over GameScreen's .screen (sizes follow its width via the .fit container): from the bottom up past the top. */
	.slot {
		position: absolute;
		inset: 0;
		overflow: hidden;
		pointer-events: none;
		z-index: 3;
	}
	.wait {
		position: absolute;
		top: 7%;
		left: 50%;
		translate: -50% 0;
		display: flex;
		align-items: center;
		gap: 0.6em;
		max-width: 86%;
		padding: 0.55em 1.1em 0.55em 0.7em;
		border-radius: 999px;
		font-size: max(11px, 3cqw);
		color: #fff8e1;
		background: linear-gradient(135deg, rgb(122 82 0 / 0.82), rgb(60 38 0 / 0.82));
		border: 1px solid rgb(255 213 79 / 0.7);
		box-shadow:
			0 0 0.8em rgb(255 179 0 / 0.55),
			inset 0 0 0.8em rgb(255 213 79 / 0.25);
		backdrop-filter: blur(4px);
		animation: wait var(--show) ease forwards;
	}
	.halo {
		display: grid;
		place-items: center;
		width: 1.9em;
		height: 1.9em;
		flex: none;
		border-radius: 50%;
		font-size: 1.1em;
		background: radial-gradient(circle, rgb(255 236 179 / 0.9), rgb(255 179 0 / 0.15) 70%);
		animation: halo 1.6s ease-in-out infinite;
	}
	.words {
		display: flex;
		flex-direction: column;
		line-height: 1.25;
	}
	.words b {
		font-style: italic;
		text-shadow: 0 0 0.5em #ffb300;
	}
	.words small {
		font-size: 0.82em;
		opacity: 0.85;
	}
	@keyframes wait {
		0% {
			opacity: 0;
			transform: translateY(-0.6em) scale(0.96);
		}
		12%,
		85% {
			opacity: 1;
			transform: none;
		}
		100% {
			opacity: 0;
			transform: translateY(-0.4em);
		}
	}
	@keyframes halo {
		50% {
			box-shadow: 0 0 0.9em rgb(255 213 79 / 0.8);
		}
	}
	p {
		position: absolute;
		left: 10%;
		right: 10%;
		bottom: 8%;
		margin: 0;
		text-align: center;
		font-size: max(12px, 3.6cqw);
		font-weight: 700;
		font-style: italic;
		line-height: 1.3;
		overflow-wrap: anywhere;
		color: #fff8e1;
		-webkit-text-stroke: max(1px, 0.2cqw) #7a5200;
		paint-order: stroke fill;
		text-shadow:
			0 0 0.3em #ffd54f,
			0 0 0.9em #ffb300;
		animation: rise var(--rise) ease-in forwards;
	}
	@keyframes rise {
		0% {
			opacity: 0;
		}
		15% {
			opacity: 1;
		}
		60% {
			opacity: 0.9;
			filter: blur(0);
		}
		100% {
			opacity: 0;
			bottom: 80%;
			filter: blur(3px);
		}
	}
	@media (prefers-reduced-motion: reduce) {
		p {
			animation-name: fade;
		}
		.halo {
			animation: none;
		}
		@keyframes fade {
			0%,
			100% {
				opacity: 0;
			}
			15%,
			70% {
				opacity: 1;
			}
		}
	}
</style>
