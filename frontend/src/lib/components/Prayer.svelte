<!-- A player's prayer (PRAYER {text, at, user}: to their own tabs and to admins) rising off that player's Game Boy
     screen in soft gold and fading away (user: whose screen this is; an admin watching it sees it too). The answer,
     if god gives one, comes as a GodMessage. Text only, never HTML. -->
<script lang="ts">
	import { on } from '#lib/events.ts';

	let { user }: { user: string | undefined } = $props();
	type Message = { text: string; at: number; user: string };
	let current = $state<Message | null>(null);

	$effect(() =>
		on('PRAYER', (m: Message) => {
			if (m.user === user && m.at !== current?.at) current = m;
		})
	);

	const RISE_MS = 6_000;
	$effect(() => {
		if (!current) return;
		const t = setTimeout(() => (current = null), RISE_MS);
		return () => clearTimeout(t);
	});
</script>

<div class="slot" role="status" aria-live="polite">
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
