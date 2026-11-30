<!-- Someone @mentioned `user` in the chat (their username, or their nickname without spaces): one quiet line at the
     top of their Game Boy screen for a few seconds, "@ Name tagged you: “what they said”", the newest replacing the last; the
     chat badges say "@" until Chat is opened. Phones buzz (the player's own screen). Text only. -->
<script lang="ts">
	import { fade, fly } from 'svelte/transition';
	import { on } from '#lib/events.ts';
	import { mentions, plainText, spoken } from '#lib/chat/bubble.ts';
	import type { Whisper } from '#lib/chat/commands.ts';
	import { nameColor, type ChatMessage } from '#lib/chat/messages.ts';
	import { handlesOf, nameOf } from '#lib/pictures.svelte.ts';
	import { session } from '#lib/session.svelte.ts';
	import { tip } from '#lib/tour.svelte.ts';

	const SHOW_MS = 5000;
	const still = typeof matchMedia !== 'undefined' && matchMedia('(prefers-reduced-motion: reduce)').matches;
	let { user }: { user: string | undefined } = $props();
	let ping = $state<{ user: string; text: string; at: number; whisper?: boolean } | null>(null);

	$effect(() =>
		on('CHAT_MESSAGE', (m: ChatMessage) => {
			if (!user || m.kind !== 'USER' || m.user === user || !mentions(m.text, handlesOf(user))) return;
			ping = { user: m.user, text: plainText(spoken(m.text)), at: m.at };
			if (user === session.me?.id) {
				navigator.vibrate?.([30, 40, 30]);
				tip('mention');
			}
		})
	);
	// A whisper to this screen's player: the same line, "whispers" instead of "tagged you".
	$effect(() =>
		on('WHISPER', (w: Whisper) => {
			if (!user || w.to !== user || w.from === user) return;
			ping = { user: w.from, text: w.text, at: w.at, whisper: true };
			if (user === session.me?.id) navigator.vibrate?.([30, 40, 30]);
		})
	);
	$effect(() => {
		if (!ping) return;
		const t = setTimeout(() => (ping = null), SHOW_MS);
		return () => clearTimeout(t);
	});
</script>

{#if ping}
	{#key ping.at}
		<p class="ping" role="status" in:fly={{ y: -8, duration: still ? 0 : 200 }} out:fade={{ duration: still ? 0 : 300 }}>
			<span class="at" aria-hidden="true">{ping.whisper ? '🤫' : '@'}</span>
			<span><b style:color={nameColor(ping.user)}>{nameOf(ping.user)}</b> {ping.whisper ? 'whispers' : `tagged ${user === session.me?.id ? 'you' : nameOf(user ?? '')}`}:</span>
			<span class="said">“{ping.text}”</span>
		</p>
	{/key}
{/if}

<style>
	.ping {
		position: absolute;
		left: 6px;
		top: 6px; /* the game's text boxes are at the bottom */
		max-width: calc(100% - 12px);
		z-index: 3;
		margin: 0;
		display: flex;
		align-items: center;
		gap: 5px;
		padding: 2px 10px 2px 2px;
		box-sizing: border-box;
		border: 1px solid var(--accent);
		border-radius: 999px;
		background: rgb(10 12 14 / 0.82);
		box-shadow: 0 0 8px color-mix(in oklab, var(--accent) 45%, transparent);
		color: #fff;
		font-size: clamp(10px, 3.6cqw, 13px);
		line-height: 1.4;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
		pointer-events: none;
	}
	.ping > span {
		flex: none;
	}
	.at {
		display: grid;
		place-items: center;
		width: 1.5em;
		height: 1.5em;
		border-radius: 50%;
		background: var(--accent);
		color: var(--on-accent, #1a1400);
		font-weight: 800;
	}
	.ping > .said {
		flex: 0 1 auto;
		min-width: 0;
		overflow: hidden;
		text-overflow: ellipsis;
		color: rgb(255 255 255 / 0.8);
	}
</style>
