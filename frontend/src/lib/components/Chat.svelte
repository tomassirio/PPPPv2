<!-- CONTRACT: self-contained chat panel; only prop: onminimize (a "−" that hides it). Fills its container's height; the play page decides placement. -->
<script lang="ts">
	import { handlesOf, nameOf } from '#lib/pictures.svelte.ts';
	import { commandLine, EMOTES, FORMATS, isEmote, mentionAt, mentions, plainText } from '#lib/chat/bubble.ts';
	import { commands, runCommand, type Command } from '#lib/chat/commands.ts';
	import { suggest } from '#lib/chat/suggest.ts';
	import { board, watchBoard } from '#lib/board.svelte.ts';
	import Name from '#lib/components/Name.svelte';
	import { onMount, tick } from 'svelte';
	import { api, ApiError } from '../api';
	import { on } from '../events';
	import { config, feature } from '#lib/config.svelte.ts';
	import { session, isAdmin } from '../session.svelte';
	import {
		merge,
		remove,
		nameColor,
		REACTIONS,
		myReaction,
		setReactions,
		type ChatMessage
	} from '../chat/messages';

	// onminimize: a "−" in the header that hides the chat (admin watch).
	let { onminimize }: { onminimize?: () => void } = $props();

	const PAGE = 50;
	const MAX = $derived(config.chatMaxLength);

	let messages = $state<ChatMessage[]>([]);
	let hasMore = $state(true);
	let loadingOlder = $state(false);
	let draft = $state('');
	let sending = $state(false);
	let error = $state('');
	let note = $state('');
	let muteMinutes = $state(60);
	/** Message whose reaction choices are open, or null. */
	let picking = $state<string | null>(null);
	// The faces open under the message: scroll the list just enough to show them (the last message's sat below the fold).
	function reveal(node: HTMLElement, open: boolean) {
		const show = (on: boolean) =>
			on && requestAnimationFrame(() => node.scrollIntoView({ block: 'nearest', behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' }));
		show(open);
		return { update: show };
	}
	let list: HTMLUListElement;

	const admin = $derived(isAdmin(session.me));

	// Per-viewer preference: hide SYSTEM (and, for admins, ADMIN) lines so only people chatting show.
	let showSystem = $state(read() !== '0');
	function read() {
		try {
			return localStorage.getItem('chat.showSystem');
		} catch {
			return null;
		}
	}
	$effect(() => {
		try {
			localStorage.setItem('chat.showSystem', showSystem ? '1' : '0');
		} catch {
			// storage blocked: preference lasts this page only
		}
	});
	const isSystem = (m: ChatMessage) => m.kind === 'SYSTEM' || m.kind === 'ADMIN';
	// Emotes (formatted lines, ok, <3, :youlost: ...) play over the speaker's head; the list leaves them out unless
	// the reader turns them on, like system lines.
	let showEmotes = $state(readKey('chat.showEmotes') === '1');
	function readKey(key: string) {
		try {
			return localStorage.getItem(key);
		} catch {
			return null;
		}
	}
	$effect(() => {
		try {
			localStorage.setItem('chat.showEmotes', showEmotes ? '1' : '0');
		} catch {
			// storage blocked: preference lasts this page only
		}
	});
	const emote = (m: ChatMessage) => m.kind === 'USER' && isEmote(m.text);
	// Only admins see system lines and emotes in the list (and the switches for them); players only see people.
	const shown = $derived(
		messages.filter((m) => (admin && showSystem) || !isSystem(m)).filter((m) => (admin && showEmotes) || !emote(m))
	);

	const nearBottom = () => list.scrollHeight - list.scrollTop - list.clientHeight < 60;
	/** True while the reader sits at the bottom; only their own scrolling changes it. */
	let stick = true;
	const pin = () => {
		if (stick) list.scrollTop = list.scrollHeight;
	};

	// Toggling system messages or a deletion changes the content, not the box: pin again.
	$effect(() => {
		void shown.length;
		if (list) tick().then(pin);
	});

	function onScroll() {
		stick = nearBottom();
		if (list.scrollTop < 40) loadOlder();
	}

	/** Adds messages; follows the bottom unless the reader scrolled up. */
	// Lines only this browser has: a command's answer (LOCAL). Not stored: gone on reload. Their ids sort right after the newest line so far (stored ids carry the server's clock, not ours).
	let localSeq = 0;
	function local(m: Omit<ChatMessage, 'id' | 'name'>) {
		const newest = messages.at(-1)?.id.split('-')[0] ?? `${m.at}`;
		return add([{ ...m, id: `${newest}-${900_000_000 + ++localSeq}`, name: '' }]);
	}
	const isPrivate = (m: ChatMessage) => m.kind === 'LOCAL' || m.kind === 'HELP';
	// The Aa panel's command list (GET /chat/commands: admins see theirs too).
	let commandList = $state<Command[]>([]);
	onMount(() => {
		commands().then((c) => (commandList = c));
	});

	// Chat stays mounted on /play all session: an untrimmed list grew every message's sort and render until the game
	// slowed to a crawl. At the bottom only the newest KEEP stay; a reader scrolled up keeps what they loaded.
	const KEEP = 200;
	async function add(incoming: ChatMessage[]) {
		if (stick && messages.length + incoming.length > KEEP) hasMore = true; // trimmed: scrolling up loads them again
		messages = merge(messages, incoming, stick ? KEEP : Infinity);
		await tick();
		pin();
	}

	async function loadOlder() {
		if (loadingOlder || !hasMore || !messages.length) return;
		loadingOlder = true;
		try {
			const page = await api<ChatMessage[]>('GET', `/chat/messages?limit=${PAGE}&before=${messages[0].id}`);
			hasMore = page.length === PAGE;
			const before = list.scrollHeight;
			messages = merge(messages, page);
			await tick();
			list.scrollTop += list.scrollHeight - before; // keep the reader's place
		} catch (e) {
			error = e instanceof ApiError ? e.detail : 'Could not load older messages.';
		} finally {
			loadingOlder = false;
		}
	}

	onMount(() => {
		api<ChatMessage[]>('GET', `/chat/messages?limit=${PAGE}`)
			.then(async (page) => {
				hasMore = page.length === PAGE;
				messages = merge(messages, page);
				await tick();
				pin();
			})
			.catch(() => (error = 'Could not load chat history.'));
		// The page re-lays out (screen size, party box loading): stay on the newest line.
		const resized = new ResizeObserver(pin);
		resized.observe(list);
		const offs = [
			on('CHAT_MESSAGE', (m: ChatMessage) => add([m])),
			on('CHAT_DELETED', ({ id }: { id: string }) => (messages = remove(messages, id))),
			on('CHAT_REACTION', async ({ id, reactions }: { id: string; reactions: Record<string, string[]> }) => {
				messages = setReactions(messages, id, reactions);
				await tick();
				pin();
			}),
			on('CHAT_CLEARED', () => (messages = messages.filter((m) => !isSystem(m))))
		];
		return () => {
			offs.forEach((off) => off());
			resized.disconnect();
		};
	});

	// @ suggestions: the players whose nickname or username starts with what follows the @ by the cursor, playing ones
	// first (the scoreboard's rows, as the bubbles resolve mentions). ↑/↓ move, Tab or Enter picks, Esc closes them.
	$effect(() => watchBoard());
	// @mentions in a line: each @handle of a Pib in their name colour, as the bubbles over the game show them; a line
	// that tags the player is marked (.tagged).
	const handleUsers = $derived(new Map(board.rows.flatMap((r) => handlesOf(r.userId).map((h) => [h.toLowerCase(), r.userId] as const))));
	function pieces(text: string): { text: string; user?: string }[] {
		return plainText(text)
			.split(/((?<![\p{L}\p{N}])@[\p{L}\p{N}._-]+)/u)
			.map((p) => ({ text: p, user: p.startsWith('@') ? handleUsers.get(p.slice(1).replace(/[._-]+$/, '').toLowerCase()) : undefined }));
	}
	const tagsMe = (m: ChatMessage) => !!session.me && m.user !== session.me.id && mentions(m.text, handlesOf(session.me.id));
	let cursor = $state(0);
	let pick = $state(0);
	let closedAt = $state(-1); // the @ whose suggestions Esc closed
	const at = $derived(mentionAt(draft, cursor));
	const suggestions = $derived(!at || at.start === closedAt ? [] : suggest(at.query, session.me?.id));
	$effect(() => {
		void at?.start;
		pick = 0; // a new @ starts at the top
	});
	const track = (e: Event) => (cursor = (e.currentTarget as HTMLTextAreaElement).selectionStart);

	function choose(handle: string) {
		if (!at) return;
		const before = `${draft.slice(0, at.start)}@${handle} `;
		draft = before + draft.slice(cursor).replace(/^\S*\s?/, '');
		cursor = before.length;
		tick().then(() => {
			const box = document.getElementById('chat-input') as HTMLTextAreaElement | null;
			box?.focus();
			box?.setSelectionRange(before.length, before.length);
		});
	}

	// A format or emote from the help panel into the message: an emote replaces it (it only works alone).
	function insert(text: string, alone = false) {
		draft = alone ? text : draft ? `${draft.replace(/\s*$/, '')} ${text}` : text;
		queueMicrotask(() => document.getElementById('chat-input')?.focus());
	}

	async function send(e?: Event) {
		e?.preventDefault();
		const text = draft.trim();
		if (!text || sending) return;
		sending = true;
		error = note = '';
		// A command (lib/chat/commands.ts): what everyone sees comes back as CHAT_MESSAGE; an answer only for you
		// shows here as an "Only you" line.
		if (/^\/help\s*$/i.test(text)) {
			// The commands as a list you can click (the server would answer in plain text).
			draft = '';
			sending = false;
			stick = true;
			await local({ user: session.me?.id ?? '', text: '', kind: 'HELP', at: Date.now() });
			return;
		}
		if (text.startsWith('/')) {
			try {
				const reply = await runCommand(text);
				draft = '';
				stick = true;
				if (reply) await local({ user: session.me?.id ?? '', text: reply, kind: 'LOCAL', at: Date.now() });
			} catch (err) {
				if (!(err instanceof ApiError)) error = 'Could not send. Check your connection.';
				else if (err.status === 429) error = 'Slow down: one message per second.';
				else error = err.detail;
			} finally {
				sending = false;
			}
			return;
		}
		try {
			const m = await api<ChatMessage>('POST', '/chat/messages', { text });
			draft = '';
			stick = true; // your own message: always jump down
			await add([m]);
		} catch (err) {
			if (!(err instanceof ApiError)) error = 'Could not send. Check your connection.';
			else if (err.status === 429) error = 'Slow down: one message per second.';
			else error = err.detail;
		} finally {
			sending = false;
		}
	}

	// Enter sends, Esc leaves: either way the box lets go of the keyboard, so the game has the keys again. With @
	// suggestions open those keys work them instead. ↑ in an empty box brings back your last message.
	async function onKey(e: KeyboardEvent) {
		const box = e.currentTarget as HTMLTextAreaElement;
		if (suggestions.length && !e.isComposing) {
			const n = suggestions.length;
			if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
				e.preventDefault();
				pick = (pick + (e.key === 'ArrowDown' ? 1 : n - 1)) % n;
				return;
			}
			if (e.key === 'Tab' || (e.key === 'Enter' && !e.shiftKey)) {
				e.preventDefault();
				choose(suggestions[pick].handle);
				return;
			}
			if (e.key === 'Escape') {
				e.preventDefault();
				closedAt = at!.start;
				return;
			}
		}
		if (e.key === 'ArrowUp' && !draft) {
			const last = messages.findLast((m) => m.user === session.me?.id && m.kind === 'USER');
			if (last) {
				e.preventDefault();
				draft = last.text;
				tick().then(() => box.setSelectionRange(draft.length, draft.length));
			}
			return;
		}
		if (e.key === 'Escape') box.blur();
		else if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
			await send(e);
			if (!draft) box.blur(); // sent; a failed send keeps the text and the cursor
		}
	}

	async function del(m: ChatMessage) {
		try {
			await api('DELETE', `/admin/chat/messages/${encodeURIComponent(m.id)}`);
			messages = remove(messages, m.id);
		} catch (e) {
			error = e instanceof ApiError ? e.detail : 'Could not delete.';
		}
	}

	/** Picks a reaction, or takes yours back when you pick the one you already have. */
	async function react(m: ChatMessage, reaction: string) {
		picking = null;
		const undo = myReaction(m, session.me?.id) === reaction;
		const path = `/chat/messages/${encodeURIComponent(m.id)}/reaction`;
		try {
			const reactions = await api<Record<string, string[]>>(undo ? 'DELETE' : 'PUT', path, undo ? undefined : { reaction });
			messages = setReactions(messages, m.id, reactions);
			await tick();
			pin();
		} catch (e) {
			if (!(e instanceof ApiError)) error = 'Could not react. Check your connection.';
			else if (e.status === 429) error = 'Slow down a little.';
			else error = e.detail;
		}
	}

	async function mute(m: ChatMessage) {
		try {
			await api('POST', `/admin/users/${encodeURIComponent(m.user)}/mute`, { minutes: muteMinutes });
			error = '';
			note = `${nameOf(m.user)} muted for ${muteMinutes} min.`;
		} catch (e) {
			error = e instanceof ApiError ? e.detail : 'Could not mute.';
		}
	}

	/** "9 Nov, 11:46" in the viewer's locale. */
	const time = (at: number) =>
		new Date(at).toLocaleString([], { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
</script>

<!-- Keys typed or pressed anywhere in chat must never reach the game's keyboard controls. -->
<!-- svelte-ignore a11y_no_noninteractive_element_interactions -->
<section
	class="panel chat"
	aria-label="Chat"
	onkeydown={(e) => {
		e.stopPropagation();
		if (e.key === 'Escape') picking = null;
	}}
	onkeyup={(e) => e.stopPropagation()}
>
	<header class:split={!!onminimize}>
		{#if onminimize}
			<!-- Its own row: the title and the "−"; the admin switches wrap under it. -->
			<div class="top"><h2>Chat</h2><button type="button" class="minimize" aria-label="Hide chat" title="Hide chat" onclick={onminimize}>−</button></div>
		{:else}
			<h2>Chat</h2>
		{/if}
		{#if admin}
			<!-- Admins only: switch system lines and emotes into the list. -->
			<div class="filters" role="group" aria-label="Show in the list">
				<button type="button" class="filter" aria-pressed={showSystem} onclick={() => (showSystem = !showSystem)}>System</button>
				<button type="button" class="filter" aria-pressed={showEmotes} onclick={() => (showEmotes = !showEmotes)}>Emotes</button>
			</div>
			<label class="mute-pick">
				Mute for
				<select bind:value={muteMinutes}>
					<option value={5}>5 min</option>
					<option value={60}>1 hour</option>
					<option value={1440}>1 day</option>
				</select>
			</label>
		{/if}
	</header>

	<ul bind:this={list} onscroll={onScroll}>
		{#if hasMore && messages.length}
			<li class="older">
				<button type="button" onclick={loadOlder} disabled={loadingOlder}>
					{loadingOlder ? 'Loading…' : 'Load older messages'}
				</button>
			</li>
		{/if}
		{#each shown as m (m.id)}
			{@const system = isSystem(m)}
			{#if isPrivate(m)}
				<!-- Only this browser has it: an answer to your command. Text only. -->
				<li class="private">
					<div class="head">
						<span class="who grow">Only you</span>
						<time class="ts" datetime={new Date(m.at).toISOString()}>{time(m.at)}</time>
					</div>
					{#if m.kind === 'HELP'}
						<ul class="help-list" aria-label="Commands">
							{#each commandList as c (c.usage)}
								<li><button type="button" onclick={() => insert(`${c.usage.split(' ')[0]} `, true)}><code>{c.usage}</code><span>{c.about}</span></button></li>
							{/each}
						</ul>
					{:else}
						<p class="text body">{m.text}</p>
					{/if}
				</li>
			{:else}
			<li class:system class:mine={m.user === session.me?.id} class:tagged={!system && tagsMe(m)}>
				<!-- Name, react and time on one line; the message underneath. System lines keep their text on the first line. -->
				<div class="head">
					{#if system}<span class="sr-only">System: </span><span class="text grow">{m.text}</span>{:else}<span class="who grow" style:--name={nameColor(m.user)}><Name user={m.user} link /></span>{/if}
					{#if m.kind === 'ADMIN'}<span class="tag admin-only">admin only</span>{/if}
					{#if m.kind !== 'ADMIN'}
						<button
							type="button"
							class="react"
							class:open={picking === m.id}
							aria-expanded={picking === m.id}
							aria-label="React to {system ? 'system message' : `message from ${nameOf(m.user)}`}"
							title="React"
							onclick={() => (picking = picking === m.id ? null : m.id)}><img src={REACTIONS[0].src} alt="" /></button
						>
					{/if}
					<time class="ts" datetime={new Date(m.at).toISOString()}>{time(m.at)}</time>
				</div>
				{#if !system}
					{@const c = commandLine(m.text)}
					{#if c}<p class="text body cmd {c.kind}">{c.text}</p>
					{:else}<p class="text body">{#each pieces(m.text) as p, k (k)}{#if p.user}<b class="at" style:--name={nameColor(p.user)}>{p.text}</b>{:else}{p.text}{/if}{/each}</p>{/if}
				{/if}
				{#if admin && !system}
					<span class="mod">
						<button type="button" onclick={() => del(m)} aria-label="Delete message from {nameOf(m.user)}">Delete</button>
						{#if m.user !== session.me?.id}
							<button type="button" onclick={() => mute(m)} aria-label="Mute {nameOf(m.user)}">Mute</button>
						{/if}
					</span>
				{/if}
				{#if m.kind !== 'ADMIN' && (picking === m.id || Object.keys(m.reactions ?? {}).length)}
					{@const mine = myReaction(m, session.me?.id)}
					<div class="reactions" use:reveal={picking === m.id}>
						{#each REACTIONS as r (r.id)}
							{@const n = m.reactions?.[r.id]?.length ?? 0}
							{#if n || picking === m.id}
								<button
									type="button"
									class="reaction"
									aria-pressed={mine === r.id}
									aria-label="{r.label}{n ? `, ${n}` : ''}"
									title={r.label}
									onclick={() => react(m, r.id)}
								>
									<img src={r.src} alt="" />
									{#if n}<span class="n">{n}</span>{/if}
								</button>
							{/if}
						{/each}
					</div>
				{/if}
			</li>
			{/if}
		{/each}
	</ul>

	<form onsubmit={send}>
		<label for="chat-input" class="sr-only">Message</label>
		<textarea
			id="chat-input"
			rows="1"
			maxlength={MAX}
			placeholder="Message the group"
			bind:value={draft}
			onkeydown={onKey}
			oninput={track}
			onkeyup={track}
			onclick={track}
			role="combobox"
			aria-autocomplete="list"
			aria-expanded={suggestions.length > 0}
			aria-controls="chat-mentions"
			aria-activedescendant={suggestions.length ? `chat-mention-${pick}` : undefined}
			readonly={sending}
			aria-describedby="chat-count chat-error"
		></textarea>
		{#if suggestions.length}
			<ul id="chat-mentions" class="mentions" role="listbox" aria-label="Mention">
				{#each suggestions as s, i (s.id)}
					<li id="chat-mention-{i}" role="option" aria-selected={i === pick}>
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
		<!-- What can be typed: formats and emotes, on hover or focus; a pick goes into the message. -->
		<div class="help">
			<button type="button" class="help-btn" aria-label="Formats and emotes" aria-describedby="chat-help">Aa</button>
			<div id="chat-help" class="help-panel" role="tooltip">
				<p class="help-h">Formats</p>
				<ul>
					{#each FORMATS as f (f.example)}
						<li><button type="button" onclick={() => insert(f.insert)}><code>{f.example}</code><span>{f.label}</span></button></li>
					{/each}
				</ul>
				{#if commandList.length}
					<p class="help-h">Commands</p>
					<ul class="commands">
						{#each commandList as c (c.usage)}
							<li><button type="button" onclick={() => insert(`${c.usage.split(' ')[0]} `, true)}><code>{c.usage}</code><span>{c.about}</span></button></li>
						{/each}
					</ul>
				{/if}
				<p class="help-h">Emotes <span>(sent alone: over your head on the screen)</span></p>
				<ul class="emotes">
					{#each EMOTES as e (e.example)}
						<li><button type="button" onclick={() => insert(e.example, true)}><code>{e.example}</code><span>{e.shows}</span></button></li>
					{/each}
				</ul>
			</div>
		</div>
		{#if feature('prayers')}<button type="button" class="help-btn pray" aria-label="Pray to god" title="Pray to god (/pray)" onclick={() => insert(/^\/pray\b/i.test(draft) ? draft : '/pray ', true)}>🙏</button>{/if}
		<button type="submit" class="send" disabled={sending || !draft.trim()}>Send</button>
	</form>
	<div class="foot">
		<p id="chat-error" class:error={!!error} role="status">{error || note}</p>
		<!-- Only near the limit: an empty "0/300" under every box is noise. -->
		<span id="chat-count" class="count" class:full={draft.length >= MAX} class:hidden={draft.length < MAX - 50}>{draft.length}/{MAX}</span>
	</div>
</section>

<style>
	/* The panel spans the message row (the form), so it stays inside the chat card. */
	form {
		position: relative;
	}
	/* @ suggestions, just above the message box. */
	.mentions {
		position: absolute;
		left: 8px;
		right: 8px;
		bottom: calc(100% + 6px);
		z-index: 5;
		margin: 0;
		padding: 4px;
		list-style: none;
		background: var(--panel);
		border: 1px solid var(--border-strong);
		border-radius: 12px;
		box-shadow: 0 8px 24px rgb(0 0 0 / 0.35);
	}
	.mentions button {
		display: flex;
		align-items: center;
		gap: 8px;
		width: 100%;
		padding: 6px 10px;
		border: 0;
		border-radius: 8px;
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
	.mentions .who {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.mentions .handle {
		margin-left: auto;
		color: var(--muted);
		font-size: 12px;
	}
	.help {
		align-self: stretch;
		display: flex;
	}
	.help-btn {
		min-width: 36px;
		height: 36px;
		padding: 0 8px;
		border: none;
		border-radius: 999px;
		background: transparent;
		color: var(--muted);
		font: 700 14px var(--body-font);
		cursor: help;
	}
	.pray {
		cursor: pointer;
	}
	.help-panel {
		position: absolute;
		bottom: calc(100% + 8px);
		left: 0;
		right: 0;
		z-index: 30;
		max-height: 60vh;
		overflow-y: auto;
		padding: 10px 12px;
		border: 1px solid var(--border);
		border-radius: 12px;
		background: var(--panel);
		box-shadow: 0 10px 30px rgb(0 0 0 / 0.35);
		visibility: hidden;
		opacity: 0;
		translate: 0 4px;
		transition:
			opacity 0.12s,
			translate 0.12s,
			visibility 0.12s;
	}
	/* Shown while hovered or focused (keyboard: Tab to "Aa", then into the list; a tap on touch screens). */
	.help:hover .help-panel,
	.help:focus-within .help-panel {
		visibility: visible;
		opacity: 1;
		translate: 0 0;
	}
	.help-h {
		margin: 6px 0 4px;
		font-size: 11px;
		font-weight: 800;
		text-transform: uppercase;
		letter-spacing: 0.06em;
		color: var(--muted);
	}
	.help-h span {
		text-transform: none;
		font-weight: 500;
		letter-spacing: 0;
	}
	.help-panel ul {
		margin: 0;
		padding: 0;
		list-style: none;
		display: grid;
		gap: 2px;
	}
	.help-panel ul.emotes {
		grid-template-columns: 1fr 1fr;
	}
	.help-panel li button {
		width: 100%;
		height: auto;
		min-height: 0;
		line-height: 1.3;
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
		padding: 4px 6px;
		border: none;
		border-radius: 6px;
		background: transparent;
		color: var(--text);
		font: 13px var(--body-font);
		text-align: left;
		cursor: pointer;
	}
	.help-panel li button:hover,
	.help-panel li button:focus-visible {
		background: color-mix(in srgb, var(--muted) 14%, transparent);
	}
	.help-panel code {
		font: 12px ui-monospace, monospace;
		color: var(--accent-text);
	}
	.help-panel li span {
		color: var(--muted);
		font-size: 12px;
	}
	@media (prefers-reduced-motion: reduce) {
		.help-panel {
			transition: none;
		}
	}
	.chat {
		height: 100%;
		min-height: 0;
		box-sizing: border-box;
		padding: 20px;
		display: flex;
		flex-direction: column;
		gap: 14px;
	}
	header {
		flex: none; /* the list below takes the squeeze, not the header */
		display: flex;
		align-items: center;
		gap: 12px;
		min-height: 28px;
	}
	header.split {
		flex-wrap: wrap;
		row-gap: 8px;
	}
	.split .filters {
		margin-left: 0;
	}
	.split .mute-pick {
		margin-left: auto;
	}
	.top {
		flex-basis: 100%;
		display: flex;
		align-items: center;
		justify-content: space-between;
	}
	.minimize {
		flex: none;
		width: 28px;
		height: 28px;
		border: 1px solid var(--border-strong);
		border-radius: 8px;
		background: transparent;
		color: var(--text);
		font-size: 18px;
		line-height: 1;
		cursor: pointer;
	}
	.minimize:hover {
		border-color: var(--accent-text);
	}
	h2 {
		margin: 0;
		font-size: 12px;
		font-weight: 600;
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.filters {
		margin-left: auto;
		display: flex;
		gap: 4px;
	}
	.filter {
		height: 26px;
		padding: 0 10px;
		border-radius: 999px;
		border: 1px solid var(--border);
		background: none;
		color: var(--muted);
		font: inherit;
		font-size: 12px;
		font-weight: 600;
		cursor: pointer;
	}
	.filter[aria-pressed='true'] {
		border-color: var(--accent-text);
		background: var(--accent-tint);
		color: var(--accent-text);
	}
	.filter:focus-visible {
		outline: 2px solid var(--accent-text);
		outline-offset: 2px;
	}
	/* First in the line but floated right, so long messages wrap under it. */
	.head {
		display: flex;
		align-items: center;
		gap: 6px;
		min-width: 0;
	}
	.grow {
		flex: 1;
		min-width: 0;
	}
	.body {
		margin: 2px 0 0;
	}
	.ts {
		flex: none;
		line-height: 20px;
		font-size: 11px;
		font-style: normal;
		font-variant-numeric: tabular-nums;
		color: var(--muted);
	}
	.mute-pick {
		white-space: nowrap;
		display: flex;
		align-items: center;
		gap: 6px;
		font-size: 12px;
		color: var(--muted);
	}
	.mute-pick select {
		padding: 3px 6px;
	}
	select,
	textarea {
		background: var(--bg);
		border: 1px solid var(--border-strong);
		border-radius: 8px;
		color: var(--text);
		font: inherit;
	}
	ul {
		margin: 0;
		padding: 0;
		list-style: none;
		display: flex;
		flex-direction: column;
		gap: 12px;
		flex: 1 1 auto;
		min-height: 0;
		overflow-y: auto;
	}
	li {
		position: relative; /* anchors the screen-reader-only "System:" inside the scrolled list */
		font-size: 14px;
		line-height: 20px;
		overflow-wrap: anywhere;
	}
	.text {
		white-space: pre-wrap;
	}
	.who {
		font-weight: 700;
		color: color-mix(in oklab, var(--name, var(--text)), var(--text) var(--name-dim));
	}
	/* Status lines, quieter than people's messages: smaller, muted, italic, a touch of indent. */
	.system {
		padding-left: 10px;
		font-size: 13px;
		color: var(--muted);
		font-style: italic;
	}
	.admin-only {
		font-style: normal;
		margin-right: 4px;
	}
	.mine {
		border-left: 2px solid var(--accent-text);
		padding-left: 8px;
	}
	/* A line that tags the player: an accent bar and a light tint. */
	/* Lines only you see: a command's answer. */
	.private {
		border-left: 2px dashed var(--border-strong);
		padding-left: 8px;
	}
	.private .who {
		font-size: 12px;
		color: var(--muted);
	}
	.private .text {
		font-size: 13px;
		color: var(--muted);
	}
	/* /help: one command a row, click one to start typing it. */
	.help-list {
		margin: 4px 0 0;
		padding: 0;
		list-style: none;
		display: grid;
		gap: 2px;
	}
	.help-list button {
		display: flex;
		flex-direction: column; /* the command over what it does: the chat column is narrow */
		gap: 1px;
		align-items: flex-start;
		width: 100%;
		padding: 4px 6px;
		border: 0;
		border-radius: 6px;
		background: transparent;
		color: var(--text);
		font-size: 13px;
		text-align: left;
		cursor: pointer;
	}
	.help-list button:hover,
	.help-list button:focus-visible {
		background: color-mix(in srgb, var(--text) 10%, transparent);
	}
	.help-list code {
		flex: none;
		color: var(--accent-text);
	}
	.help-list span {
		color: var(--muted);
	}
	/* An admin's /announce stands out. */
	.cmd.announce {
		padding: 6px 10px;
		border-radius: 8px;
		background: color-mix(in oklab, var(--accent) 18%, transparent);
		font-weight: 700;
	}
	.tagged {
		border-left: 3px solid var(--accent);
		padding-left: 8px;
		background: color-mix(in oklab, var(--accent) 12%, transparent);
		border-radius: 0 6px 6px 0;
	}
	.at {
		color: color-mix(in oklab, var(--name, var(--text)), var(--text) var(--name-dim));
	}
	.tag {
		font-size: 11px;
		padding: 0 5px;
		border-radius: 4px;
		border: 1px solid var(--border);
		color: var(--muted);
		vertical-align: 1px;
	}
	.older {
		text-align: center;
	}
	.older button,
	.mod button {
		background: none;
		border: none;
		color: var(--muted);
		font-size: 12px;
		padding: 2px 4px;
		text-decoration: underline;
	}
	/* React: a greyed Pikachu left of the time on every line's first row; full colour on hover, focus or while open. */
	.react {
		flex: none;
		display: grid;
		place-items: center;
		width: 24px;
		height: 20px;
		padding: 0;
		background: none;
		border: none;
		border-radius: 6px;
	}
	.react img {
		width: 18px;
		height: 18px;
		filter: grayscale(1);
		opacity: 0.45;
	}
	.react:hover img,
	.react:focus-visible img,
	.react.open img {
		filter: none;
		opacity: 1;
	}
	.reactions {
		display: flex;
		flex-wrap: wrap;
		gap: 4px;
		margin-top: 4px;
		font-style: normal;
	}
	.reaction {
		display: inline-flex;
		align-items: center;
		gap: 2px;
		height: 28px;
		padding: 0 8px 0 4px;
		border-radius: 15px;
		border: 1px solid var(--border);
		background: var(--bg);
		color: var(--text);
		font-size: 12px;
		font-variant-numeric: tabular-nums;
	}
	.reaction[aria-pressed='true'] {
		border-color: var(--accent-text);
		background: color-mix(in oklab, var(--accent-text) 15%, var(--bg));
	}
	.reaction img {
		width: 22px;
		height: 22px;
	}
	.reaction .n {
		min-width: 1ch;
		line-height: 1;
	}
	.mod button:hover {
		color: var(--danger);
	}
	/* One rounded field: the text grows with what is typed (up to ~5 lines), "Aa" and Send sit inside it. */
	form {
		display: flex;
		gap: 4px;
		align-items: flex-end;
		padding: 4px 4px 4px 14px;
		background: var(--bg);
		border: 1px solid var(--border-strong);
		border-radius: 22px;
	}
	form:focus-within {
		border-color: var(--accent-text);
	}
	textarea {
		flex: 1 1 auto;
		min-width: 0;
		min-height: 36px;
		max-height: 120px;
		box-sizing: border-box;
		padding: 8px 0;
		border: none;
		border-radius: 0;
		background: transparent;
		font-size: 14px;
		line-height: 20px;
		resize: none;
		field-sizing: content;
	}
	textarea:focus-visible {
		outline: none; /* the field's border shows focus */
	}
	.help-btn:hover {
		color: var(--text);
		background: color-mix(in srgb, var(--muted) 14%, transparent);
	}
	.send {
		height: 36px;
		padding: 0 16px;
		border-radius: 999px;
		border: none;
		background: var(--accent);
		color: var(--ink);
		font-weight: 600;
		font-size: 14px;
	}
	.send:disabled {
		opacity: 0.5;
		cursor: default;
	}
	button:focus-visible,
	select:focus-visible {
		outline: 2px solid var(--accent-text);
		outline-offset: 2px;
	}
	.foot {
		display: flex;
		justify-content: space-between;
		gap: 8px;
		font-size: 12px;
		line-height: 17px;
		margin-top: -8px;
	}
	.foot p {
		margin: 0;
		color: var(--muted);
	}
	.foot p.error {
		color: var(--danger);
	}
	.count {
		color: var(--muted);
		font-variant-numeric: tabular-nums;
	}
	.count.hidden {
		visibility: hidden;
	}
	.count.full {
		color: var(--danger);
	}
	.sr-only {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip: rect(0 0 0 0);
		white-space: nowrap;
	}
	/* Phones: the send button and the checkbox in the player's plate colour (set on the play page). */
	@media (max-width: 760px), (orientation: landscape) and (max-height: 520px) {
		.filter[aria-pressed='true'] {
			border-color: var(--plate, var(--accent-text));
			color: var(--plate, var(--accent-text));
		}
		.send {
			background: var(--plate, var(--accent));
			color: var(--plate-ink, var(--ink));
		}
	}
</style>
