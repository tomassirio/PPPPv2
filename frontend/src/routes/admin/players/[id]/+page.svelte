<!-- Admin: one player. Their Game Boy: its screen (live from /ws/watch/{id} while it runs, admins may watch any
     running console; a powered-off screen otherwise), its state, last action, when it shuts down, the game save
     (downloadable) and resume point, and Close. Their stats from the profile (GET /players/{id}/profile), and Reset. -->
<script lang="ts">
	import { feature, title } from '#lib/config.svelte.ts';
	import { onMount } from 'svelte';
	import { goto } from '$app/navigation';
	import { page } from '$app/state';
	import { api } from '#lib/api.ts';
	import { on } from '#lib/events.ts';
	import { isAdmin, loadMe, session } from '#lib/session.svelte.ts';
	import { notice, act } from '#lib/components/admin/admin.svelte.ts';
	import Avatar from '#lib/components/Avatar.svelte';
	import GiftsPanel from '#lib/components/admin/GiftsPanel.svelte';
	import Pager from '#lib/components/admin/Pager.svelte';
	import FeedIcon from '#lib/components/FeedIcon.svelte';
	import GradeChip from '#lib/components/GradeChip.svelte';
	import GameScreen from '#lib/components/GameScreen.svelte';
	import GameToasts from '#lib/components/GameToasts.svelte';
	import ChatOverlay from '#lib/components/ChatOverlay.svelte';
	import PartyCards from '#lib/components/PartyCards.svelte';
	import UserMenu from '#lib/components/UserMenu.svelte';
	import { fillWindow, fitDrops } from '#lib/fit.ts';
	import { activityText, ago, type Profile } from '#lib/play.ts';
	import { color, cover, type Cartridge } from '#lib/cartridges.ts';
	import { nameOf, needPicture, usernameOf } from '#lib/pictures.svelte.ts';
	import '#lib/components/admin/admin.css';

	type FileInfo = { size: number; modified: number } | null;
	type Session = {
		userId: string;
		cartridgeId: string | null;
		state: 'RUNNING' | 'IDLE' | 'PAUSED' | 'CLOSED';
		linkedWith: string | null;
		lastActive: number | null;
		closesAt: number | null;
		save: FileInfo;
		snapshot: FileInfo;
	};

	const id = $derived((page.params.id ?? '').toLowerCase());
	let gb = $state<Session | null>(null);
	let profile = $state<Profile | null>(null);
	let carts = $state<Cartridge[]>([]);
	let now = $state(Date.now());
	let loadFailed = $state(false);

	onMount(() => {
		loadMe().then(
			(me) => {
				if (!me) goto('/');
			},
			() => (loadFailed = true)
		);
	});

	async function loadSession() {
		gb = (await act('Load Game Boy', () => api<Session>('GET', `/admin/sessions/${encodeURIComponent(id)}`), undefined, true)) ?? gb;
		now = Date.now();
	}
	$effect(() => {
		if (!session.me || !isAdmin(session.me)) return;
		const user = id;
		needPicture(user);
		loadSession();
		api<Profile>('GET', `/players/${encodeURIComponent(user)}/profile`)
			.then((p) => (profile = p))
			.catch(() => (profile = null));
		api<Cartridge[]>('GET', '/admin/cartridges')
			.then((c) => (carts = c))
			.catch(() => {});
		const poll = setInterval(loadSession, 5000);
		const tick = setInterval(() => (now = Date.now()), 1000);
		return () => {
			clearInterval(poll);
			clearInterval(tick);
		};
	});

	// Save history: a copy every 5 minutes while their Game Boy runs (3 h kept); Restore closes it and puts one back.
	type Snapshot = { stamp: string; at: number };
	let history = $state<Snapshot[]>([]);
	let historyDialog = $state<HTMLDialogElement>();
	let historyPage = $state(0);
	const HISTORY_PER_PAGE = 10;
	function openHistory() {
		historyPage = 0;
		loadHistory();
		historyDialog?.showModal();
	}
	async function loadHistory() {
		history = (await act('Load save history', () => api<Snapshot[]>('GET', `/admin/sessions/${encodeURIComponent(id)}/history`), undefined, true)) ?? [];
	}
	$effect(() => {
		if (tab === 'gb' && session.me && isAdmin(session.me)) loadHistory(); // the button's count
	});
	async function restore(s: Snapshot) {
		const at = new Date(s.at).toLocaleString();
		await act(
			`Restore ${nameOf(id)} to ${at}`,
			() => api('POST', `/admin/sessions/${encodeURIComponent(id)}/history/${s.stamp}/restore`),
			`Put ${nameOf(id)}'s game back to ${at}? Their Game Boy closes now; what they have now is kept as the newest copy.`
		);
		loadSession();
		loadHistory();
	}

	// Save now: a copy of their game as it is into the save history (POST /admin/sessions/{id}/snapshot).
	let saving = $state(false);
	async function saveNow() {
		saving = true;
		await act(`Save ${nameOf(id)}'s Game Boy`, () => api('POST', `/admin/sessions/${encodeURIComponent(id)}/snapshot`));
		saving = false;
		loadSession();
		loadHistory();
	}

	async function closeGb() {
		await act(`Close ${id}'s Game Boy`, () => api('POST', `/admin/sessions/${encodeURIComponent(id)}/close`), `Close ${nameOf(id)}'s Game Boy now? Its state is parked; they resume where they were.`);
		loadSession();
	}
	// God message: shown only to them, over whatever page they have open; they need a tab open to get it.
	let godText = $state('');
	let online = $state<boolean | null>(null);
	$effect(() => on('PRESENCE', (viewers: { id: string }[]) => (online = viewers.some((v) => v.id === id))));
	const isOnline = $derived(online ?? profile?.row.online ?? false);
	async function sendGod(e: SubmitEvent) {
		e.preventDefault();
		const text = godText.trim();
		if (!text || !isOnline) return;
		const sent = await act(`God message to ${nameOf(id)}`, () => api('POST', `/admin/players/${encodeURIComponent(id)}/god-message`, { text }).then(() => true));
		if (sent) godText = '';
	}
	// Their prayers of the last week (/pray in chat or 🙏), newest first, live from PRAYER; Answer focuses the box.
	type Prayer = { text: string; at: number };
	let prayers = $state<Prayer[]>([]);
	$effect(() => {
		const user = id;
		prayers = [];
		api<Prayer[]>('GET', `/admin/players/${encodeURIComponent(user)}/prayers`)
			.then((p) => (prayers = p))
			.catch(() => {});
		return on('PRAYER', (p: Prayer & { user: string }) => {
			if (p.user === user && !prayers.some((q) => q.at === p.at)) prayers = [{ text: p.text, at: p.at }, ...prayers].slice(0, 20);
		});
	});

	// Their link cable: where their game is on the way to the Cable Club, their session or lobby, and an admin's
	// setting (Auto: the game decides; Open; Locked). GET/PUT /admin/players/{id}/cable-club.
	type Club = { mode: 'AUTO' | 'OPEN' | 'LOCKED'; gameStep: number; open: boolean; linkedWith: string | null; ready: string | null; note: string | null };
	let club = $state<Club | null>(null);
	const clubUrl = () => `/admin/players/${encodeURIComponent(id)}/cable-club`;
	async function loadClub() {
		club = await api<Club>('GET', clubUrl()).catch(() => club);
	}
	$effect(() => {
		void id;
		loadClub();
		const offs = ['LINK_SESSION', 'LOBBY_CHANGED', 'SCOREBOARD_CHANGED'].map((t) => on(t, () => loadClub()));
		return () => offs.forEach((off) => off());
	});
	async function setClub(mode: Club['mode']) {
		const next = await act(`Cable Club ${mode.toLowerCase()} for ${nameOf(id)}`, () => api<Club>('PUT', clubUrl(), { mode }));
		if (next) club = next;
	}
	// The card under the god message: one of these at a time.
	const TABS = [
		{ id: 'overview', label: 'Overview' },
		{ id: 'party', label: 'Party' },
		{ id: 'recent', label: 'Recent' },
		{ id: 'link', label: 'Link cable' },
		{ id: 'gb', label: 'Game Boy' }
	] as const;
	let tab = $state<(typeof TABS)[number]['id']>('overview');
	// Desktop: the side column's height sets the screen's size (bezel 0.9 x width + 27px tall), and the other tabs keep
	// Overview's height, so switching tabs never resizes the screen.
	let sideH = $state(0);
	let paneH = $state(0);
	let overviewH = $state(0);
	$effect(() => {
		if (tab === 'overview' && paneH) overviewH = paneH;
	});
	let giftDialog = $state<HTMLDialogElement>();
	let more = $state<HTMLDetailsElement>();
	const GAME_STEPS = ['No starter yet', 'Has a starter', 'Has the Mystery Egg', 'Open (gave Elm the egg)'];

	async function reset() {
		const done = await act(
			`Reset ${id}`,
			() => api('DELETE', `/admin/players/${encodeURIComponent(id)}`).then(() => true),
			`Reset ${nameOf(id)}'s run? This deletes their game choice, save, points and activity. They pick a game again. It cannot be undone.`
		);
		if (done) {
			profile = null;
			loadSession();
		}
	}

	const kb = (n: number) => (n < 1024 ? `${n} B` : `${Math.round(n / 1024)} KB`);
	const when = (t: number | null | undefined) => (t ? (now - t < 60_000 ? 'just now' : `${ago(now - t)} ago`) : '–');
	const left = (t: number | null) => {
		if (!t) return '';
		const s = Math.max(0, Math.round((t - now) / 1000));
		return s < 60 ? `${s} s` : `${Math.floor(s / 60)} min`;
	};
	// Paused: it stopped but its state could not be saved, so it stays in memory (Close tries again).
	const LABEL = { RUNNING: 'Running', IDLE: 'Idle', PAUSED: 'Paused (not saved)', CLOSED: 'Turned off' };
	const row = $derived(profile?.row);
	// Opened from /admin/watch's Manage: the breadcrumb leads back there.
	const fromWatch = $derived(page.url.searchParams.get('from') === 'watch');
	const pct = (n: number, of: number) => `${Math.min(100, Math.round((n / of) * 100))}%`;
	const cartOf = (id: string | null | undefined) => carts.find((c) => c.id === id);
	const cart = $derived(cartOf(gb?.cartridgeId ?? row?.game));
	// What the off screen says: why it is not running.
	const OFF = { IDLE: 'Paused', PAUSED: 'Paused', CLOSED: 'Off' };
</script>

<!-- The party filling what is left of its pane: the six slots share the height and fitDrops compacts the cards until
     they fit (PartyCards' steps 1-2, then: no moves, tighter cards without the item line, no types, no HP numbers). The
     squeeze wrappers are display: contents, so they only carry the class. -->
{#snippet party(p: Profile, r: NonNullable<typeof row>)}
	<section class="party" aria-label="{nameOf(id)}'s party" use:fitDrops>
		<div class="cards" data-squeeze="3">
			<div class="sq" data-squeeze="4">
				<div class="sq" data-squeeze="5">
					<div class="sq" data-squeeze="6">
						<PartyCards party={p.party} hpPercents={r.party?.map((m) => m.hpPercent)} fill />
					</div>
				</div>
			</div>
		</div>
	</section>
{/snippet}

<svelte:head><title>{title(`${nameOf(id)} · Admin`)}</title></svelte:head>
<!-- The ⋯ menu closes on a click anywhere else. -->
<svelte:window onclick={(e) => more?.open && !more.contains(e.target as Node) && (more.open = false)} />

<div class="admin">
	<header>
		<h1 class="pixel"><a class="crumb" href="/admin">Admin</a> / {#if fromWatch}<a class="crumb" href="/admin/watch">Watch</a> / {/if}Player</h1>
		<span class="header-end"
			><a class="play" href="/play"
				><svg viewBox="0 0 12 12" width="11" height="11" fill="currentColor" aria-hidden="true"><path d="M3 1.5v9l7.5-4.5z" /></svg>Back to play</a
			>{#if session.me}<UserMenu me={session.me} />{/if}</span
		>
	</header>

	{#if session.me && isAdmin(session.me)}
		<div class="notice-slot" role="status" aria-live="polite">
			{#if notice.text}
				<p class="notice" class:error={notice.error}>
					<span class="msg">{notice.text}</span>
					<button type="button" class="x" aria-label="Dismiss" onclick={() => (notice.text = '')}>
						<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
					</button>
				</p>
			{/if}
		</div>

		<!-- Who they are, how their Game Boy is, and everything you can do to it, in one bar. -->
		<section class="panel who">
			<Avatar user={id} size={56} />
			<div class="grow">
				<h2 class="name">{nameOf(id)}</h2>
				<span class="muted">{usernameOf(id)} · {id}</span>
				<div class="chips">
					{#if row?.game}
						{@const c = cartOf(row.game)}
						<span class="chip game" style:--cart={c ? color(c) : null}>{c?.name ?? row.game}</span>
					{:else if profile !== null}
						<span class="chip">No game yet</span>
					{/if}
					{#if row?.trainerName}<span class="chip">Trainer {row.trainerName}</span>{/if}
					{#if row?.location}<span class="chip">{row.location}</span>{/if}
					{#if row}<span class="chip" class:on={row.online}><span class="dot"></span>{row.online ? 'Online' : 'Offline'}</span>{/if}
					{#if gb}<span class="chip state s-{gb.state.toLowerCase()}"><span class="dot"></span>Game Boy {LABEL[gb.state].toLowerCase()}</span>
						<span class="chip">Last action {when(gb.lastActive)}</span>
						<span class="chip">{gb.linkedWith ? 'Linked with' : gb.state === 'RUNNING' ? 'Pauses' : 'Shuts down'} {gb.linkedWith ? nameOf(gb.linkedWith) : gb.closesAt ? `in ${left(gb.closesAt)}` : '–'}</span>{/if}
				</div>
			</div>
			<div class="actions">
				<a class="tool" href="/pib/{encodeURIComponent(id)}"><svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="8" r="4" /><path d="M4 21a8 8 0 0 1 16 0" /></svg>Profile</a>
				{#if feature('mystery-gifts')}<button type="button" class="tool" onclick={() => giftDialog?.showModal()}><svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="8" width="18" height="4" rx="1" /><path d="M12 8v13M5 12v9h14v-9M12 8S10.5 3 8 3a2.5 2.5 0 0 0 0 5M12 8s1.5-5 4-5a2.5 2.5 0 0 1 0 5" /></svg>Gift</button>{/if}
				{#if gb?.save}<a class="tool" href="/api/v1/admin/sessions/{encodeURIComponent(id)}/save" download><svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3v12M7 10l5 5 5-5M5 21h14" /></svg>Download save</a>{/if}
				{#if gb && gb.state !== 'CLOSED'}<button type="button" class="tool" onclick={closeGb}><svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3v9M6.3 6.3a8 8 0 1 0 11.4 0" /></svg>Close Game Boy</button>{/if}
				<details class="more" bind:this={more}>
					<summary class="tool" aria-label="More actions">⋯</summary>
					<div class="menu">
						<button type="button" class="danger-item" onclick={() => ((more!.open = false), reset())}>Reset run…</button>
						<p class="muted small">Deletes their game choice, saves, points, achievements and activity.</p>
					</div>
				</details>
			</div>
		</section>

		<!-- Desktop: never past the window's room (fillWindow max), so the page never scrolls; the screen matches the side
		     column's height; the Party tab's cards compact to fit their pane. -->
		<main class="room" use:fillWindow={{ min: 480, minWidth: 1000, max: true }}>
			<!-- What they see. -->
			<div class="stage" style:--fit={sideH ? `${Math.floor((sideH - 27) / 0.9)}px` : null}>
				<div class="screen">
					{#if gb?.state === 'RUNNING'}
								<!-- What they see: their screen with name tags, chat bubbles, notes and god messages (GameScreen),
								     their notification cards and the chat floating over it. -->
								<GameScreen watch={id} />
								<GameToasts user={id} />
								<ChatOverlay user={id} always />
							{:else}
								<!-- Powered off (or paused): an unlit LCD in the same bezel as the live one. -->
								<div class="bezel">
									<div class="lcd" role="img" aria-label="{nameOf(id)}'s Game Boy is {gb ? LABEL[gb.state].toLowerCase() : 'loading'}">
										<span class="pixel">{gb ? OFF[gb.state as keyof typeof OFF] : '…'}</span>
									</div>
									<div class="strip"><span class="led" aria-hidden="true">●</span> {gb?.state === 'CLOSED' || !gb ? 'POWER OFF' : 'PAUSED'}</div>
								</div>
							{/if}
				</div>
			</div>
			<div class="side" bind:offsetHeight={sideH}>
				{#if feature('god-messages')}<section class="panel god" aria-labelledby="god-h">
					<h2 id="god-h" class="pixel">God message</h2>
					{#if prayers.length}
						<ul class="prayers" aria-label="{nameOf(id)}'s prayers">
							{#each prayers.slice(0, 5) as p (p.at)}
								<li>
									<span class="pray-text">🙏 {p.text}</span>
									<span class="muted small">{new Date(p.at).toLocaleString([], { weekday: 'short', hour: '2-digit', minute: '2-digit' })}</span>
									<button type="button" class="answer" onclick={() => document.getElementById('god-text')?.focus()}>Answer</button>
								</li>
							{/each}
						</ul>
					{/if}
					<form onsubmit={sendGod}>
						<label class="sr-only" for="god-text">Message</label>
						<!-- Enter sends; Shift+Enter starts a new line. -->
						<textarea
							id="god-text"
							data-gramm="false"
							data-gramm_editor="false"
							data-enable-grammarly="false"
							bind:value={godText}
							maxlength="200"
							rows="2"
							placeholder="Thou shalt catch them all…"
							onkeydown={(e) => {
								if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
									e.preventDefault();
									e.currentTarget.form?.requestSubmit();
								}
							}}
						></textarea>
						<div class="between">
							<span class="muted small">{!isOnline ? `${nameOf(id)} has no tab open` : godText.length > 150 ? `${godText.trim().length} / 200` : ''}</span>
							<button class="send" disabled={!godText.trim() || !isOnline}>Send from above</button>
						</div>
					</form>
				</section>{/if}
				<section class="panel card">
					<div class="tablist" role="tablist" aria-label="About {nameOf(id)}">
						{#each TABS.filter((t) => t.id !== 'link' || feature('link-cable')) as t (t.id)}
							<button type="button" role="tab" id="tab-{t.id}" aria-selected={tab === t.id} aria-controls="pane-{t.id}" onclick={() => (tab = t.id)}>{t.label}</button>
						{/each}
					</div>
					<div
						class="pane"
						role="tabpanel"
						id="pane-{tab}"
						aria-labelledby="tab-{tab}"
						bind:clientHeight={paneH}
						style:--lock={tab !== 'overview' && overviewH ? `${overviewH}px` : null}
					>
						{#if tab === 'overview'}
							
					{#if row && profile}
						<div class="score">
							<div>
								<span class="label">Trainer Score</span>
								<span class="big">{row.trainerScore}<small> / 1000</small></span>
								<span class="muted">{row.title}</span>
							</div>
							<GradeChip grade={row.grade} rating={row.trainerScore} size={14} />
						</div>
						<div class="bar" aria-hidden="true"><span style:width={pct(row.trainerScore, 1000)}></span></div>
						<dl class="tiles three">
							<div><dt>Points</dt><dd>{row.points.toLocaleString()}</dd></div>
							<div>
								<dt>Badges</dt>
								<dd>{row.badges}<small>of 16</small><span class="bar" aria-hidden="true"><span style:width={pct(row.badges, 16)}></span></span></dd>
							</div>
							<div>
								<dt>Pokédex</dt>
								<dd>{profile.stats.caught}<small>{profile.stats.seen} seen</small><span class="bar" aria-hidden="true"><span style:width={pct(profile.stats.caught, 251)}></span></span></dd>
							</div>
							<div><dt>Achievements</dt><dd>{row.achievementsUnlocked}<small>{row.achievementPoints} pts</small></dd></div>
							<div><dt>Link</dt><dd>{row.link?.wins ?? 0}–{row.link?.losses ?? 0}<small>wins–losses · {row.link?.trades ?? 0} trades</small></dd></div>
							<div><dt>Play time</dt><dd>{profile.stats.playTime ?? '–'}</dd></div>
						</dl>
					{:else}
						<p class="muted">No run yet: they have not picked a game.</p>
					{/if}
				
						{:else if tab === 'party'}
							{#if row && profile?.party.length}
								{@render party(profile, row)}
							{:else}
								<p class="muted">No party yet.</p>
							{/if}
						{:else if tab === 'recent'}
							
					{#if profile?.recent.length}
						<ul class="recent">
							{#each profile.recent as e, i (i)}
								<li>
									<span class="icon"><FeedIcon {e} /></span>
									<span class="what">{activityText(e, nameOf(id), nameOf)}</span>
									<span class="muted">{when(e.at)}</span>
								</li>
							{/each}
						</ul>
					{:else}
						<p class="muted">Nothing yet.</p>
					{/if}
				
						{:else if tab === 'link'}
							{#if !club}<p class="muted">Loading…</p>{/if}
							{#if club}
					<div class="club">
						<div class="club-head">
							<span class="label">Cable Club</span>
							<span class="chip" class:on={club.open}><span class="dot"></span>{club.open ? 'Can link' : 'Locked'}</span>
						</div>
						<dl>
							<div><dt>Their game</dt><dd>{club.gameStep < 0 ? 'No Cable Club in this game' : GAME_STEPS[club.gameStep] ?? club.gameStep}</dd></div>
							<div><dt>Now</dt><dd>{club.linkedWith ? `Linked with ${nameOf(club.linkedWith)}` : club.ready ? `Waiting in the lobby (${club.ready.toLowerCase()})` : 'Not linked'}</dd></div>
						</dl>
						<div class="seg" role="radiogroup" aria-label="Cable Club access">
							{#each [['AUTO', 'Auto'], ['OPEN', 'Open'], ['LOCKED', 'Locked']] as [m, label] (m)}
								<button type="button" role="radio" aria-checked={club.mode === m} class:sel={club.mode === m} onclick={() => setClub(m as Club['mode'])}>{label}</button>
							{/each}
						</div>
						<p class="muted">Auto: their game decides. Open: they can link now (their game's flag is set while it's free; they save to keep it). Locked: no links.</p>
						{#if club.note}<p class="warn">{club.note}</p>{/if}
							</div>
							{/if}
						{:else}
							<div class="cart" style:--cart={cart ? color(cart) : null}>
								{#if cart && cover(cart)}<img src={cover(cart)} alt="" width="40" height="40" />{/if}
								<div class="grow">
									<span class="label">Game</span>
									<b>{cart?.name ?? gb?.cartridgeId ?? 'Not picked yet'}</b>
								</div>
								{#if gb}
									<div class="cart-stat">
										<span class="label">Game save</span>
										{#if gb.save}<b>{kb(gb.save.size)}</b><small>{when(gb.save.modified)}</small>{:else}<span class="muted">None yet</span>{/if}
									</div>
									<div class="cart-stat">
										<span class="label">Resume point</span>
										{#if gb.snapshot}<b>{kb(gb.snapshot.size)}</b><small>{when(gb.snapshot.modified)}</small>{:else}<span class="muted">None</span>{/if}
									</div>
								{/if}
							</div>
							<!-- The newest copies, as many as fit (fitDrops drops the oldest first); All opens the whole list. -->
							<section class="saves" aria-labelledby="saves-h" use:fitDrops>
								<div class="saves-head">
									<span class="label" id="saves-h">Save history</span>
									<small class="muted">{history.length ? `${history.length} ${history.length === 1 ? 'copy' : 'copies'}` : 'No copies yet'}</small>
									<span class="grow"></span>
									{#if gb && gb.state !== 'CLOSED'}<button
											type="button"
											class="tool save-now"
											onclick={saveNow}
											disabled={saving || !!gb.linkedWith}
											title={gb.linkedWith ? 'Not while linked' : 'Adds a copy of their game as it is now to the save history'}
											><svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
												><path d="M5 3h11l3 3v15H5z" /><path d="M8 3v5h7V3M8 21v-7h8v7" /></svg
											>{saving ? 'Saving…' : 'Save now'}</button
										>{/if}
									{#if history.length}<button type="button" class="tool" onclick={openHistory}>All ›</button>{/if}
								</div>
								{#if history.length}
									<ul class="history">
										{#each history.slice(0, 8) as s, i (s.stamp)}
											<li data-drop={100 - i}>
												<span>{new Date(s.at).toLocaleString()}<small>{when(s.at)}</small></span>
												<button type="button" class="tool" onclick={() => restore(s)}>Restore</button>
											</li>
										{/each}
									</ul>
								{:else}
									<p class="muted small">A copy every 5 minutes while their Game Boy runs.</p>
								{/if}
							</section>
						{/if}
					</div>
				</section>
			</div>
		</main>
		<dialog class="history-dialog" bind:this={historyDialog} aria-labelledby="history-title" onclick={(e) => e.target === historyDialog && historyDialog?.close()}>
			<div class="history-head">
				<h2 id="history-title">Save history · {nameOf(id)}</h2>
				<button type="button" class="x" aria-label="Close" onclick={() => historyDialog?.close()}>
					<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
				</button>
			</div>
			<p class="muted">A copy every 5 minutes while their Game Boy runs, the last 3 hours. Restore closes it and puts that moment back; what they have now becomes the newest copy.</p>
			{#if history.length}
				<ul class="history">
					{#each history.slice(historyPage * HISTORY_PER_PAGE, (historyPage + 1) * HISTORY_PER_PAGE) as s (s.stamp)}
						<li>
							<span>{new Date(s.at).toLocaleString()}<small>{when(s.at)}</small></span>
							<button type="button" class="tool" onclick={() => restore(s)}>Restore</button>
						</li>
					{/each}
				</ul>
				<Pager bind:page={historyPage} total={history.length} perPage={HISTORY_PER_PAGE} label="Save history pages" noun="copies" />
			{:else}
				<p class="muted">No copies yet.</p>
			{/if}
		</dialog>
		<dialog class="gifts-dialog" bind:this={giftDialog} aria-label="Mystery Gift for {nameOf(id)}" onclick={(e) => e.target === giftDialog && giftDialog?.close()}>
			<button type="button" class="x close-gifts" aria-label="Close" onclick={() => giftDialog?.close()}>
				<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
			</button>
			<GiftsPanel to={id} folded={false} />
		</dialog>
	{:else if session.me}
		<section class="panel"><p>Admins only. <a href="/play">Go to play</a></p></section>
	{:else if loadFailed}
		<section class="panel" role="alert"><p>Couldn't load your session. <a href="/" data-sveltekit-reload>Back to sign in</a></p></section>
	{/if}
</div>

<style>
	.crumb {
		color: inherit;
		text-decoration: none;
	}
	.crumb:hover {
		text-decoration: underline;
	}
	.who {
		flex-direction: row !important;
		flex-wrap: wrap;
		align-items: center;
		margin-bottom: 16px;
	}
	/* Every action on them in the bar: Reset only from the ⋯ menu (it asks first too). */
	.actions {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 8px;
	}
	.tool {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		height: 36px;
		padding: 0 14px;
		border: 1px solid var(--border-strong);
		border-radius: 10px;
		background: var(--panel);
		color: var(--text);
		font: 600 14px var(--body-font, inherit);
		text-decoration: none;
		cursor: pointer;
		list-style: none;
	}
	.tool::-webkit-details-marker {
		display: none;
	}
	.tool:hover {
		border-color: var(--accent-text);
	}
	.tool:focus-visible {
		outline: 2px solid var(--accent-text);
		outline-offset: 2px;
	}
	.more {
		position: relative;
	}
	.more .menu {
		position: absolute;
		right: 0;
		top: calc(100% + 6px);
		z-index: 5;
		width: 240px;
		display: flex;
		flex-direction: column;
		gap: 6px;
		padding: 10px;
		border: 1px solid var(--border-strong);
		border-radius: 10px;
		background: var(--panel);
		box-shadow: 0 10px 30px rgb(0 0 0 / 0.35);
	}
	.more p {
		margin: 0;
	}
	.danger-item {
		height: 34px;
		border-radius: 8px;
		border: 1px solid color-mix(in srgb, var(--danger) 50%, var(--border));
		background: transparent;
		color: var(--danger);
		font-weight: 600;
		cursor: pointer;
	}
	/* The screen on the left, staying in view; the god message and the tabbed card on the right. */
	.room {
		display: grid;
		gap: 16px;
		align-items: start;
	}
	.stage {
		display: flex;
		flex-direction: column;
		gap: 8px;
		min-width: 0;
	}
	.screen {
		position: relative; /* the cards and the chat overlay sit over the live screen */
		width: 100%;
	}
	.side {
		display: flex;
		flex-direction: column;
		gap: 16px;
		min-width: 0;
	}
	@media (min-width: 1000px) {
		/* At most the window's room (fillWindow max), otherwise as tall as the side column; the screen as big as that
		   height allows (--fit, from the side's height), leaving the side at least 400px. */
		.room {
			container-type: inline-size;
			grid-template-columns: auto minmax(400px, 1fr);
			grid-template-rows: minmax(0, 1fr);
			align-items: stretch;
		}
		.stage {
			min-height: 0;
			width: min(var(--fit, 100%), 100cqw - 416px);
		}
		/* Its own height, not the row's: stretched, it would follow the screen it sizes and never shrink back. */
		.side {
			min-height: 0;
			align-self: start;
			max-height: 100%;
		}
		.side > .card {
			min-height: 0;
		}
		.side .pane {
			flex: 1 1 auto; /* a 0 basis would ignore the locked height in a card sized by its content */
			min-height: 0;
			height: var(--lock, auto);
			overflow-y: auto;
		}
		.pane .tiles.three {
			grid-template-columns: repeat(3, minmax(0, 1fr));
		}
		.tiles.three dd {
			white-space: nowrap;
		}
		.tiles.three dd small {
			white-space: normal;
		}
		.pane .saves {
			flex: 1;
			min-height: 0;
			container-type: size;
			overflow: hidden;
		}
		.pane .party {
			flex: 1;
			min-height: 0;
			container-type: size;
			overflow: hidden;
			padding-top: 8px; /* the tier tags stick out 7px above the top row */
		}
		.pane .cards {
			flex: 1;
			min-height: 0;
			display: flex;
			flex-direction: column;
		}
		.sq {
			display: contents;
		}
		/* Always two columns of three rows here, however narrow (PartyCards drops to one column below 380px). */
		.pane .party :global(.mons) {
			grid-template-columns: repeat(2, minmax(0, 1fr));
		}
		.cards:global(.squeezed) :global(.moves) {
			display: none;
		}
		[data-squeeze='4']:global(.squeezed) :global(.mcard) {
			padding: 8px 10px;
			gap: 6px;
		}
		[data-squeeze='4']:global(.squeezed) :global(.mcard .ell) {
			display: none;
		}
		[data-squeeze='5']:global(.squeezed) :global(.mcard .types) {
			display: none;
		}
		[data-squeeze='6']:global(.squeezed) :global(.mcard .col.tight > .between) {
			display: none;
		}
		/* Last: smaller sprites, tighter cards and gaps. */
		[data-squeeze='6']:global(.squeezed) :global(.mons) {
			gap: 8px;
		}
		[data-squeeze='6']:global(.squeezed) :global(.mcard) {
			padding: 6px 10px;
		}
		[data-squeeze='6']:global(.squeezed) :global(.mcard .mon) {
			width: 36px;
			height: 36px;
		}
	}
	.tablist {
		display: flex;
		gap: 4px;
		border-bottom: 1px solid var(--border);
		overflow-x: auto; /* sideways on narrow screens, no scrollbar */
		overflow-y: hidden;
		scrollbar-width: none;
	}
	.tablist button {
		flex: none;
		padding: 8px 12px;
		border: none;
		border-bottom: 2px solid transparent;
		margin-bottom: -1px;
		background: none;
		color: var(--muted);
		font: 600 14px var(--body-font, inherit);
		cursor: pointer;
	}
	.tablist button[aria-selected='true'] {
		color: var(--text);
		border-bottom-color: var(--accent);
	}
	.tablist button:focus-visible {
		outline: 2px solid var(--accent-text);
		outline-offset: -2px;
	}
	.pane {
		display: flex;
		flex-direction: column;
		gap: 14px;
	}
	.gifts-dialog {
		width: min(760px, calc(100vw - 24px));
		max-height: calc(100dvh - 32px);
		padding: 0;
		border: none;
		background: transparent;
		color: var(--text);
		overflow: auto;
	}
	.gifts-dialog::backdrop {
		background: rgb(8 11 13 / 0.6);
	}
	.close-gifts {
		position: absolute;
		top: 14px;
		right: 14px;
		z-index: 1;
		width: 34px;
		height: 34px;
		padding: 0;
		display: grid;
		place-items: center;
	}
	.gifts-dialog :global(.gifts .head) {
		padding-right: 44px;
	}
	.grow {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-direction: column;
		gap: 2px;
	}
	.name {
		font-size: 18px !important;
		color: var(--text);
	}
	.between {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 12px;
	}
	.row {
		display: flex;
		gap: 8px;
		flex-wrap: wrap;
	}
	.btn {
		display: inline-flex;
		align-items: center;
		height: 34px;
		padding: 0 14px;
		border-radius: 8px;
		border: 1px solid var(--link);
		background: var(--link-tint);
		color: var(--link);
		font-weight: 600;
		text-decoration: none;
		cursor: pointer;
	}
	/* The powered-off screen: GameScreen's bezel with an unlit LCD. */
	.bezel {
		background: #3b3f45;
		border-radius: 10px;
		padding: 16px;
		display: flex;
		flex-direction: column;
		gap: 8px;
	}
	.lcd {
		aspect-ratio: 160 / 144;
		border-radius: 2px;
		background: #6b7353;
		box-shadow: inset 0 0 24px rgb(0 0 0 / 0.45);
		display: flex;
		align-items: center;
		justify-content: center;
		padding: 12px;
		text-align: center;
		color: #3d4330;
		font-size: 14px;
	}
	.strip {
		font-size: 11px;
		font-weight: 700;
		letter-spacing: 0.06em;
		color: #9aa0a6;
	}
	.led {
		color: #5a5f66;
	}
	.cart {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 12px;
		padding: 10px 12px;
		border-radius: 10px;
		border: 1px solid var(--border);
		border-left: 4px solid var(--cart, var(--border));
	}
	.cart img {
		border-radius: 6px;
		object-fit: cover;
	}
	.cart div {
		display: flex;
		flex-direction: column;
	}
	.label,
	.tiles dt {
		font-size: 11px;
		font-weight: 700;
		letter-spacing: 0.06em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.cart-stat {
		text-align: right;
	}
	.cart-stat small {
		color: var(--muted);
		font-size: 12px;
	}
	.saves {
		display: flex;
		flex-direction: column;
		gap: 8px;
	}
	.saves-head {
		display: flex;
		align-items: center;
		gap: 8px;
	}
	.save-now {
		display: inline-flex;
		align-items: center;
		gap: 6px;
	}
	.history-dialog {
		width: min(520px, calc(100vw - 24px));
		max-height: calc(100dvh - 32px);
		padding: 18px 20px;
		border: 1px solid var(--border-strong);
		border-radius: 16px;
		background: var(--panel);
		color: var(--text);
	}
	.history-dialog::backdrop {
		background: rgb(8 11 13 / 0.6);
	}
	.history-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 10px;
	}
	.history-head h2 {
		margin: 0;
		font-size: 16px;
	}
	.history-dialog :global(.pager) {
		margin-top: 12px;
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
	}
	.history-dialog > .muted {
		margin: 8px 0 14px;
		font-size: 13px;
	}
	.history {
		margin: 0;
		padding: 0;
		list-style: none;
		display: grid;
		gap: 6px;
	}
	.history li {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 10px;
		padding: 6px 10px;
		border-radius: 10px;
		background: var(--sunk);
		font-size: 13px;
	}
	.history small {
		margin-left: 8px;
		color: var(--muted);
	}
	.tiles {
		margin: 0;
		display: grid;
		grid-template-columns: repeat(auto-fit, minmax(130px, 1fr));
		gap: 10px;
	}
	.tiles > div {
		padding: 10px 12px;
		border-radius: 10px;
		background: var(--sunk);
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.tiles dd {
		margin: 0;
		font-weight: 600;
		display: flex;
		flex-direction: column;
	}
	.tiles small {
		font-weight: 400;
		color: var(--muted);
	}
	.state {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		font-weight: 600;
	}
	.dot {
		width: 8px;
		height: 8px;
		border-radius: 50%;
		background: var(--muted);
	}
	.s-running .dot {
		background: var(--grass);
	}
	.s-idle .dot {
		background: var(--accent);
	}
	.s-paused .dot {
		background: var(--danger);
	}
	.s-closed {
		color: var(--muted);
	}
	.recent {
		margin: 0;
		padding: 0;
		list-style: none;
		display: flex;
		flex-direction: column;
	}
	.recent li {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 7px 0;
		font-size: 13px;
		border-bottom: 1px solid var(--border);
	}
	.recent li:last-child {
		border-bottom: 0;
	}
	.recent .icon {
		width: 24px;
		height: 24px;
		display: grid;
		place-items: center;
		flex: none;
	}
	.recent .what {
		flex: 1;
		min-width: 0;
	}
	.recent .muted {
		white-space: nowrap;
	}
	/* Link cable (accent edge) and God message (purple edge) are panels of their own. */
	.club {
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.club-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
	}
	.club dl {
		margin: 0;
		display: grid;
		gap: 4px;
		font-size: 13px;
	}
	.club dl div {
		display: flex;
		gap: 8px;
	}
	.club dt {
		color: var(--muted);
		min-width: 80px;
	}
	.club dd {
		margin: 0;
	}
	.club p {
		margin: 0;
		font-size: 12px;
	}
	.club .warn {
		color: var(--warning, #e0b228);
	}
	.seg {
		display: grid;
		grid-template-columns: repeat(3, 1fr);
		gap: 4px;
		padding: 3px;
		border: 1px solid var(--border);
		border-radius: 10px;
	}
	.seg button {
		border: none;
		border-radius: 7px;
		padding: 6px 0;
		background: transparent;
		color: var(--text);
		font: 600 13px var(--body-font);
		cursor: pointer;
	}
	.seg button.sel {
		background: var(--accent);
		color: var(--accent-contrast, #1a1a1a);
	}
	.god {
		display: flex;
		flex-direction: column;
		gap: 10px;
		border: 1px solid color-mix(in srgb, #8b5cf6 45%, var(--border));
		background: color-mix(in srgb, #8b5cf6 6%, transparent);
	}
	.god h2 {
		margin: 0;
		color: #8b5cf6;
	}
	.prayers {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		gap: 6px;
	}
	.prayers li {
		display: flex;
		align-items: baseline;
		gap: 8px;
		font-size: 13px;
	}
	.pray-text {
		flex: 1;
		min-width: 0;
		overflow-wrap: anywhere;
		font-style: italic;
	}
	.answer {
		border: none;
		background: none;
		padding: 0;
		color: #8b5cf6;
		font: 600 12px var(--body-font);
		cursor: pointer;
	}
	.god form {
		display: flex;
		flex-direction: column;
		gap: 8px;
	}
	.god textarea {
		resize: vertical;
		font: inherit;
		padding: 10px 12px;
		border-radius: 8px;
		border: 1px solid var(--border-strong);
		background: var(--sunk);
		color: var(--text);
	}
	.god textarea:focus-visible {
		outline: 2px solid #8b5cf6;
		outline-offset: 1px;
	}
	.small {
		font-size: 12px;
	}
	.send {
		height: 34px;
		padding: 0 16px;
		border-radius: 8px;
		border: 1px solid #a78bfa;
		background: linear-gradient(180deg, #7c4dff, #5b2fd1);
		color: #fff;
		font-weight: 600;
		cursor: pointer;
		box-shadow: 0 0 14px rgb(124 77 255 / 0.45);
	}
	.send:disabled {
		opacity: 0.45;
		cursor: not-allowed;
		box-shadow: none;
	}
	.send:focus-visible {
		outline: 3px solid #c4b5fd;
		outline-offset: 2px;
	}
	.chips {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
		margin-top: 6px;
	}
	.chip {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		padding: 3px 10px;
		border-radius: 999px;
		background: var(--sunk);
		border: 1px solid var(--border);
		font-size: 12px;
		font-weight: 600;
	}
	.chip.game {
		border-color: var(--cart, var(--border));
		color: var(--cart, var(--text));
	}
	.chip .dot {
		width: 7px;
		height: 7px;
	}
	.chip.on .dot {
		background: var(--grass);
	}
	.score {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 12px;
	}
	.score > div {
		display: flex;
		flex-direction: column;
		gap: 2px;
	}
	.big {
		font-size: 28px;
		font-weight: 700;
		line-height: 1.1;
	}
	.big small {
		font-size: 14px;
		font-weight: 500;
		color: var(--muted);
	}
	.bar {
		display: block;
		height: 6px;
		border-radius: 3px;
		background: var(--border);
		overflow: hidden;
	}
	.bar span {
		display: block;
		height: 100%;
		border-radius: 3px;
		background: var(--accent);
	}
	.tiles.three {
		grid-template-columns: repeat(auto-fill, minmax(130px, 1fr));
	}
	.tiles .bar {
		margin-top: 4px;
		height: 4px;
		background: var(--border);
	}
	.party {
		display: flex;
		flex-direction: column;
		gap: 8px;
		padding-right: 8px; /* room for the tier tags sticking out of the right-hand cards (the pane scrolls, so clips) */
	}
	/* Phones: the player's header as a centred stack (avatar, name, e-mail, chips), Public profile full width. */
	@media (max-width: 760px) {
		.who {
			flex-direction: column !important;
			text-align: center;
			gap: 10px;
		}
		.who .grow {
			align-items: center;
			width: 100%;
		}
		.who .muted {
			overflow-wrap: anywhere;
		}
		.chips {
			justify-content: center;
		}
		.actions {
			justify-content: center;
		}
	}
</style>
