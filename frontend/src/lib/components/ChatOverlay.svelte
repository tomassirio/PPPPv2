<!-- Phones (or anywhere with `always`: admins watching screens): new player chat messages float over the bottom of the game screen and fade out. Text only (never
     HTML). Off on the Chat tab (`hidden`) or when muted from the bezel. Lines that tag `user` (the screen's player,
     default the signed-in one) are left to MentionPing. Place inside a positioned container. -->
<script lang="ts">
	import { handlesOf, nameOf } from '#lib/pictures.svelte.ts';
	import { session } from '#lib/session.svelte.ts';
	import { chatOverlay } from '#lib/chatOverlay.svelte.ts';
	import { nameColor, type ChatMessage } from '#lib/chat/messages.ts';
	import { on } from '#lib/events.ts';
	import { isEmote, mentions, plainText, spoken } from '#lib/chat/bubble.ts';

	let { hidden = false, user, always = false }: { hidden?: boolean; user?: string; always?: boolean } = $props();
	const whose = $derived(user ?? session.me?.id);

	const SHOW_MS = 6000;
	let lines = $state<ChatMessage[]>([]);

	$effect(() =>
		on('CHAT_MESSAGE', (m: ChatMessage) => {
			if (m.kind !== 'USER' || isEmote(m.text) || hidden || !chatOverlay.on) return; // emotes play over heads only
			if (whose && m.user !== whose && mentions(m.text, handlesOf(whose))) return; // MentionPing shows it
			lines = [...lines, m].slice(-3);
			setTimeout(() => (lines = lines.filter((l) => l.id !== m.id)), SHOW_MS);
		})
	);
	$effect(() => {
		if (hidden || !chatOverlay.on) lines = [];
	});
</script>

<ul class="overlay" class:always aria-hidden="true">
	{#each lines as m (m.id)}
		<li><b style:color={nameColor(m.user)}>{nameOf(m.user)}</b> {plainText(spoken(m.text))}</li>
	{/each}
</ul>

<style>
	.overlay {
		position: absolute;
		left: 24px;
		right: 24px;
		bottom: 56px; /* above the LIVE strip */
		z-index: 3;
		margin: 0;
		padding: 0;
		list-style: none;
		display: flex;
		flex-direction: column;
		align-items: flex-start;
		gap: 4px;
		pointer-events: none;
	}
	.overlay:not(.always) {
		display: none;
	}
	@media (max-width: 760px), (orientation: landscape) and (max-height: 520px) {
		.overlay:not(.always) {
			display: flex;
		}
	}
	li {
		max-width: 100%;
		padding: 4px 8px;
		border-radius: 8px;
		background: rgb(17 22 26 / 0.72);
		color: #fff;
		font-size: 12px;
		line-height: 1.35;
		overflow-wrap: anywhere;
		animation: fade 6s ease-in forwards;
	}
	b {
		font-weight: 700;
		margin-right: 4px;
	}
	/* Fully visible for most of its life, then fades away. */
	@keyframes fade {
		0% {
			opacity: 0;
		}
		5%,
		75% {
			opacity: 1;
		}
		100% {
			opacity: 0;
		}
	}
	@media (prefers-reduced-motion: reduce) {
		li {
			animation: none;
		}
	}
</style>
