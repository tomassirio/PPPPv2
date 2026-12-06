<!-- Admins, on every page: each Pib's prayer (PRAYER) as a gold card in the top-right corner until dismissed, with
     a soft chime (unless their sound is off) and a buzz on phones. Answer opens a box right there that sends a god
     message (POST /admin/players/{id}/god-message); Open goes to their admin page. The newest four stay. Text only. -->
<script lang="ts">
	import { buzz } from '#lib/buzz.svelte.ts';
	import { fly } from 'svelte/transition';
	import { api, ApiError } from '#lib/api.ts';
	import { loadPrefs } from '#lib/audio.ts';
	import { on } from '#lib/events.ts';
	import { nameOf, needPicture, pictures } from '#lib/pictures.svelte.ts';
	import { isAdmin, session } from '#lib/session.svelte.ts';

	type Alert = { user: string; text: string; at: number; answering: boolean; reply: string; note: string; sent: boolean };
	let alerts = $state<Alert[]>([]);
	const still = typeof matchMedia !== 'undefined' && matchMedia('(prefers-reduced-motion: reduce)').matches;

	$effect(() => {
		if (!isAdmin(session.me)) return;
		return on('PRAYER', (p: { user: string; text: string; at: number }) => {
			if (p.user === session.me?.id || alerts.some((a) => a.user === p.user && a.at === p.at)) return;
			needPicture(p.user);
			alerts = [{ ...p, answering: false, reply: '', note: '', sent: false }, ...alerts].slice(0, 4);
			chime();
			buzz([20, 60, 20]);
		});
	});

	// Two soft bell tones, rising.
	function chime() {
		if (!loadPrefs().on) return;
		try {
			const ctx = new AudioContext();
			[659.25, 987.77].forEach((f, i) => {
				const o = ctx.createOscillator();
				const g = ctx.createGain();
				const t = ctx.currentTime + i * 0.16;
				o.type = 'sine';
				o.frequency.value = f;
				g.gain.setValueAtTime(0, t);
				g.gain.linearRampToValueAtTime(0.12, t + 0.02);
				g.gain.exponentialRampToValueAtTime(0.0001, t + 1.1);
				o.connect(g).connect(ctx.destination);
				o.start(t);
				o.stop(t + 1.2);
			});
			setTimeout(() => ctx.close(), 1600);
		} catch {
			// no audio: the card is enough
		}
	}

	const dismiss = (a: Alert) => (alerts = alerts.filter((x) => x !== a));
	const ago = (at: number) => {
		const m = Math.floor((Date.now() - at) / 60_000);
		return m < 1 ? 'just now' : `${m} min ago`;
	};

	async function answer(e: SubmitEvent, a: Alert) {
		e.preventDefault();
		const text = a.reply.trim();
		if (!text) return;
		a.note = '';
		try {
			await api('POST', `/admin/players/${encodeURIComponent(a.user)}/god-message`, { text });
			a.sent = true;
			a.answering = false;
			setTimeout(() => dismiss(a), 2500);
		} catch (err) {
			a.note = err instanceof ApiError ? (err.status === 409 ? 'They have no tab open right now.' : err.detail) : 'Could not send.';
		}
	}
</script>

{#if alerts.length}
	<section class="stack" aria-label="Prayers" aria-live="polite">
		{#each alerts as a (a.user + a.at)}
			<article class="card" in:fly={{ x: 40, duration: still ? 0 : 320 }} out:fly={{ x: 40, duration: still ? 0 : 200 }}>
				<header>
					<span class="pic" aria-hidden="true">
						{#if pictures.byUser[a.user]}<img src={pictures.byUser[a.user]} alt="" />{:else}🙏{/if}
					</span>
					<span class="who">
						<span class="kicker">🙏 A prayer · {ago(a.at)}</span>
						<b>{nameOf(a.user)}</b>
					</span>
					<button type="button" class="x" aria-label="Dismiss" onclick={() => dismiss(a)}>×</button>
				</header>
				<p class="text">“{a.text}”</p>
				{#if a.sent}
					<p class="sent">Answered ✨</p>
				{:else if a.answering}
					<form onsubmit={(e) => answer(e, a)}>
						<label class="sr-only" for="answer-{a.at}">Answer {nameOf(a.user)}</label>
						<!-- svelte-ignore a11y_autofocus -->
						<input id="answer-{a.at}" bind:value={a.reply} maxlength="200" placeholder="Speak as god…" autocomplete="off" autofocus />
						<button class="send" disabled={!a.reply.trim()}>Send</button>
					</form>
					{#if a.note}<p class="note" role="alert">{a.note}</p>{/if}
				{:else}
					<div class="actions">
						<button type="button" class="answer" onclick={() => (a.answering = true)}>Answer</button>
						<a href="/admin/players/{encodeURIComponent(a.user)}">Open</a>
					</div>
				{/if}
			</article>
		{/each}
	</section>
{/if}

<style>
	.stack {
		position: fixed;
		top: 72px;
		right: 16px;
		z-index: 60;
		display: grid;
		gap: 10px;
		width: min(340px, calc(100vw - 32px));
	}
	.card {
		padding: 12px 14px;
		border-radius: 16px;
		color: #fff8e1;
		background: linear-gradient(150deg, #5c3d00, #2e1f00);
		border: 1px solid rgb(255 213 79 / 0.6);
		box-shadow:
			0 10px 30px rgb(0 0 0 / 0.4),
			0 0 18px rgb(255 179 0 / 0.35);
	}
	header {
		display: flex;
		align-items: center;
		gap: 10px;
	}
	.pic {
		display: grid;
		place-items: center;
		width: 36px;
		height: 36px;
		flex: none;
		border-radius: 50%;
		overflow: hidden;
		background: rgb(255 213 79 / 0.2);
		box-shadow: 0 0 0 2px rgb(255 213 79 / 0.6);
	}
	.pic img {
		width: 100%;
		height: 100%;
		object-fit: cover;
	}
	.who {
		display: flex;
		flex-direction: column;
		min-width: 0;
		flex: 1;
	}
	.kicker {
		font-size: 11px;
		letter-spacing: 0.04em;
		text-transform: uppercase;
		color: #ffd54f;
	}
	.who b {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.x {
		align-self: flex-start;
		border: 0;
		background: none;
		color: #ffe082;
		font-size: 18px;
		line-height: 1;
		cursor: pointer;
	}
	.text {
		margin: 10px 0;
		font-style: italic;
		font-size: 15px;
		line-height: 1.35;
		overflow-wrap: anywhere;
		text-shadow: 0 0 8px rgb(255 179 0 / 0.5);
	}
	.actions,
	form {
		display: flex;
		gap: 8px;
		align-items: center;
	}
	.answer,
	.send {
		padding: 7px 16px;
		border: 0;
		border-radius: 999px;
		background: #ffd54f;
		color: #2e1f00;
		font-weight: 700;
		cursor: pointer;
	}
	.send:disabled {
		opacity: 0.5;
		cursor: default;
	}
	.actions a {
		color: #ffe082;
		font-weight: 600;
		font-size: 14px;
	}
	input {
		flex: 1;
		min-width: 0;
		height: 34px;
		padding: 0 12px;
		border-radius: 999px;
		border: 1px solid rgb(255 213 79 / 0.6);
		background: rgb(0 0 0 / 0.3);
		color: #fff8e1;
	}
	.answer:focus-visible,
	.send:focus-visible,
	.x:focus-visible,
	.actions a:focus-visible,
	input:focus-visible {
		outline: 2px solid #ffd54f;
		outline-offset: 2px;
	}
	.sent {
		margin: 0;
		color: #ffd54f;
		font-weight: 600;
	}
	.note {
		margin: 6px 0 0;
		font-size: 12px;
		color: #ffab91;
	}
</style>
