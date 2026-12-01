<!-- The chat key's box (M unless changed): write one chat line or command (/pray, /roll ...) without leaving the panel
     you are on. Enter sends and closes (a command's answer for you stays open under the box), Esc closes; either way
     the keys go back to the game. Text only. -->
<script lang="ts">
	import { api, ApiError } from '#lib/api.ts';
	import { commands, runCommand, type Command } from '#lib/chat/commands.ts';
	import { mentionAt } from '#lib/chat/bubble.ts';
	import { suggest } from '#lib/chat/suggest.ts';
	import { watchBoard } from '#lib/board.svelte.ts';
	import { nameOf } from '#lib/pictures.svelte.ts';
	import { config } from '#lib/config.svelte.ts';
	import { session } from '#lib/session.svelte.ts';
	import { tick } from 'svelte';

	let dialog = $state<HTMLDialogElement>();
	let draft = $state('');
	let error = $state('');
	let reply = $state('');
	let help = $state<Command[]>([]); // /help: the commands, click one to start typing it
	let sending = $state(false);

	// @ suggestions, as in Chat: ↑/↓ move, Tab or Enter picks, Esc closes them (a second Esc closes the box).
	$effect(() => watchBoard());
	let input = $state<HTMLInputElement>();
	let cursor = $state(0);
	let pick = $state(0);
	let closedAt = $state(-1);
	const at = $derived(mentionAt(draft, cursor));
	const suggestions = $derived(!at || at.start === closedAt ? [] : suggest(at.query, session.me?.id));
	$effect(() => {
		void at?.start;
		pick = 0;
	});
	const track = () => (cursor = input?.selectionStart ?? draft.length);
	function choose(handle: string) {
		if (!at) return;
		const before = `${draft.slice(0, at.start)}@${handle} `;
		draft = before + draft.slice(cursor).replace(/^\S*\s?/, '');
		cursor = before.length;
		tick().then(() => input?.setSelectionRange(before.length, before.length));
	}
	function onkeydown(e: KeyboardEvent) {
		if (!suggestions.length || e.isComposing) return;
		const n = suggestions.length;
		if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
			e.preventDefault();
			pick = (pick + (e.key === 'ArrowDown' ? 1 : n - 1)) % n;
		} else if (e.key === 'Tab' || e.key === 'Enter') {
			e.preventDefault();
			choose(suggestions[pick].handle);
		} else if (e.key === 'Escape') {
			e.preventDefault(); // the list closes, not the box
			closedAt = at!.start;
		}
	}

	export function open() {
		error = reply = '';
		help = [];
		dialog?.showModal();
	}

	async function send(e: SubmitEvent) {
		e.preventDefault();
		const text = draft.trim();
		if (!text || sending) return;
		error = reply = '';
		help = [];
		if (/^\/help\s*$/i.test(text)) {
			help = await commands();
			draft = '';
			return;
		}
		sending = true;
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
		<input
			id="quick-input"
			bind:this={input}
			bind:value={draft}
			maxlength={config.chatMaxLength}
			placeholder="Message the group"
			autocomplete="off"
			readonly={sending}
			role="combobox"
			aria-autocomplete="list"
			aria-expanded={suggestions.length > 0}
			aria-controls="quick-mentions"
			aria-activedescendant={suggestions.length ? `quick-mention-${pick}` : undefined}
			{onkeydown}
			oninput={track}
			onkeyup={track}
			onclick={track}
		/>
		<button class="send" disabled={sending || !draft.trim()}>Send</button>
	</form>
	{#if suggestions.length}
		<ul id="quick-mentions" class="mentions" role="listbox" aria-label="Mention">
			{#each suggestions as s, i (s.id)}
				<li id="quick-mention-{i}" role="option" aria-selected={i === pick}>
					<!-- mousedown: the box keeps focus (and the cursor) -->
					<button type="button" tabindex="-1" onmousedown={(e) => e.preventDefault()} onclick={() => choose(s.handle)}>
						<span class="dot" class:on={s.online} aria-hidden="true"></span>
						<span class="who">{nameOf(s.id)}</span>
						<span class="handle">@{s.handle}</span>
					</button>
				</li>
			{/each}
		</ul>
	{/if}
	{#if error}<p class="error" role="alert">{error}</p>{/if}
	{#if reply}<p class="reply" role="status">{reply}</p>{/if}
	{#if help.length}
		<ul class="help" aria-label="Commands">
			{#each help as c (c.usage)}
				<li>
					<button type="button" onclick={() => ((draft = `${c.usage.split(' ')[0]} `), (help = []), input?.focus())}><code>{c.usage}</code><span>{c.about}</span></button>
				</li>
			{/each}
		</ul>
	{/if}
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
	.mentions {
		margin: 6px 0 0;
		padding: 0;
		list-style: none;
	}
	.mentions button {
		display: flex;
		align-items: center;
		gap: 8px;
		width: 100%;
		padding: 6px 12px;
		border: 0;
		border-radius: 14px;
		background: transparent;
		color: var(--text);
		font: inherit;
		font-size: 14px;
		text-align: left;
		cursor: pointer;
	}
	.mentions [aria-selected='true'] button,
	.mentions button:hover {
		background: color-mix(in srgb, var(--text) 10%, transparent);
	}
	.mentions .dot {
		width: 8px;
		height: 8px;
		border-radius: 50%;
		flex: none;
		background: var(--muted);
	}
	.mentions .dot.on {
		background: #4cc26a;
	}
	.mentions .handle {
		margin-left: auto;
		color: var(--muted);
		font-size: 12px;
	}
	.help {
		margin: 6px 0 2px;
		padding: 0;
		list-style: none;
	}
	.help button {
		display: flex;
		gap: 10px;
		align-items: baseline;
		width: 100%;
		padding: 5px 12px;
		border: 0;
		border-radius: 14px;
		background: transparent;
		color: var(--text);
		font-size: 13px;
		text-align: left;
		cursor: pointer;
	}
	.help button:hover,
	.help button:focus-visible {
		background: color-mix(in srgb, var(--text) 10%, transparent);
	}
	.help code {
		flex: none;
		color: var(--accent-text);
	}
	.help span {
		color: var(--muted);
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
