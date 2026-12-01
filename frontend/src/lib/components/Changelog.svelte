<!-- What's new: every release in CHANGELOG (lib/changelog.svelte.ts), newest first, the one running here marked. Opened
     from the version line at the foot of the account menu. -->
<script lang="ts">
	import { config } from '#lib/config.svelte.ts';
	import { CHANGELOG, changelog } from '#lib/changelog.svelte.ts';

	let dialog = $state<HTMLDialogElement>();
	$effect(() => {
		if (changelog.open && !dialog?.open) {
			dialog?.showModal();
			dialog?.focus();
		}
		if (!changelog.open && dialog?.open) dialog.close();
	});
	const day = (d: string) => new Date(d + 'T12:00:00').toLocaleDateString([], { day: 'numeric', month: 'short', year: 'numeric' });
</script>

<dialog class="changelog" bind:this={dialog} tabindex="-1" aria-labelledby="changelog-h" onclose={() => (changelog.open = false)} onclick={(e) => e.target === dialog && dialog?.close()}>
	<header>
		<div>
			<p class="kicker">{config.brand.name} changelog</p>
			<h2 id="changelog-h" class="pixel">What's new</h2>
		</div>
		<button type="button" class="close" aria-label="Close" onclick={() => dialog?.close()}>
			<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
		</button>
	</header>
	<ol>
		{#each CHANGELOG as r, i (r.version)}
			<li class:latest={i === 0}>
				<span class="dot" aria-hidden="true"></span>
				<div class="head">
					<b class="tag">v{r.version}</b>
					{#if r.version === __APP_VERSION__}<span class="here">You're on this one</span>{/if}
					<span class="date">{day(r.date)}</span>
				</div>
				<ul>
					{#each r.items as item, i (i)}<li>{item}</li>{/each}
				</ul>
			</li>
		{/each}
	</ol>
</dialog>

<style>
	/* .changelog in front: the admin page's generic h2/ul rules must not reshape it. */
	dialog {
		position: fixed;
		inset: 0;
		margin: auto;
		width: min(540px, calc(100vw - 24px));
		max-height: calc(100dvh - 32px);
		overflow-y: auto;
		padding: 0;
		border: 1px solid color-mix(in srgb, var(--accent) 50%, var(--border));
		border-radius: 18px;
		background: var(--panel);
		color: var(--text);
		box-shadow: 0 20px 60px rgb(0 0 0 / 0.45);
		text-align: left;
	}
	dialog:not([open]) {
		display: none;
	}
	dialog:focus {
		outline: none;
	}
	dialog::backdrop {
		background: rgb(8 11 13 / 0.6);
		backdrop-filter: blur(2px);
	}
	.changelog header {
		position: sticky;
		top: 0;
		z-index: 1;
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 12px;
		padding: 20px 20px 16px;
		background:
			radial-gradient(120% 160% at 0% 0%, color-mix(in srgb, var(--accent) 26%, transparent), transparent 60%),
			var(--panel);
		border-bottom: 1px solid var(--border);
	}
	.kicker {
		margin: 0 0 6px;
		color: var(--accent-text);
		font-size: 11px;
		font-weight: 800;
		letter-spacing: 0.14em;
		text-transform: uppercase;
	}
	.changelog h2 {
		margin: 0;
		font-size: 18px;
		line-height: 1.2;
		color: var(--text);
	}
	.close {
		flex: none;
		display: grid;
		place-items: center;
		width: 34px;
		height: 34px;
		padding: 0;
		border: 1px solid var(--border);
		border-radius: 50%;
		background: var(--panel);
		color: var(--text);
		cursor: pointer;
	}
	/* A timeline: a dot per release on a line down the left. */
	.changelog ol {
		position: relative;
		margin: 0;
		padding: 18px 20px 20px 44px;
		list-style: none;
	}
	.changelog ol::before {
		content: '';
		position: absolute;
		top: 30px;
		bottom: 30px;
		left: 24px;
		width: 2px;
		background: var(--border);
	}
	.changelog ol > li {
		position: relative;
		padding: 0 0 22px;
	}
	.changelog ol > li:last-child {
		padding-bottom: 0;
	}
	.dot {
		position: absolute;
		top: 4px;
		left: -26px;
		width: 12px;
		height: 12px;
		border-radius: 50%;
		background: var(--panel);
		border: 2px solid var(--border-strong);
	}
	.latest .dot {
		background: var(--accent);
		border-color: var(--accent);
		box-shadow: 0 0 0 4px color-mix(in srgb, var(--accent) 25%, transparent);
	}
	.head {
		display: flex;
		align-items: center;
		flex-wrap: wrap;
		gap: 8px;
	}
	.tag {
		padding: 2px 10px;
		border-radius: 999px;
		border: 1px solid var(--border-strong);
		font-size: 13px;
		font-weight: 800;
		font-variant-numeric: tabular-nums;
	}
	.latest .tag {
		border-color: var(--accent);
		background: var(--accent);
		color: var(--ink, #1a1a1a);
	}
	.here {
		padding: 2px 8px;
		border-radius: 999px;
		background: color-mix(in srgb, var(--accent) 16%, transparent);
		color: var(--accent-text);
		font-size: 11px;
		font-weight: 700;
	}
	.date {
		margin-left: auto;
		color: var(--muted);
		font-size: 12px;
	}
	.changelog ul {
		margin: 10px 0 0;
		padding: 12px 14px;
		list-style: none;
		display: flex;
		flex-direction: column;
		gap: 8px;
		border: 1px solid var(--border);
		border-radius: 12px;
		background: color-mix(in srgb, var(--muted) 6%, transparent);
		font-size: 14px;
		line-height: 1.45;
	}
	.latest ul {
		border-color: color-mix(in srgb, var(--accent) 40%, var(--border));
	}
	.changelog ul li {
		position: relative;
		padding-left: 16px;
	}
	.changelog ul li::before {
		content: '';
		position: absolute;
		top: 0.6em;
		left: 2px;
		width: 6px;
		height: 6px;
		border-radius: 2px;
		background: var(--accent);
		rotate: 45deg;
	}
	button:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
</style>
