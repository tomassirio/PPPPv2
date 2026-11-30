<!-- The chat key's box (M unless changed): write one chat line or command (/pray, /roll ...) without leaving the panel
     you are on. Enter sends and closes (a command's answer for you stays open under the box), Esc closes; either way
     the keys go back to the game. Text only. -->
<script lang="ts">
	import { api, ApiError } from '#lib/api.ts';
	import { runCommand } from '#lib/chat/commands.ts';

	let dialog = $state<HTMLDialogElement>();
	let draft = $state('');
	let error = $state('');
	let reply = $state('');
	let sending = $state(false);

	export function open() {
		error = reply = '';
		dialog?.showModal();
	}

	async function send(e: SubmitEvent) {
		e.preventDefault();
		const text = draft.trim();
		if (!text || sending) return;
		sending = true;
		error = reply = '';
		try {
			if (text.startsWith('/')) reply = (await runCommand(text)) ?? '';
			else await api('POST', '/chat/messages', { text });
			draft = '';
			if (!reply) dialog?.close();
		} catch (err) {
			if (!(err instanceof ApiError)) error = 'Could not send. Check your connection.';
			else error = err.status === 429 ? 'Slow down: one message per second.' : err.detail;
		} finally {
			sending = false;
		}
	}
</script>

<dialog bind:this={dialog} class="quick" aria-label="Write a message" onclick={(e) => e.target === dialog && dialog?.close()}>
	<form onsubmit={send}>
		<label class="sr-only" for="quick-input">Message</label>
		<input id="quick-input" bind:value={draft} maxlength="300" placeholder="Message the group" autocomplete="off" readonly={sending} />
		<button class="send" disabled={sending || !draft.trim()}>Send</button>
	</form>
	{#if error}<p class="error" role="alert">{error}</p>{/if}
	{#if reply}<p class="reply" role="status">{reply}</p>{/if}
</dialog>

<style>
	.quick {
		width: min(520px, calc(100vw - 24px));
		margin: 18vh auto auto;
		padding: 8px;
		border: 1px solid var(--border-strong);
		border-radius: 26px;
		background: var(--panel);
		color: var(--text);
		box-shadow: 0 18px 50px rgb(0 0 0 / 0.45);
	}
	.quick::backdrop {
		background: rgb(8 11 13 / 0.45);
	}
	form {
		display: flex;
		gap: 6px;
		align-items: center;
	}
	input {
		flex: 1;
		min-width: 0;
		height: 40px;
		padding: 0 12px;
		border: none;
		background: transparent;
		color: var(--text);
		font-size: 15px;
	}
	input:focus-visible {
		outline: none;
	}
	.send {
		height: 40px;
		padding: 0 18px;
		border-radius: 999px;
		border: none;
		background: var(--accent);
		color: var(--ink);
		font-weight: 600;
		cursor: pointer;
	}
	.send:disabled {
		opacity: 0.5;
		cursor: default;
	}
	.send:focus-visible {
		outline: 2px solid var(--accent-text);
		outline-offset: 2px;
	}
	.reply {
		margin: 6px 12px 4px;
		font-size: 13px;
		color: var(--muted);
		white-space: pre-wrap;
	}
	.error {
		margin: 6px 12px 2px;
		font-size: 12px;
		color: var(--danger);
	}
</style>
