<!-- /admin/watch: the admin's own Game Boy first (their /ws/screen, so it boots or resumes and stays awake), then every
     other Pib whose Game Boy is running (the scoreboard's online), each live and read only (/ws/watch/{id}, as on the
     admin player page), with the chat beside them. -->
<script lang="ts">
	import { title } from '#lib/config.svelte.ts';
	import { onMount } from 'svelte';
	import { goto } from '$app/navigation';
	import { isAdmin, loadMe, session } from '#lib/session.svelte.ts';
	import { board, watchBoard } from '#lib/board.svelte.ts';
	import { nameOf } from '#lib/pictures.svelte.ts';
	import GameScreen from '#lib/components/GameScreen.svelte';
	import Chat from '#lib/components/Chat.svelte';
	import ChatOverlay from '#lib/components/ChatOverlay.svelte';
	import UserMenu from '#lib/components/UserMenu.svelte';
	import Presence from '#lib/components/Presence.svelte';

	onMount(() => {
		loadMe().then((me) => {
			if (!me) goto('/');
		});
	});
	$effect(() => watchBoard());

	// The chat beside the screens, or hidden for more room (remembered per browser).
	let chatOpen = $state(read());
	function read() {
		try {
			return localStorage.getItem('pppp.watchChat') !== 'closed';
		} catch {
			return true;
		}
	}
	function toggleChat() {
		chatOpen = !chatOpen;
		try {
			localStorage.setItem('pppp.watchChat', chatOpen ? 'open' : 'closed');
		} catch {
			/* not remembered */
		}
	}

	const online = $derived(board.rows.filter((r) => r.online && r.userId !== session.me?.id));
</script>

<svelte:head><title>{title('Watch everyone')}</title></svelte:head>

<!-- Manage: their admin player page, whose breadcrumb leads back here (?from=watch). -->
{#snippet manage(user: string)}
	<a class="chip" href="/admin/players/{encodeURIComponent(user)}?from=watch"><svg viewBox="0 0 24 24" width="11" height="11" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="3" /><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z" /></svg>Manage</a>
{/snippet}

<div class="watch-all">
	<header>
		<h1 class="pixel"><a href="/admin">Admin</a> / Watch</h1>
		<span class="header-end">{#if session.me && isAdmin(session.me) && !chatOpen}<button type="button" class="chat-toggle" aria-controls="watch-chat" onclick={toggleChat}>Show chat</button>{/if}<Presence /><a class="back" href="/play" aria-label="Back to play"><svg viewBox="0 0 12 12" width="11" height="11" fill="currentColor" aria-hidden="true"><path d="M3 1.5v9l7.5-4.5z" /></svg><span class="long">Back to play</span><span class="short">Play</span></a>{#if session.me}<UserMenu me={session.me} />{/if}</span>
	</header>

	{#if session.me && isAdmin(session.me)}
		<div class="layout" class:no-chat={!chatOpen}>
			<section class="screens" aria-label="Running Game Boys">
				{#if session.me}
					<figure class="panel">
						<figcaption><b>{nameOf(session.me.id)}</b><span class="muted">You</span>{@render manage(session.me.id)}<a class="chip play-chip" href="/play"><svg viewBox="0 0 12 12" width="9" height="9" fill="currentColor" aria-hidden="true"><path d="M3 1.5v9l7.5-4.5z" /></svg>Play</a></figcaption>
						<div class="live"><GameScreen /><ChatOverlay always /></div>
					</figure>
				{/if}
				{#each online as r (r.userId)}
					<figure class="panel">
						<figcaption><b>{nameOf(r.userId)}</b>{#if r.location}<span class="muted">{r.location}</span>{/if}{@render manage(r.userId)}</figcaption>
						<div class="live"><GameScreen watch={r.userId} /><ChatOverlay user={r.userId} always /></div>
					</figure>
				{:else}
					<p class="panel muted nobody">Nobody else is playing right now.</p>
				{/each}
			</section>
			<aside id="watch-chat" class="panel chat" aria-label="Chat" hidden={!chatOpen}><Chat onminimize={toggleChat} /></aside>
		</div>
	{:else if session.me}
		<section class="panel"><p>Admins only. <a href="/play">Go to play</a></p></section>
	{/if}
</div>

<style>
	/* Not admin.css: its generic label/button/textarea rules would reshape the chat. */
	.watch-all {
		padding: 16px;
		font-size: 14px;
	}
	header {
		display: flex;
		justify-content: space-between;
		align-items: center;
		gap: 12px;
		margin-bottom: 16px;
	}
	.header-end {
		display: flex;
		align-items: center;
		gap: 16px;
	}
	h1 {
		margin: 0;
		white-space: nowrap;
		font-size: 16px;
		color: var(--accent-text);
	}
	.panel {
		padding: 16px;
	}
	h1 a {
		color: inherit;
		text-decoration: none;
	}
	.layout {
		display: grid;
		grid-template-columns: 1fr minmax(300px, 380px);
		gap: 16px;
		align-items: start;
	}
	/* The chat lines float over each screen (ChatOverlay is placed in this). */
	.live {
		position: relative;
	}
	.layout.no-chat {
		grid-template-columns: 1fr;
	}
	.chat[hidden] {
		display: none;
	}
	.chat-toggle {
		height: 34px;
		padding: 0 14px;
		border-radius: 999px;
		border: 1px solid var(--border-strong);
		background: transparent;
		color: var(--text);
		font: 600 14px var(--body-font);
		cursor: pointer;
		white-space: nowrap;
	}
	.chat-toggle:hover {
		background: color-mix(in srgb, var(--muted) 14%, transparent);
	}
	.chat-toggle:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.screens {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(min(100%, 345px), 1fr));
		gap: 12px;
	}
	figure {
		margin: 0;
		padding: 10px !important;
		gap: 8px !important;
	}
	figcaption {
		display: flex;
		align-items: center;
		min-height: 26px;
		margin-bottom: 10px; /* room between the buttons and the screen */
		gap: 8px;
		min-width: 0;
	}
	figcaption .muted {
		flex: 1;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
		font-size: 12px;
	}
	.chip {
		flex: none;
		margin-left: auto;
		display: inline-flex;
		align-items: center;
		gap: 4px;
		height: 24px;
		padding: 0 9px;
		border: 1px solid var(--border-strong, var(--border));
		border-radius: 999px;
		color: var(--text);
		font-size: 11px;
		font-weight: 700;
		text-decoration: none;
		align-self: center;
	}
	.chip + .chip {
		margin-left: 0;
	}
	.nobody {
		margin: 0; /* level with the screens beside it */
	}
	.chip:hover {
		border-color: var(--accent-text);
		color: var(--accent-text);
	}
	.play-chip {
		border-color: var(--accent);
		background: var(--accent);
		color: var(--ink, #1a1a1a);
	}
	.play-chip:hover {
		color: var(--ink, #1a1a1a);
		filter: brightness(1.06);
	}
	.back {
		white-space: nowrap;
		display: inline-flex;
		align-items: center;
		gap: 7px;
		height: 36px;
		padding: 0 16px;
		border-radius: 10px;
		background: var(--accent);
		color: var(--ink, #1a1a1a);
		font-weight: 800;
		text-decoration: none;
	}
	.short {
		display: none;
	}
	.back:hover {
		filter: brightness(1.06);
	}
	a:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.chat {
		position: sticky;
		top: 16px;
		height: calc(100dvh - 100px);
		padding: 0 !important;
		overflow: hidden;
	}
	@media (max-width: 520px) {
		h1 {
			font-size: 13px;
		}
		.long {
			display: none;
		}
		.short {
			display: inline;
		}
		.watch-all {
			padding: 12px;
		}
	}
	@media (max-width: 760px) {
		.layout {
			grid-template-columns: 1fr;
		}
		.chat {
			position: static;
			height: 70dvh;
		}
	}
</style>
