<!-- Bezel button (desktop only; the key and controller button work wherever the button is on the page): the game screen full screen, with what floats over it (cards, god messages, chat
     bubbles, notes) and the bezel's own buttons, so the same button (or Esc) comes back. Full screen is the play page's
     .screen-slot. -->
<script lang="ts">
	import { isFastKey, keyName } from '#lib/play.ts';
	import { keys, loadKeys } from '#lib/keys.svelte.ts';
	import { pad } from '#lib/pad.svelte.ts';
	$effect(() => void loadKeys());

	let button = $state<HTMLButtonElement>();
	let full = $state(false);

	$effect(() => {
		const sync = () => (full = !!document.fullscreenElement && !!button && document.fullscreenElement.contains(button));
		document.addEventListener('fullscreenchange', sync);
		return () => document.removeEventListener('fullscreenchange', sync);
	});

	// The player's full screen key (F unless changed in Settings) and controller button toggle it too.
	function onkeydown(e: KeyboardEvent) {
		if (!isFastKey(e, keys.bindings, 'full') || e.repeat) return;
		e.preventDefault();
		toggle();
	}
	let fullSeen = pad.fullAt;
	$effect(() => {
		if (pad.fullAt === fullSeen) return;
		fullSeen = pad.fullAt;
		toggle();
	});
	const hint = $derived(keys.bindings.full ? ` (${keyName(keys.bindings.full)})` : '');

	function toggle() {
		if (document.fullscreenElement) void document.exitFullscreen();
		else void button?.closest<HTMLElement>('.screen-slot')?.requestFullscreen().catch(() => {});
	}
</script>

<svelte:window {onkeydown} />

<button
	type="button"
	class="full-toggle"
	bind:this={button}
	aria-pressed={full}
	aria-label={full ? 'Exit full screen' : 'Full screen'}
	title={full ? `Exit full screen${hint || ' (Esc)'}` : `Full screen${hint}`}
	onclick={toggle}
>
	<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
		{#if full}
			<path d="M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5" />
		{:else}
			<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5" />
		{/if}
	</svg>
</button>

<style>
	.full-toggle {
		display: inline-flex;
		width: 28px;
		height: 28px;
		align-items: center;
		justify-content: center;
		padding: 0;
		border: none;
		border-radius: 6px;
		background: transparent;
		color: #9aa0a6;
		cursor: pointer;
	}
	.full-toggle:hover {
		color: #d6dade;
	}
	.full-toggle:focus-visible {
		outline: 2px solid var(--accent-text);
		outline-offset: 2px;
	}
	/* Not on phones yet. */
	@media (max-width: 760px), (hover: none) and (pointer: coarse) {
		.full-toggle {
			display: none;
		}
	}
</style>
