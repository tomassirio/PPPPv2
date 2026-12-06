<!-- /terminal: signs in the terminal client (tui/, `pppp login`). The terminal shows a code (and opens this page with
     ?code=); approving it here gives that terminal a token for this account (backend TerminalLogins). Not signed in:
     sign in first, then open the link from the terminal again. -->
<script lang="ts">
	import { api, ApiError } from '#lib/api.ts';
	import { config, title } from '#lib/config.svelte.ts';
	import { loadMe, session, SIGN_IN } from '#lib/session.svelte.ts';

	let code = $state(new URLSearchParams(location.search).get('code') ?? '');
	let step = $state<'idle' | 'sending' | 'done'>('idle');
	let error = $state('');

	$effect(() => {
		loadMe().catch(() => (error = "Couldn't load your session. The server may be restarting."));
	});

	async function approve(e: SubmitEvent) {
		e.preventDefault();
		step = 'sending';
		error = '';
		try {
			await api('POST', '/terminal/approve', { code });
			step = 'done';
		} catch (err) {
			step = 'idle';
			error = err instanceof ApiError ? err.detail : 'Something went wrong. Try again.';
		}
	}
</script>

<svelte:head><title>{title('Terminal sign-in')}</title></svelte:head>

<main>
	<h1>Sign in a terminal</h1>
	{#if !session.loaded}
		<p class="muted">Loading…</p>
	{:else if !session.me}
		<p>Sign in to {config.brand.name} first, then open the link from your terminal again.</p>
		<a class="button" href={SIGN_IN}>Sign in</a>
	{:else if step === 'done'}
		<p class="ok" role="status">Done. Your terminal is signed in as <b>{session.me.name}</b>. You can close this page.</p>
	{:else}
		<p>Type the code your terminal shows. It will play as <b>{session.me.name}</b>, with your game and save.</p>
		<p class="muted">Only enter a code from a terminal you are using yourself.</p>
		<form onsubmit={approve}>
			<label for="code">Code</label>
			<input id="code" bind:value={code} placeholder="ABCD-1234" autocomplete="off" autocapitalize="characters" spellcheck="false" required />
			<button type="submit" disabled={step === 'sending'}>Sign in the terminal</button>
		</form>
	{/if}
	{#if error}<p class="error" role="alert">{error}</p>{/if}
</main>

<style>
	main {
		max-width: 28rem;
		margin: 12vh auto 0;
		padding: 0 16px;
		color: var(--text);
	}
	h1 {
		font-size: 1.5rem;
		margin: 0 0 12px;
	}
	.muted {
		color: var(--muted);
		font-size: 0.9rem;
	}
	form {
		display: grid;
		gap: 8px;
		margin-top: 16px;
	}
	label {
		font-weight: 600;
		font-size: 0.85rem;
	}
	input {
		font: 600 1.4rem/1.2 ui-monospace, Menlo, monospace;
		letter-spacing: 0.12em;
		text-transform: uppercase;
		padding: 10px 12px;
		border: 1px solid var(--border-strong);
		border-radius: 8px;
		background: var(--panel);
		color: var(--text);
	}
	button,
	.button {
		display: inline-block;
		padding: 10px 14px;
		border: 0;
		border-radius: 8px;
		background: var(--accent);
		color: var(--ink);
		font-weight: 600;
		text-decoration: none;
		cursor: pointer;
	}
	button:disabled {
		opacity: 0.6;
	}
	input:focus-visible,
	button:focus-visible,
	.button:focus-visible {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	.ok {
		color: var(--hp-ok);
	}
	.error {
		color: var(--danger);
	}
</style>
