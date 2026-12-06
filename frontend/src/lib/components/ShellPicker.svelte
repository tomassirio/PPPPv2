<!-- The controller colour: inline, the grid of shells (Settings › UI); otherwise the swatch in the controller's
     corner, which opens Settings on UI. -->
<script lang="ts">
	import { SHELLS, variant } from '#lib/shells.ts';
	import { currentShell, pickShell, setAtomic } from '#lib/shell.svelte.ts';
	import { openSettings } from '#lib/settings.svelte.ts';

	let { inline = false }: { inline?: boolean } = $props();
	const shell = $derived(currentShell.value);
	const uid = $props.id(); // two pickers on the page (pad corner, landscape rail): separate radio groups
</script>

{#if inline}
	<fieldset>
		<legend>Controller colour</legend>
		<!-- Solid or Atomic (see-through) plastic, for the colours that come in both. -->
		<div class="plastic" role="group" aria-label="Plastic">
			<button type="button" aria-pressed={!currentShell.atomic} onclick={() => setAtomic(false)}>Solid</button>
			<button type="button" aria-pressed={currentShell.atomic} onclick={() => setAtomic(true)}>Atomic</button>
		</div>
		<div class="grid">
			{#each SHELLS.map((b) => variant(b, currentShell.atomic)) as s (s.id)}
				<label title={s.name}>
					<input type="radio" name="shell-{uid}" value={s.id} checked={s.id === shell.id} onchange={() => pickShell(s.id)} />
					<span class="swatch" style:background={s.shell}><span class="dot" style:background={s.ab}></span></span>
					<span class="sr-only">{s.name}</span>
				</label>
			{/each}
		</div>
		<p class="current">{shell.name}</p>
	</fieldset>
{:else}
	<span class="shells">
		<button
			type="button"
			class="trigger"
			aria-label="Controller colour: {shell.name}. Opens Settings"
			title="Controller colour: {shell.name}"
			onclick={() => openSettings('ui')}
		>
			<span class="swatch" style:background={shell.shell}></span>
		</button>
	</span>
{/if}

<style>
	.shells {
		position: relative;
		display: inline-block;
	}
	.trigger {
		display: block;
		padding: 0;
		border: none;
		background: none;
		cursor: pointer;
		border-radius: 50%;
	}
	.trigger:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
	.swatch {
		display: block;
		position: relative;
		width: 22px;
		height: 22px;
		border-radius: 50%;
		box-shadow:
			inset 0 0 0 1px rgb(0 0 0 / 0.25),
			0 0 0 2px rgb(255 255 255 / 0.6);
	}
	.dot {
		position: absolute;
		right: 3px;
		bottom: 3px;
		width: 7px;
		height: 7px;
		border-radius: 50%;
	}
	fieldset {
		margin: 0;
		padding: 0;
		border: none;
	}
	legend {
		float: left;
		width: 100%;
		margin-bottom: 8px;
		font-size: 11px;
		font-weight: 600;
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.plastic {
		clear: both;
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 2px;
		margin-bottom: 10px;
		padding: 2px;
		border-radius: 8px;
		background: rgb(127 127 127 / 0.15);
	}
	.plastic button {
		min-height: 28px;
		border: none;
		border-radius: 6px;
		background: transparent;
		color: var(--text);
		font: 600 12px var(--body-font);
		cursor: pointer;
	}
	.plastic button[aria-pressed='true'] {
		background: var(--accent);
		color: #1d1f1c;
	}
	.plastic button:focus-visible {
		outline: 2px solid var(--accent-text);
		outline-offset: 1px;
	}
	.grid {
		clear: both;
		display: grid;
		grid-template-columns: repeat(5, 30px);
		gap: 8px;
	}
	.grid label {
		position: relative;
		cursor: pointer;
	}
	.grid input {
		position: absolute;
		opacity: 0;
		inset: 0;
		margin: 0;
	}
	.grid .swatch {
		width: 30px;
		height: 30px;
	}
	.grid input:checked + .swatch {
		box-shadow:
			inset 0 0 0 1px rgb(0 0 0 / 0.25),
			0 0 0 3px var(--accent-text);
	}
	.grid input:focus-visible + .swatch {
		outline: 3px solid var(--accent-text);
		outline-offset: 3px;
	}
	.current {
		margin: 10px 0 0;
		font-size: 12px;
		color: var(--text);
	}
	.sr-only {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip: rect(0 0 0 0);
	}
</style>
