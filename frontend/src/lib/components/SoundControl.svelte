<!-- Sound on/off (M, unless M is the chat key) and volume for the live game audio. Off by default; the choice is remembered. -->
<script lang="ts">
	import { createPlayer, loadPrefs, savePrefs } from '#lib/audio.ts';
	import { notForShortcuts } from '#lib/play.ts';
	import { keys } from '#lib/keys.svelte.ts';

	const prefs = loadPrefs();
	let on = $state(prefs.on);
	let volume = $state(prefs.volume);
	const player = createPlayer();
	player.setVolume(prefs.volume);

	function toggle() {
		on = !on;
		savePrefs({ on, volume });
		if (on) player.start();
		else player.stop();
	}

	function setVolume() {
		player.setVolume(volume);
		savePrefs({ on, volume });
	}

	// M toggles the sound only while it isn't the chat key (the chat's default).
	const muteKey = $derived(keys.bindings.chat !== 'm');
	function onkeydown(e: KeyboardEvent) {
		if (muteKey && (e.key === 'm' || e.key === 'M') && !notForShortcuts(e)) toggle();
	}

	$effect(() => {
		// Remembered as on: browsers only let audio start after a gesture, so wait for the first one.
		const resume = () => on && player.start();
		if (on) {
			window.addEventListener('pointerdown', resume, { once: true });
			window.addEventListener('keydown', resume, { once: true });
		}
		return () => {
			window.removeEventListener('pointerdown', resume);
			window.removeEventListener('keydown', resume);
			player.stop();
		};
	});
</script>

<svelte:window {onkeydown} />

<div class="sound">
	<button type="button" aria-pressed={on} aria-label="Sound" title={muteKey ? 'Sound (M)' : 'Sound'} onclick={toggle}>
		<svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true">
			<path d="M4 9h4l5-4v14l-5-4H4z" fill="currentColor" />
			{#if on}
				<path d="M16 9a4 4 0 0 1 0 6M18.5 6.5a7.5 7.5 0 0 1 0 11" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
			{:else}
				<path d="M16 9l5 6M21 9l-5 6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
			{/if}
		</svg>
	</button>
	<input type="range" min="0" max="1" step="0.05" aria-label="Volume" disabled={!on} bind:value={volume} oninput={setVolume} />
</div>

<style>
	/* Sits in the dark screen bezel, next to the LIVE indicator. */
	.sound {
		display: flex;
		align-items: center;
		gap: 6px;
	}
	button {
		display: flex;
		align-items: center;
		justify-content: center;
		width: 28px;
		height: 28px;
		padding: 0;
		border: none;
		border-radius: 6px;
		background: transparent;
		color: #9aa0a6;
	}
	button:hover {
		color: #d6dade;
	}
	button[aria-pressed='true'] {
		color: var(--accent);
	}
	button:focus-visible,
	input:focus-visible {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	input {
		width: 84px;
		height: 4px;
		accent-color: var(--accent);
		cursor: pointer;
	}
	input:disabled {
		opacity: 0.35;
		cursor: default;
	}
</style>
