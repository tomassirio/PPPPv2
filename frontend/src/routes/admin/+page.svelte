<script lang="ts">
	import { feature, title } from '#lib/config.svelte.ts';
	import { onMount } from 'svelte';
	import { goto } from '$app/navigation';
	import { isAdmin, loadMe, session } from '#lib/session.svelte.ts';
	import { act, notice } from '#lib/components/admin/admin.svelte.ts';
	import { api } from '#lib/api.ts';
	import CartridgesPanel from '#lib/components/admin/CartridgesPanel.svelte';
	import GiftsPanel from '#lib/components/admin/GiftsPanel.svelte';
	import PeoplePanel from '#lib/components/admin/PeoplePanel.svelte';
	import AccessRequestsPanel from '#lib/components/admin/AccessRequestsPanel.svelte';
	import UserMenu from '#lib/components/UserMenu.svelte';
	import '#lib/components/admin/admin.css';

	let loadFailed = $state(false);
	let gifts = $state<HTMLDialogElement>();

	function clearSystem() {
		act(
			'Clear system messages',
			() => api('DELETE', '/admin/chat/system-messages'),
			'Remove every System and Admin message from chat for everyone? Players’ own messages stay. This cannot be undone.'
		);
	}

	onMount(() => {
		loadMe().then(
			(me) => {
				if (!me) goto('/');
			},
			() => (loadFailed = true)
		);
	});
</script>

<svelte:head><title>{title('Admin')}</title></svelte:head>

<div class="admin">
	<header>
		<h1 class="pixel">Admin</h1>
		<span class="header-end"
			><a class="play" href="/play"
				><svg viewBox="0 0 12 12" width="11" height="11" fill="currentColor" aria-hidden="true"><path d="M3 1.5v9l7.5-4.5z" /></svg>Back to play</a
			>{#if session.me}<UserMenu me={session.me} />{/if}</span
		>
	</header>

	{#if session.me && isAdmin(session.me)}
		<!-- Always in the DOM (a live region); shows as a toast while it has something to say. -->
		<div class="notice-slot" role="status" aria-live="polite">
			{#if notice.text}
				<p class="notice" class:error={notice.error}>
					{#if notice.error}
						<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
							><path d="M12 3l10 18H2z" /><path d="M12 10v5M12 18h.01" /></svg
						>
					{:else}
						<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
							><path d="M5 12l5 5 9-10" /></svg
						>
					{/if}
					<span class="msg">{notice.text}</span>
					<button type="button" class="x" aria-label="Dismiss" onclick={() => (notice.text = '')}>
						<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
					</button>
				</p>
			{/if}
		</div>
		<main class="layout">
			<div class="main-col"><PeoplePanel /></div>
			<div class="side-col">
				<AccessRequestsPanel />
				<CartridgesPanel />
				<!-- Everyday actions, under the side panels (People is the page): two tiles, then the rare destructive one. -->
				<section class="panel tools" aria-labelledby="tools-h">
					<h2 id="tools-h" class="pixel">Tools</h2>
					<div class="tiles">
						<a class="tile" href="/admin/watch"><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z" /><circle cx="12" cy="12" r="3" /></svg><span>Watch everyone</span></a>
						{#if feature('mystery-gifts')}<button type="button" class="tile" onclick={() => gifts?.showModal()}><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="8" width="18" height="4" rx="1" /><path d="M12 8v13M5 12v9h14v-9M12 8S10.5 3 8 3a2.5 2.5 0 0 0 0 5M12 8s1.5-5 4-5a2.5 2.5 0 0 1 0 5" /></svg><span>Mystery Gift</span></button>{/if}
					</div>
					<button type="button" class="clear" onclick={clearSystem} title="Removes all System and Admin messages; players’ messages stay"><svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13" /></svg>Clear system messages</button>
				</section>
			</div>
		</main>
		<dialog class="gifts-dialog" bind:this={gifts} aria-label="Mystery Gift" onclick={(e) => e.target === gifts && gifts?.close()}>
			<button type="button" class="x close-gifts" aria-label="Close" onclick={() => gifts?.close()}>
				<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
			</button>
			<GiftsPanel folded={false} />
		</dialog>
	{:else if session.me}
		<section class="panel"><p>Admins only. <a href="/play">Go to play</a></p></section>
	{:else if loadFailed}
		<section class="panel" role="alert"><p>Couldn't load your session. The server may be restarting. <a href="/" data-sveltekit-reload>Back to sign in</a></p></section>
	{/if}
</div>

<style>
	/* Two equal tiles (one fills the row when Mystery Gifts are off); !important: admin.css styles every button. */
	.tiles {
		display: grid;
		grid-auto-flow: column;
		grid-auto-columns: minmax(0, 1fr);
		gap: 10px;
	}
	.tile {
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		gap: 8px;
		height: auto !important;
		min-height: 84px;
		padding: 12px 8px !important;
		border: 1px solid var(--border-strong) !important;
		border-radius: 10px !important;
		background: var(--bg) !important;
		color: var(--text) !important;
		font: 600 14px var(--body-font, inherit);
		text-align: center;
		text-decoration: none;
		cursor: pointer;
	}
	.tile svg {
		color: var(--accent-text);
	}
	.tile:hover {
		border-color: var(--accent-text) !important;
	}
	.clear {
		align-self: flex-start;
		display: inline-flex;
		align-items: center;
		gap: 6px;
		height: auto !important;
		padding: 2px 0 !important;
		border: 0 !important;
		background: none !important;
		color: var(--danger) !important;
		font: 600 13px var(--body-font, inherit);
		cursor: pointer;
	}
	.clear:hover {
		text-decoration: underline;
	}
	.layout {
		display: grid !important;
		grid-template-columns: minmax(0, 1fr) minmax(280px, 360px) !important;
		gap: 16px;
		align-items: start;
	}
	.side-col {
		display: flex;
		flex-direction: column;
		gap: 16px;
		min-width: 0;
	}
	.gifts-dialog {
		width: min(760px, calc(100vw - 24px));
		max-height: calc(100dvh - 32px);
		padding: 0;
		border: none;
		background: transparent;
		color: var(--text);
		overflow: auto;
	}
	.gifts-dialog::backdrop {
		background: rgb(8 11 13 / 0.6);
	}
	.close-gifts {
		position: absolute;
		top: 14px;
		right: 14px;
		z-index: 1;
		width: 34px;
		height: 34px !important;
		padding: 0 !important;
		display: grid;
		place-items: center;
		border-radius: 50% !important;
	}
	.gifts-dialog :global(.gifts .head) {
		padding-right: 44px;
	}
	@media (max-width: 900px) {
		.layout {
			grid-template-columns: minmax(0, 1fr) !important;
		}
	}
</style>
