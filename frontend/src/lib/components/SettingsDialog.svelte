<!-- Settings (the account menu, the controller's colour swatch): one dialog for the page, mounted by the root layout,
     opened through the settings store. A rail picks the section (a row on upright phones): UI (look, the controller's
     colour, what opens by itself, the strips under the controller on phones, the tour), Controller (keyboard
     bindings on computers, gamepads everywhere: KeysSettings), Other (phone buzz, email). Fixed size, so switching
     sections never resizes it. -->
<script lang="ts">
	import { settings, type SettingsSection } from '#lib/settings.svelte.ts';
	import UiSettings from './settings/UiSettings.svelte';
	import KeysSettings from './settings/KeysSettings.svelte';
	import OtherSettings from './settings/OtherSettings.svelte';

	const SECTIONS: { id: SettingsSection; label: string; d: string }[] = [
		{ id: 'ui', label: 'UI', d: 'M3 5h18v12H3zM8 21h8M12 17v4' },
		{ id: 'controller', label: 'Controller', d: 'M6 11h4M8 9v4M15 12h.01M18 10h.01M17.3 5H6.7a4 4 0 0 0-4 3.6l-.7 6.2A3 3 0 0 0 5 18c1 0 1.5-.5 2-1l1.4-1.4A2 2 0 0 1 9.8 15h4.4a2 2 0 0 1 1.4.6L17 17c.5.5 1 1 2 1a3 3 0 0 0 3-3.2l-.7-6.2A4 4 0 0 0 17.3 5z' },
		{ id: 'other', label: 'Other', d: 'M4 6h16M4 12h16M4 18h10' }
	];

	let dialog = $state<HTMLDialogElement>();
	let keys = $state<ReturnType<typeof KeysSettings>>();
	// A backdrop click closes it, only when the press began there too: a touch that opened it (A on the pad) ends with a
	// click on the freshly shown backdrop.
	let downOnBackdrop = false;

	$effect(() => {
		if (settings.open && !dialog?.open) dialog?.showModal();
		if (!settings.open && dialog?.open) dialog.close();
	});
	const close = () => dialog?.close();
</script>

<dialog
	bind:this={dialog}
	class="settings"
	aria-labelledby="settings-dialog-h"
	onkeydown={(e) => keys?.handleKey(e)}
	oncancel={(e) => keys?.busy() && e.preventDefault()}
	onclose={() => (settings.open = false)}
	onpointerdown={(e) => (downOnBackdrop = e.target === dialog)}
	onclick={(e) => e.target === dialog && downOnBackdrop && close()}
>
	<div class="frame">
		<header>
			<h2 id="settings-dialog-h">Settings</h2>
			<button type="button" class="close" aria-label="Close settings" onclick={close}>
				<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"
					><path d="M6 6l12 12M18 6L6 18" /></svg
				>
			</button>
		</header>
		<div class="rail" role="tablist" aria-label="Settings sections" aria-orientation="vertical">
			{#each SECTIONS as s (s.id)}
				<button type="button" role="tab" id="settings-tab-{s.id}" aria-selected={settings.section === s.id} aria-controls="settings-panel" onclick={() => (settings.section = s.id)}>
					<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d={s.d} /></svg>
					{s.label}
				</button>
			{/each}
		</div>
		<div class="panel" id="settings-panel" role="tabpanel" aria-labelledby="settings-tab-{settings.section}">
			{#if settings.section === 'ui'}
				<UiSettings {close} />
			{:else if settings.section === 'controller'}
				<KeysSettings bind:this={keys} open={settings.open} />
			{:else}
				<OtherSettings open={settings.open} />
			{/if}
		</div>
	</div>
</dialog>

<style>
	/* Modal, so in the top layer and centred whatever page opens it. */
	dialog {
		position: fixed;
		inset: 0;
		margin: auto;
		width: min(820px, calc(100vw - 24px));
		height: min(640px, calc(100dvh - 32px));
		padding: 0;
		overflow: hidden;
		border: 1px solid var(--border-strong);
		border-radius: 16px;
		background: var(--panel);
		color: var(--text);
		box-shadow: 0 16px 48px rgb(0 0 0 / 0.35);
	}
	dialog:not([open]) {
		display: none;
	}
	dialog::backdrop {
		background: rgb(8 11 13 / 0.55);
	}
	.frame {
		display: grid;
		grid-template: 'head head' auto 'rail panel' minmax(0, 1fr) / 180px minmax(0, 1fr);
		height: 100%;
	}
	header {
		grid-area: head;
		display: flex;
		align-items: center;
		justify-content: space-between;
		padding: 14px 18px;
		border-bottom: 1px solid var(--border);
	}
	/* .settings in front of each: the admin page's own h2/svg rules must not shrink these. */
	.settings h2 {
		margin: 0;
		font: 700 18px/1.3 var(--font, system-ui, sans-serif);
	}
	button {
		font: inherit;
		color: inherit;
		cursor: pointer;
	}
	button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.settings .close {
		width: 32px;
		height: 32px;
		min-width: 0;
		padding: 0;
		display: flex;
		align-items: center;
		justify-content: center;
		border: none;
		border-radius: 8px;
		background: none;
		color: var(--muted);
	}
	.settings .close:hover {
		background: var(--sunk);
		color: var(--text);
	}
	.settings .close svg {
		flex: none;
		width: 18px;
		height: 18px;
	}
	.rail {
		grid-area: rail;
		display: flex;
		flex-direction: column;
		gap: 4px;
		padding: 12px 10px;
		border-right: 1px solid var(--border);
	}
	.rail button {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 9px 12px;
		border: none;
		border-radius: 10px;
		background: none;
		color: var(--muted);
		font-weight: 600;
		text-align: left;
	}
	.rail button:hover {
		color: var(--text);
	}
	.rail button[aria-selected='true'] {
		background: var(--accent-tint, var(--sunk));
		color: var(--text);
	}
	.panel {
		grid-area: panel;
		overflow-y: auto;
		padding: 18px 20px;
	}
	/* Upright phones: the sections as a row above the panel. */
	@media (max-width: 760px) {
		dialog {
			width: 100vw;
			height: 100dvh;
			max-width: none;
			max-height: none;
			border-radius: 0;
		}
		.frame {
			grid-template: 'head' auto 'rail' auto 'panel' minmax(0, 1fr) / minmax(0, 1fr);
		}
		.rail {
			flex-direction: row;
			border-right: none;
			border-bottom: 1px solid var(--border);
			padding: 8px 10px;
		}
		.rail button {
			flex: 1;
			justify-content: center;
			padding: 8px;
		}
	}
</style>
