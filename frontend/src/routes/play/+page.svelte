<!-- /play: the player's own game (location sign, screen, pad); the Link cable and "Your run" cards; one card with
     Scoreboard / Activity / Chat tabs. Desktop = three columns (frontend/design/PlayV2.mock.html, #play), two with the
     board underneath on tablets; phone = the screen with one panel under it (Play, Link cable, Your run, Scoreboard,
     Activity, Chat: picked from the header's burger menu, the same on every page), a challenge comes up as a bottom sheet and a linked session
     as a banner over the screen. Held sideways, Link / Scores / Chat are sheets opened from an icon rail. -->
<script lang="ts">
	import { config, feature } from '#lib/config.svelte.ts';
	import LocationMap from '#lib/components/LocationMap.svelte';
	import Name from '#lib/components/Name.svelte';
	import { goto } from '$app/navigation';
	import { dexBanners } from '#lib/dex.svelte.ts';
	import { controls } from '#lib/controls.svelte.ts';
	import PlayStrips from '#lib/components/PlayStrips.svelte';
	import Coach from '#lib/components/Coach.svelte';
	import NoteComposer from '#lib/components/NoteComposer.svelte';
	import DailyRewards from '#lib/components/DailyRewards.svelte';
	import AaaaPlusWin from '#lib/components/AaaaPlusWin.svelte';
	import EndOfService from '#lib/components/EndOfService.svelte';
	import StirsNotice from '#lib/components/StirsNotice.svelte';
	import GlitchNotice from '#lib/components/GlitchNotice.svelte';
	import SeasonCountdown from '#lib/components/SeasonCountdown.svelte';
	import Printout from '#lib/components/Printout.svelte';
	import MoveLearning from '#lib/components/MoveLearning.svelte';
	import BattleFoe from '#lib/components/BattleFoe.svelte';
	import WeeklyReport from '#lib/components/WeeklyReport.svelte';
	import FullscreenToggle from '#lib/components/FullscreenToggle.svelte';
	import { offer, tip, TOUR } from '#lib/tour.svelte.ts';
	import { api } from '#lib/api.ts';
	import { on } from '#lib/events.ts';
	import { isEmote, mentions } from '#lib/chat/bubble.ts';
	import { loadMe, session } from '#lib/session.svelte.ts';
	import { currentShell, shellOwner, wearVersion } from '#lib/shell.svelte.ts';
	import { inkFor } from '#lib/shells.ts';
	import Chat from '#lib/components/Chat.svelte';
	import QuickChat from '#lib/components/QuickChat.svelte';
	import GameScreen from '#lib/components/GameScreen.svelte';
	import ResetControl from '#lib/components/ResetControl.svelte';
	import SpeedControl from '#lib/components/SpeedControl.svelte';
	import GameStatus from '#lib/components/GameStatus.svelte';
	import GameToasts from '#lib/components/GameToasts.svelte';
	import ChatOverlay from '#lib/components/ChatOverlay.svelte';
	import ChatOverlayToggle from '#lib/components/ChatOverlayToggle.svelte';
	import PokedexBanner from '#lib/components/PokedexBanner.svelte';
	import Gamepad from '#lib/components/Gamepad.svelte';
	import GamePicker from '#lib/components/GamePicker.svelte';
	import type { Cartridge } from '#lib/cartridges.ts';
	import LinkPanel from '#lib/components/LinkPanel.svelte';
	import LinkFinder from '#lib/components/LinkFinder.svelte';
	import Scoreboard from '#lib/components/Scoreboard.svelte';
	import Activity from '#lib/components/Activity.svelte';
	import { fitItems } from '#lib/fit.ts';
	import Avatar from '#lib/components/Avatar.svelte';
	import LinkChallenge from '#lib/components/LinkChallenge.svelte';
	import { board } from '#lib/board.svelte.ts';
	import { act, clock, link, since } from '#lib/link.svelte.ts';
	import { handlesOf, nameOf } from '#lib/pictures.svelte.ts';
	import SoundControl from '#lib/components/SoundControl.svelte';
	import AppHeader from '#lib/components/AppHeader.svelte';
	import { isChatKey, place, versionOf } from '#lib/play.ts';
	import { keys } from '#lib/keys.svelte.ts';
	import ShellPicker from '#lib/components/ShellPicker.svelte';
	import ViewportDebug from '#lib/components/ViewportDebug.svelte';
	import KonamiOpera from '#lib/components/KonamiOpera.svelte';
	import { page } from '$app/state';
	import { tick } from 'svelte';
	import { closeDexCards } from '#lib/dexhover.svelte.ts';

	type Tab = 'play' | 'link' | 'run' | 'scores' | 'activity' | 'chat';
	/** Landscape sheets' titles. */
	const SHEET_TITLES: Record<Tab, string> = { play: '', link: 'Link cable', run: 'Your run', scores: 'Scoreboard', activity: 'Activity', chat: 'Chat' };
	// ?panel=<id>: the burger menu on another page opened one of /play's panels.
	const PANEL_IDS: Tab[] = ['play', 'link', 'run', 'scores', 'activity', 'chat'];
	const asked = page.url.searchParams.get('panel') as Tab | null;
	let tab = $state<Tab>(asked && PANEL_IDS.includes(asked) ? asked : 'play');
	let screen = $state<ReturnType<typeof GameScreen>>();
	let talking = $state(false);
	function talk() {
		if (link.state?.session || !screen?.nearby().length) return false;
		talking = true;
		return true;
	}
	$effect(() => {
		if (link.state?.session) talking = false;
	});
	// B closes "Link with a nearby player" (A opened it); otherwise, within 3 steps of other Pibs, it waves at them
	// (POST /wave/{id}): rings and a 👋 out of you on both screens.
	function pressB() {
		if (talking) return void (talking = false);
		if (link.state?.session) return;
		for (const id of screen?.waveable() ?? []) api('POST', `/wave/${encodeURIComponent(id)}`).catch(() => {});
	}
	// First-time help on upright phones (lib/tour.svelte.ts): the tour once the Game Boy is up, then tips as things
	// first come up.
	$effect(() => {
		if (!me || !myGame?.game) return;
		const t = setTimeout(() => offer('tour', TOUR), 1500);
		return () => clearTimeout(t);
	});
	$effect(() => {
		if (tab === 'link') tip('link');
		else if (tab === 'run') tip('run');
	});
	$effect(() => {
		if (screen?.nearby().length) tip('nearby');
	});
	// The desktop's right-hand card.
	type SideTab = 'scores' | 'activity' | 'chat';
	let sideTab = $state<SideTab>('scores');
	const SIDE_TABS: { id: SideTab; label: string }[] = [
		{ id: 'scores', label: 'Scoreboard' },
		{ id: 'activity', label: 'Activity' },
		{ id: 'chat', label: 'Chat' }
	];

	// Phone held sideways: an icon rail (static SVG paths, not user content) with badges for what changed elsewhere.
	const TABS: { id: Tab; label: string; icon: string }[] = [
		{ id: 'link', label: 'Link', icon: '<path d="M8 3v4m8-4v4M6 7h12v4a6 6 0 0 1-12 0z"/><path d="M12 17v4"/>' },
		{ id: 'run', label: 'Your run', icon: '<path d="M8 21h8M12 17v4M7 4h10v5a5 5 0 0 1-10 0z"/><path d="M17 5h3v2a3 3 0 0 1-3 3M7 5H4v2a3 3 0 0 0 3 3"/>' },
		{ id: 'scores', label: 'Scores', icon: '<path d="M6 20v-8m6 8V4m6 16v-5"/>' },
		{ id: 'activity', label: 'Activity', icon: '<path d="M3 12h4l3-8 4 16 3-8h4"/>' },
		{ id: 'chat', label: 'Chat', icon: '<path d="M21 12a8 8 0 0 1-11.6 7.1L4 20l1-4.6A8 8 0 1 1 21 12z"/>' }
	];
	// Keep the phone's screen awake while /play is open and visible (Screen Wake Lock; ignored where unsupported).
	$effect(() => {
		if (!me || !('wakeLock' in navigator)) return;
		let lock: WakeLockSentinel | null = null;
		const request = () => {
			if (document.visibilityState === 'visible') navigator.wakeLock.request('screen').then((l) => (lock = l)).catch(() => {});
		};
		request();
		document.addEventListener('visibilitychange', request);
		return () => {
			document.removeEventListener('visibilitychange', request);
			lock?.release();
		};
	});

	// Phone layout (portrait, or held sideways): tabs instead of columns.
	const PHONE = '(max-width: 760px), (orientation: landscape) and (max-height: 520px)';
	let phone = $state(typeof matchMedia !== 'undefined' && matchMedia(PHONE).matches);
	$effect(() => {
		const q = matchMedia(PHONE);
		const onChange = () => (phone = q.matches);
		q.addEventListener('change', onChange);
		return () => q.removeEventListener('change', onChange);
	});
	// Landscape (phone held sideways): Link, Scores and Chat are sheets over the game; a tap outside the sheet and the
	// rail closes it.
	const LANDSCAPE = '(orientation: landscape) and (max-height: 520px)';
	let landscape = $state(typeof matchMedia !== 'undefined' && matchMedia(LANDSCAPE).matches);
	$effect(() => {
		const q = matchMedia(LANDSCAPE);
		const onChange = () => (landscape = q.matches);
		q.addEventListener('change', onChange);
		return () => q.removeEventListener('change', onChange);
	});
	function closeSheetOnOutsideTap(e: PointerEvent) {
		if (!landscape || tab === 'play') return;
		const t = e.target as Element;
		if (t.closest('.mid, .board, .tabs, header, .shells, .challenge')) return; // sheet, rail, corners, colour picker, challenge
		e.preventDefault();
		e.stopPropagation(); // the tap only closes the sheet; it must not also press a game button
		swallowClick = true; // A/B/Start/Select act on the click that follows
		setTimeout(() => (swallowClick = false), 500); // no click came (a drag): don't eat the next real one
		tab = 'play';
	}
	let swallowClick = false;

	// The pad's unread bubble: open the chat with the cursor in the message box; Enter sends and Esc leaves, both giving
	// the keys back to the game (Chat.svelte blurs the box).
	async function openChat() {
		if (phone) tab = 'chat';
		else sideTab = 'chat';
		await tick();
		document.getElementById('chat-input')?.focus();
	}
	// The scoreboard, activity and chat keys (1, 2 and 3 unless changed): that panel, as its tab or menu entry does.
	// The chat key (M): a box to write one message (QuickChat), whatever panel is open.
	let quick = $state<ReturnType<typeof QuickChat>>();
	function chatKey(e: KeyboardEvent) {
		for (const [which, panel] of [['scores', 'scores'], ['activity', 'activity'], ['chatTab', 'chat']] as const) {
			if (!isChatKey(e, keys.bindings, which)) continue;
			e.preventDefault();
			if (phone) tab = panel;
			else sideTab = panel;
			return;
		}
		if (!isChatKey(e, keys.bindings)) return;
		e.preventDefault(); // or the letter lands in the message box
		quick?.open();
	}
	function swallowClosingClick(e: MouseEvent) {
		if (!swallowClick) return;
		swallowClick = false;
		e.preventDefault();
		e.stopPropagation();
	}

	let unreadChat = $state(0);
	let mentioned = $state(false); // an unread line tags the player: the badges say "@" instead of a count
	const chatBadge = $derived(mentioned && unreadChat ? '@' : unreadChat);
	let newScores = $state(false);
	const chatShown = $derived(phone ? tab === 'chat' : sideTab === 'chat');
	const scoresShown = $derived(phone ? tab === 'scores' || tab === 'activity' : sideTab !== 'chat');
	const badges = $derived<Partial<Record<Tab, number | boolean | string>>>({ scores: newScores, chat: chatBadge });
	$effect(() => {
		if (chatShown) {
			unreadChat = 0;
			mentioned = false;
		}
		if (scoresShown) newScores = false;
	});
	// Upright phones: the panel under the screen follows a sideways drag, with the next / previous one (menu order)
	// coming in beside it, in a loop; let go past a third of the width (or flick) and it moves on, else it springs back. Not
	// from the screen, the game's own buttons, a text field, a dialog or anything that scrolls sideways itself: those
	// keep their gestures. Vertical moves stay native scrolling (touch-action: pan-y on the panels). Panels are found
	// by data-panel; while dragging, the neighbour is shown with inline styles over the same box, then the tab switches.
	let mainEl = $state<HTMLElement>();
	// The Play panel may shrink (its strips giving way) down to the controller's own height, never below it.
	let padEl = $state<HTMLDivElement>();
	let padH = $state(0);
	$effect(() => {
		const el = padEl;
		if (!el) return;
		const watch = new ResizeObserver(() => (padH = el.offsetHeight));
		watch.observe(el);
		return () => watch.disconnect();
	});
	// How much height this screen leaves for strips (Settings lets the player pick that many): the Play panel takes all
	// the height under the screen, the controller its own share. Only while it is shown, on upright phones.
	let playPanelEl = $state<HTMLDivElement>();
	$effect(() => {
		const el = playPanelEl;
		if (!el) return;
		const watch = new ResizeObserver(() => {
			if (!phone || landscape || !el.offsetHeight || !padEl) return;
			controls.room = Math.max(0, el.clientHeight - padEl.offsetHeight - 8);
		});
		watch.observe(el);
		return () => watch.disconnect();
	});
	type Drag = { x: number; y: number; t: number; lock?: 'x' | 'y'; cur?: HTMLElement; nb?: HTMLElement | null; next?: Tab; w?: number; dx?: number };
	let drag: Drag | null = null;
	const GAP = 12;
	function scrollsX(el: Element | null) {
		for (; el && el !== mainEl; el = el.parentElement) {
			const o = getComputedStyle(el).overflowX;
			if ((o === 'auto' || o === 'scroll') && el.scrollWidth > el.clientWidth + 1) return true;
		}
		return false;
	}
	const panelEl = (id: Tab) => mainEl?.querySelector<HTMLElement>(`[data-panel="${id}"]`) ?? null;
	function clearDrag(d: Drag) {
		for (const el of [d.cur, d.nb]) if (el) el.removeAttribute('style');
	}
	function swipeStart(e: TouchEvent) {
		if (drag) clearDrag(drag);
		drag = null;
		if (!phone || landscape || e.touches.length !== 1) return;
		const t = e.target as Element;
		if (!t.closest('[data-panel]') || t.closest('.dpad, .ab, .meta, input, textarea, select, dialog') || scrollsX(t)) return;
		drag = { x: e.touches[0].clientX, y: e.touches[0].clientY, t: e.timeStamp };
	}
	function swipeMove(e: TouchEvent) {
		const d = drag;
		if (!d || d.lock === 'y') return;
		const dx = e.touches[0].clientX - d.x;
		const dy = e.touches[0].clientY - d.y;
		if (!d.lock) {
			if (Math.abs(dx) < 10 && Math.abs(dy) < 10) return;
			d.lock = Math.abs(dx) > Math.abs(dy) ? 'x' : 'y';
			if (d.lock === 'y') return;
			const cur = panelEl(tab);
			if (!cur) return (drag = null);
			closeDexCards(); // a drag that began on a Pokémon opened its card: the panel is moving away
			d.cur = cur;
			d.w = cur.offsetWidth;
		}
		// A loop: past Chat comes Play again, and before Play comes Chat.
		const n = PANEL_IDS.length;
		const next = PANEL_IDS[(PANEL_IDS.indexOf(tab) + (dx < 0 ? 1 : -1) + n) % n];
		if (next !== d.next) {
			if (d.nb) d.nb.removeAttribute('style');
			d.next = next;
			d.nb = next ? panelEl(next) : null;
			if (d.nb && d.cur) {
				// The neighbour over the current panel's box, so both slide as one strip.
				const c = d.cur;
				Object.assign(d.nb.style, {
					display: 'flex',
					position: 'absolute',
					top: `${c.offsetTop}px`,
					left: `${c.offsetLeft}px`,
					width: `${c.offsetWidth}px`,
					height: `${c.offsetHeight}px`
				});
			}
		}
		d.dx = d.nb ? dx : dx / 3; // a panel missing from the page only gives a little
		d.cur!.style.translate = `${d.dx}px 0`;
		if (d.nb) d.nb.style.translate = `${d.dx + (dx < 0 ? 1 : -1) * (d.w! + GAP)}px 0`;
	}
	function swipeEnd(e: TouchEvent) {
		const d = drag;
		drag = null;
		if (!d?.cur || d.lock !== 'x') return;
		const dx = d.dx ?? 0;
		const fast = Math.abs(dx) > 40 && e.timeStamp - d.t < 250;
		const go = !!d.nb && (Math.abs(dx) > d.w! / 3 || fast);
		const calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
		const sign = dx < 0 ? -1 : 1;
		const settle = (el: HTMLElement, to: number) => {
			el.style.transition = calm ? '' : 'translate 0.22s ease-out';
			el.style.translate = `${to}px 0`;
		};
		settle(d.cur, go ? sign * (d.w! + GAP) : 0);
		if (d.nb) settle(d.nb, go ? 0 : -sign * (d.w! + GAP));
		setTimeout(async () => {
			if (go) tab = d.next!;
			await tick();
			clearDrag(d);
		}, calm ? 0 : 220);
	}
	const linkOn = $derived(tab === 'link');
	const runOn = $derived(tab === 'run');
	$effect(() => {
		const offs = [
			on('CHAT_MESSAGE', (m: { kind: string; text: string; user: string }) => {
				// Other people's messages, not the player's own, system lines or emotes.
				if (!chatShown && m.kind === 'USER' && m.user !== session.me?.id && !isEmote(m.text)) {
					unreadChat++;
					if (session.me && mentions(m.text, handlesOf(session.me.id))) mentioned = true;
				}
			}),
			// An admin reset this player's run: back to the game picker.
			on('PLAYER_RESET', (e: { user: string }) => {
				if (myGame && e.user === me?.id) myGame = { ...myGame, game: null };
			}),
			on('PROGRESS', () => {
				if (!scoresShown) newScores = true; // a new line in the activity feed
			})
		];
		return () => offs.forEach((off) => off());
	});

	// Desktop looks the same on every monitor: the layout is designed at a laptop's size and the whole page is
	// zoomed to fit the window (an office monitor renders like the laptop at ~120%, a small window shrinks it), so
	// nothing ever scrolls. The spare width of a wider window goes to the Pokédex banners. Between 0.6 and 1.6.
	const DESKTOP = '(min-width: 1100px) and (min-height: 600px)';
	const REF_W = 1728;
	const REF_H = 968;
	let uiZoom = $state(1);
	let pageH = $state(0);
	$effect(() => {
		const fit = () => {
			uiZoom = matchMedia(DESKTOP).matches
				? Math.min(1.6, Math.max(0.6, Math.min(innerWidth / REF_W, innerHeight / REF_H)))
				: 1;
			pageH = innerHeight / uiZoom;
		};
		fit();
		addEventListener('resize', fit);
		return () => removeEventListener('resize', fit);
	});

	// The screen frame sizes itself to the height left over; on desktop the controller matches its width.
	let screenSlot = $state<HTMLDivElement>();
	// Desktop: the game column is as wide as the biggest screen that fits the height left after the location sign
	// and the controller's own height, capped by the width the row leaves after the other two columns' minimums
	// (340 + 360), the two 24px gaps and main's 32px side padding. The screen slot gets exactly the bezel's height;
	// whatever height is left (when the width cap wins) goes to the controller, which stretches: never a gap between
	// screen and controls. Bezel: 32px of padding across, 68px of padding + LIVE strip down, the LCD 160:144.
	let gameEl = $state<HTMLElement>();
	let mainW = $state(0);
	let fit = $state({ w: 0, slot: 0 });
	function measure() {
		const g = gameEl;
		if (!g) return;
		const pad = g.querySelector<HTMLElement>('.pad');
		const shell = pad?.querySelector<HTMLElement>('.shell');
		const parts = shell ? [...shell.children].filter((c) => getComputedStyle(c).position !== 'absolute') : [];
		if (!pad || !shell || !parts.length) return;
		const cs = getComputedStyle(shell);
		const shellH = parseFloat(cs.paddingTop) + parseFloat(cs.paddingBottom) + parts.reduce((h, c) => h + (c as HTMLElement).offsetHeight, 0) + (parts.length - 1) * parseFloat(cs.rowGap || '0');
		const padExtra = [...pad.children].filter((c) => c !== shell).reduce((h, c) => h + (c as HTMLElement).offsetHeight, 0);
		const shown = [...g.children].filter((c) => getComputedStyle(c).display !== 'none') as HTMLElement[];
		const others = shown.filter((c) => c !== screenSlot && c !== pad).reduce((h, c) => h + c.offsetHeight, 0);
		const gaps = (shown.length - 1) * parseFloat(getComputedStyle(g).rowGap || '0');
		const avail = g.clientHeight - others - gaps - shellH - padExtra - 2; // height the screen slot may take (2px for rounding)
		const cap = mainW ? mainW - 64 - 48 - 340 - 360 : Infinity;
		const w = Math.max(0, Math.round(Math.min(((avail - 68) * 160) / 144 + 32, cap)));
		fit = { w, slot: Math.round(((w - 32) * 144) / 160 + 68) };
	}
	$effect(() => {
		if (!gameEl) return;
		void mainW;
		void where.city; // the location sign coming or going changes the height left
		void link.state?.session;
		queueMicrotask(measure); // after the sign is (un)rendered
		const watch = new ResizeObserver(() => measure());
		watch.observe(gameEl);
		return () => watch.disconnect();
	});
	let frameWidth = $state(0);
	$effect(() => {
		const frame = screenSlot?.querySelector('.bezel');
		if (!frame) return;
		const watch = new ResizeObserver(([e]) => (frameWidth = Math.round(e.borderBoxSize[0].inlineSize)));
		watch.observe(frame);
		return () => watch.disconnect();
	});

	const me = $derived(session.me);
	// Where the player is, from their scoreboard row (the location sign over the screen).
	const myRow = $derived(board.rows.find((r) => r.userId === me?.id));
	const where = $derived(place(myRow?.location));
	let loadFailed = $state(false);
	// The player's own cartridge: null until /me/game answers, then `game` is null until they pick one.
	let myGame = $state<{ game: string | null; available: Cartridge[]; speed: number | null } | null>(null);

	$effect(() => {
		loadMe()
			.then((m) => {
				if (!m) goto('/');
			})
			.catch(() => (loadFailed = true));
	});

	// Only once signed in.
	$effect(() => {
		if (me) api<NonNullable<typeof myGame>>('GET', '/me/game').then((g) => (myGame = g));
	});
	// Cartridge id -> name, for "Pokémon Gold" next to other players.
	$effect(() => {
		if (myGame) board.names = Object.fromEntries(myGame.available.map((c) => [c.id, c.name]));
	});
	// A pad nobody picked a colour for wears the player's version.
	$effect(() => shellOwner(me?.id));
	$effect(() => {
		if (myGame?.game) wearVersion(versionOf(myGame.game, Object.fromEntries(myGame.available.map((c) => [c.id, c.name]))));
	});
</script>

<svelte:window onkeydown={chatKey} onpointerdowncapture={closeSheetOnOutsideTap} onclickcapture={swallowClosingClick} />
{#if feature('chat') || feature('prayers')}<QuickChat bind:this={quick} />{/if}

{#if me && myGame && !myGame.game}
	<AppHeader {me} />
	<GamePicker available={myGame.available} onpicked={(g) => (myGame = { ...myGame!, game: g })} />
{:else if me && myGame}
	<div class="page play-root" class:sheet-open={landscape && tab !== 'play'} style:zoom={uiZoom === 1 ? null : uiZoom} style:--page-h={uiZoom === 1 ? null : `${pageH}px`} style:--plate={currentShell.value.shell} style:--plate-ink={inkFor(currentShell.value.shell)}>
		<AppHeader {me} panel={tab} onpanel={(id) => (tab = id as Tab)} badges={{ activity: newScores, chat: chatBadge }} />

		<div class="stage">
			<aside class="dex" class:off-dex={!dexBanners.on} aria-label="Pokédex, first half"><PokedexBanner half={1} /></aside>
		<main class:pad-low={controls.low} bind:clientWidth={mainW} bind:this={mainEl} ontouchstart={swipeStart} ontouchmove={swipeMove} ontouchend={swipeEnd} ontouchcancel={swipeEnd}>
			<section class="game" aria-label="Game" bind:this={gameEl} style:--frame-w={frameWidth ? `${frameWidth}px` : null} style:--game-w={fit.w > 0 ? `${fit.w}px` : null} style:--slot-h={fit.slot > 68 ? `${fit.slot}px` : null}>
				{#if link.state?.session}
					{@const ls = link.state.session}
					<div class="linked-banner">
						<span class="pair" aria-hidden="true"><Avatar user={me.id} /><span class="cable"></span><Avatar user={ls.peer} /></span>
						<span class="lb-text"
							><b>Linked with <Name user={ls.peer} /></b><span>{ls.kind === 'TRADE' ? 'Trade' : 'Battle'} · linked {clock(since(ls.since))}</span></span
						>
						<button type="button" class="unplug" onclick={() => act('DELETE', '/link/session')}>Unplug</button>
					</div>
				{/if}
				{#if link.state?.session || where.city}
					{@const ls = link.state?.session}
					{@const label = ls ? (ls.kind === 'TRADE' ? 'Trade Center' : 'Colosseum') : where.city}
					<p class="sign" class:linked={!!ls}>
						<LocationMap user={me.id} {label}>
						<svg viewBox="0 0 20 20" fill="currentColor" aria-hidden="true"
							><path d="M10 1a6 6 0 0 0-6 6c0 4.5 6 12 6 12s6-7.5 6-12a6 6 0 0 0-6-6zm0 8.5A2.5 2.5 0 1 1 10 4.5a2.5 2.5 0 0 1 0 5z" /></svg
						>
						<span class="sr-only">You are at </span>
						<span class="place pixel">{label.toUpperCase()}</span>
						{#if ls || where.spot}<span class="sub">{ls ? `Cable Club · with ${nameOf(ls.peer)}` : where.spot}</span>{/if}
						</LocationMap>
					</p>
				{/if}
				<div class="screen-slot" bind:this={screenSlot}>
					<GameScreen bind:this={screen}>
						{#snippet leading()}<BattleFoe mode="chip" />{#if config.fast > 1}<SpeedControl speed={myGame?.speed} />{/if}<ResetControl />{/snippet}
						{#snippet controls()}<span class="bezel-controls"><ChatOverlayToggle /><SoundControl /><FullscreenToggle /></span>{/snippet}
					</GameScreen>
					<GameToasts />
					<MoveLearning />
					{#if feature('chat')}<ChatOverlay hidden={chatShown} />{/if}
				</div>
				<nav class="tabs" aria-label="Panels">
					{#each TABS.filter((t) => (t.id !== 'chat' || feature('chat')) && (t.id !== 'link' || feature('link-cable'))) as t (t.id)}
						{@const badge = badges[t.id]}
						<button
							type="button"
							aria-pressed={tab === t.id}
							aria-label="{t.label}{badge === '@' ? ', you were mentioned' : badge ? `, ${typeof badge === 'number' ? `${badge} new` : 'new'}` : ''}"
							onclick={() => (tab = t.id)}
						>
							<svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
								>{@html t.icon}</svg
							>
							<span>{t.label}</span>
							{#if badge}<span class="badge" aria-hidden="true">{typeof badge === 'number' ? (badge > 99 ? '99+' : badge) : badge === '@' ? '@' : ''}</span>{/if}
						</button>
					{/each}
					<span class="rail-picker"><ShellPicker /></span>
				</nav>
				<!-- The Play panel: the controller and, on upright phones, the strips the player picked (one swipe unit). -->
				<div class="play-panel" data-panel="play" bind:this={playPanelEl} class:off={tab !== 'play'} style:--pad-h={padH ? `${padH}px` : null}>
					<div class="pad" bind:this={padEl}>
						<Gamepad {talk} onb={pressB} unread={chatBadge} onchat={openChat} />
					</div>
					<PlayStrips onactivity={() => (tab = 'activity')} />
				</div>
			</section>
			<section class="mid" class:sheet-off={tab !== 'link' && tab !== 'run'} aria-label="Link cable and your run">
				<header class="sheet-head">
					<h2>{SHEET_TITLES[tab]}</h2>
					<button type="button" class="sheet-close" aria-label="Close {SHEET_TITLES[tab]}" onclick={() => (tab = 'play')}>
						<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
					</button>
				</header>
				<div class="slot link" data-panel="link" class:p-off={!linkOn}><MoveLearning docked /><BattleFoe mode="docked" />{#if feature('link-cable')}<LinkPanel />{:else}<p class="muted off-note">The link cable is switched off here.</p>{/if}</div>
				<div class="slot run" data-panel="run" class:p-off={!runOn}><GameStatus /></div>
			</section>
			<section class="board panel" class:sheet-off={tab !== 'scores' && tab !== 'activity' && tab !== 'chat'} aria-label="Scoreboard, activity and chat">
				<header class="sheet-head">
					<h2>{SHEET_TITLES[tab]}</h2>
					<button type="button" class="sheet-close" aria-label="Close {SHEET_TITLES[tab]}" onclick={() => (tab = 'play')}>
						<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
					</button>
				</header>
				<div class="board-tabs" role="group" aria-label="Show">
					{#each SIDE_TABS.filter((t) => t.id !== 'chat' || feature('chat')) as t (t.id)}
						{@const unread = t.id === 'chat' ? chatBadge : 0}
						<button type="button" aria-pressed={sideTab === t.id} aria-label="{t.label}{unread === '@' ? ', you were mentioned' : unread ? `, ${unread} new` : ''}" onclick={() => (sideTab = t.id)}
							>{t.label}{#if unread}<span class="count" aria-hidden="true">{typeof unread === 'number' && unread > 99 ? '99+' : unread}</span>{/if}</button
						>
					{/each}
				</div>
				<div class="pane scores-pane" data-panel="scores" class:d-off={sideTab !== 'scores'} class:p-off={tab !== 'scores'}>
					<h2 class="pane-h">Scoreboard</h2>
					<Scoreboard />
				</div>
				<div class="pane activity-pane" data-panel="activity" class:d-off={sideTab !== 'activity'} class:p-off={tab !== 'activity'}>
					<h2 class="pane-h">Activity</h2>
					{#if landscape}<div class="fit-list" use:fitItems><Activity label="Activity" /></div>{:else}<Activity label="Activity" full />{/if}
				</div>
				<div class="pane chat-pane" data-panel="chat" class:d-off={sideTab !== 'chat'} class:p-off={tab !== 'chat'}>{#if feature('chat')}<Chat />{:else}<p class="muted off-note">Chat is switched off here.</p>{/if}</div>
			</section>
		</main>
			<aside class="dex" class:off-dex={!dexBanners.on} aria-label="Pokédex, second half"><PokedexBanner half={2} /></aside>
		</div>
		{#if page.url.searchParams.has('debug')}<ViewportDebug />{/if}
	</div>
	<!-- An incoming challenge: a card in the bottom-right corner on desktop (as on every other page), a sheet on phones. -->
	{#if feature('link-cable')}<LinkChallenge sheet floating />{/if}
	{#if talking}
		<LinkFinder bind:open={talking} nearby={screen?.nearby() ?? []} />
	{/if}
	{#if feature('konami')}<KonamiOpera />{/if}
	<Coach />
	{#if feature('notes')}<NoteComposer />{/if}
	<EndOfService />
	<StirsNotice />
	<GlitchNotice />
	<SeasonCountdown />
	{#if feature('daily-rewards')}<DailyRewards />{/if}
	{#if feature('aaaa')}<AaaaPlusWin />{/if}
	<Printout />
	<BattleFoe mode="window" />
	{#if feature('weekly-report')}<WeeklyReport />{/if}
{:else if loadFailed}
	<section class="load-error" role="alert">
		<p>Couldn't load your session. The server may be restarting.</p>
		<p><a href="/" data-sveltekit-reload>Back to sign in</a> · <button type="button" onclick={() => location.reload()}>Try again</button></p>
	</section>
{/if}

<style>
	.off-note {
		padding: 16px;
		text-align: center;
	}
	.load-error {
		max-width: 420px;
		margin: 96px auto;
		padding: 0 16px;
		text-align: center;
		color: var(--muted);
	}
	.load-error button {
		background: none;
		border: none;
		padding: 0;
		color: var(--accent-text);
		text-decoration: underline;
	}
	.page {
		min-height: 100vh;
	}
	/* The location sign over the screen: pin, landmark in the pixel font, the spot inside it. */
	.sign {
		flex: none;
		margin: 0;
		/* As wide as the Game Boy screen and the controller under it (--frame-w = the bezel's measured width). */
		width: var(--frame-w, auto);
		max-width: 100%;
		align-self: center;
		box-sizing: border-box;
		display: flex;
		align-items: center;
		border-radius: 8px;
		border: 2px solid var(--border-strong);
		background: var(--sunk);
		min-width: 0;
	}
	.sign :global(.where) {
		flex: 1;
		min-width: 0;
		padding: 8px 10px;
		gap: 10px;
	}
	.sign svg {
		flex: none;
		width: 18px;
		height: 18px;
		color: var(--accent-text);
	}
	.sign .place {
		flex: 1;
		min-width: 0;
		font-size: 11px;
		line-height: 1.5;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}
	.sign .sub {
		font-size: 12px;
		color: var(--muted);
		white-space: nowrap;
	}
	.sign.linked {
		border-color: var(--link);
	}
	.sign.linked svg {
		color: var(--link);
	}
	/* Tablets: game | link + your run, the board full width underneath (the mock's 2-column step). */
	@media (min-width: 761px) and (max-width: 1099px), (min-width: 761px) and (max-height: 599px) and (min-height: 521px) {
		main {
			display: grid;
			grid-template-columns: minmax(340px, 440px) minmax(0, 1fr);
			align-items: start;
		}
		.game {
			max-width: none;
		}
		.board {
			grid-column: 1 / -1;
			contain: none;
			height: 640px;
		}
	}
	main {
		display: flex;
		flex-wrap: wrap;
		gap: 24px;
		padding: 24px 32px;
		max-width: 1440px;
		margin: 0 auto;
		box-sizing: border-box;
		/* Columns stretch to the tallest one (the game), so chat fills the rest of the screen. */
		align-items: stretch;
	}
	.game {
		flex: 1 1 520px;
		max-width: 560px;
		display: flex;
		flex-direction: column;
		gap: 16px;
		min-width: 0;
	}
	.screen-slot {
		position: relative;
	}
	/* The move learning / battle cards take the Link cable card's place on desktop and tablets. */
	@media not ((max-width: 760px) or ((orientation: landscape) and (max-height: 520px))) {
		.slot.link:has(> :global(.takeover)) > :global(:not(.takeover)) {
			display: none;
		}
	}
	/* Phones in a battle: the foe's chip stands where LIVE was. */
	.screen-slot :global(.strip .left:has(.foe-chip) .live) {
		display: none;
	}
	/* Full screen (FullscreenToggle): the bezel as large as the window allows, on black; the cards and chat bubbles
	   float over it as usual. 68px: the bezel's padding, gap and button strip. */
	.screen-slot:fullscreen {
		display: flex;
		align-items: center;
		justify-content: center;
		background: #000;
		container-type: size; /* the page's zoom skews vw / dvh here: size from the slot itself */
	}
	.screen-slot:fullscreen :global(.bezel) {
		width: calc(min(100cqw - 32px, (100cqh - 68px) * 160 / 144) + 32px) !important;
		max-width: none !important;
	}
	.screen-slot:fullscreen :global(.fit) {
		align-items: center;
		height: 100%;
		width: 100%;
	}
	.bezel-controls {
		display: flex;
		align-items: center;
		gap: 4px;
	}
	.pad {
		display: flex;
		flex-direction: column;
		gap: 12px;
	}
	/* Middle column: Link cable, then Your run. */
	.mid {
		flex: 1 1 320px;
		display: flex;
		flex-direction: column;
		gap: 16px;
		min-width: 0;
	}
	.slot {
		display: flex;
		flex-direction: column;
		min-width: 0;
	}
	/* Right column: one card, Scoreboard / Activity / Chat. */
	.board {
		flex: 1 1 340px;
		/* Its size never drives the row height: it is as tall as the game column. */
		contain: size;
		min-height: 480px;
		display: flex;
		flex-direction: column;
		min-width: 0;
		overflow: hidden;
	}
	.board-tabs {
		flex: none;
		display: flex;
	}
	.board-tabs button {
		flex: 1 1 0;
		height: 48px;
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 6px;
		border: none;
		background: transparent;
		color: var(--muted);
		font-weight: 600;
		font-size: 14px;
		box-shadow: inset 0 -1px 0 var(--border);
	}
	.board-tabs button[aria-pressed='true'] {
		color: var(--accent-text);
		box-shadow: inset 0 -3px 0 var(--accent);
	}
	.board-tabs .count {
		min-width: 18px;
		height: 18px;
		padding: 0 5px;
		box-sizing: border-box;
		border-radius: 999px;
		background: var(--danger);
		color: #fff;
		font-size: 11px;
		line-height: 18px;
	}
	.pane {
		--bleed: 20px; /* the signed-in player's scoreboard row reaches the card's edges */
		flex: 1 1 0;
		min-height: 0;
		overflow-y: auto;
		padding: 20px var(--bleed);
		display: flex;
		flex-direction: column;
	}
	.pane.d-off {
		display: none;
	}
	.chat-pane {
		padding: 0;
		overflow: hidden;
	}
	/* The Activity panel's own heading: phones only (on desktop the card's tab names it). */
	.pane-h {
		display: none;
	}
	.chat-pane > :global(*) {
		flex: 1 1 auto;
		min-height: 0;
	}
	/* Chat sits inside the tabbed card: no second card around it, and the tab names it. */
	.chat-pane :global(.chat.panel) {
		border: none;
		border-radius: 0;
		background: none;
	}
	/* The tab names it, so a header with nothing else (no admin switches) would only leave a gap. */
	.chat-pane :global(.chat.panel > header:not(:has(.filters))) {
		display: none;
	}
	.chat-pane :global(.chat.panel > header > h2) {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}
	/* The Play panel wraps the controller for phones (one swipe unit); elsewhere it adds no box. The strips are for
	   upright phones only. */
	.play-panel {
		display: contents;
	}
	.play-panel > :global(.strips) {
		display: none;
	}
	/* Phones only: the linked session over the screen (desktop shows it in the Link cable card). */
	.linked-banner {
		display: none;
	}
	.tabs {
		display: none;
	}
	/* Landscape only (beats the phone tab-bar's ".tabs button" rule). */
	.tabs .rail-picker,
	.sheet-head {
		display: none;
	}
	/* Pokédex side banners on desktop only (see the media query after the desktop one). */
	.stage {
		display: contents;
	}
	.dex {
		display: none;
	}

	/* Desktop: the page is exactly one screen tall and never scrolls. The game screen takes the height the
	   controller leaves; a column that still doesn't fit (very short windows) scrolls inside itself. */
	@media (min-width: 1100px) and (min-height: 600px) {
		/* Only while /play is shown (this CSS stays loaded after navigating to /admin). */
		:global(html:has(.play-root)),
		:global(body:has(.play-root)) {
			overflow: hidden; /* one-screen layout: the page never scrolls, only panels inside it */
		}
		.page {
			/* Zoomed (see uiZoom): px lengths are scaled by the zoom, viewport units not reliably, so the height
			   comes from JS as the window height in unzoomed px. */
			height: var(--page-h, 100dvh);
			min-height: 0;
			display: flex;
			flex-direction: column;
			overflow: hidden;
		}
		.page > :global(header) {
			flex: none;
		}
		.stage {
			display: flex;
			flex: 1 1 0;
			min-height: 0;
		}
		main {
			flex: 1 1 auto;
			min-height: 0;
			width: 100%;
			flex-wrap: nowrap;
		}
		.game,
		.mid {
			min-height: 0;
			overflow-y: auto;
		}
		/* Windows taller than the reference shape: the screen is width-bound, so the slot stops at the bezel's
		   height and screen + controller stay together, centred, instead of leaving a gap between them. */
		/* All three columns share the same top and bottom edges: the game starts at the top, the screen takes every
		   pixel of height the controller leaves, and the controller sits on the bottom edge. */
		.game {
			container-type: inline-size;
			justify-content: flex-start;
			overflow: hidden; /* sized to fit by measure(): never a scrollbar, not even for a rounding pixel */
			flex: 0 0 var(--game-w, 40%);
			min-width: 380px;
			max-width: none; /* the base 560px cap would squeeze the measured screen and open a gap */
		}
		.mid {
			flex: 1 1 0;
			min-width: 340px;
		}
		/* Your run takes exactly the height the Link cable card leaves, down to the bottom edge (level with the
		   controller and the board), and fits its contents to it (GameStatus's height queries): no scrollbar. */
		.mid > .slot.run {
			flex: 1 1 0;
			min-height: 0;
		}
		.mid > .slot.run > :global(.card) {
			flex: 1 1 0;
			min-height: 60px;
			container-type: size;
			overflow: hidden;
		}
		.board {
			flex: 1 1 0;
			min-width: 360px;
		}
		.screen-slot {
			flex: 0 0 var(--slot-h, 60%);
			min-height: 200px;
		}
		/* The controller takes whatever height is left and spreads its buttons over it. */
		.pad {
			flex: 1 1 auto;
		}
		.pad :global(.shell) {
			flex: 1 1 auto;
			justify-content: space-evenly;
		}
		.screen-slot :global(.fit) {
			container-type: size;
			/* Largest screen that fits: bezel padding 32px across, 68px of padding + LIVE strip down. */
			--bezel-width: min(100cqw, (100cqh - 68px) * 160 / 144 + 32px);
		}
		/* Every pixel of height goes to the screen: tighter page padding and controller. */
		main {
			padding-top: 16px;
			padding-bottom: 16px;
		}
		.pad :global(.shell) {
			padding: 16px 24px;
			gap: 16px;
		}
		.pad {
			width: var(--frame-w, 100%);
			min-width: min(380px, 100%); /* d-pad + A/B need this much on very short windows */
			max-width: 100%;
			align-self: center;
		}
		.board {
			min-height: 0;
		}
	}
	/* The Pokédex as two banners, first half left and second half right, on every desktop: the zoom (uiZoom) makes
	   the page at least REF_W = 1728px wide in its own px, so a 1440px window has the same room as a 1728px one.
	   Each banner gets at least 210px (for 126 entries, 5 columns of ~29px cells at the reference height); the
	   three columns shrink toward their minimum (~1290px) to make room, the banners grow into any margin left. */
	@media (min-width: 1100px) and (min-height: 600px) {
		.dex {
			display: block;
		}
		.dex.off-dex {
			display: none; /* turned off in the account menu */
		}
		.dex {
			flex: 0 1 clamp(210px, 13vw, 260px);
			min-width: 160px;
			padding: 16px 12px;
			box-sizing: border-box;
		}
		/* The columns take the whole width between the Pokédex banners; the banners keep their own width. */
		main {
			flex: 1 1 auto;
			max-width: none;
		}
	}
	:global(.page :focus-visible) {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}

	@media (max-width: 760px), (orientation: landscape) and (max-height: 520px) {
		/* Only while /play is shown (this CSS stays loaded after navigating to /admin). */
		:global(html:has(.play-root)),
		:global(body:has(.play-root)) {
			overflow: hidden;
		}
		/* The phone tab bar picks what shows, not the desktop card's tabs. */
		.board-tabs {
			display: none;
		}
		.board {
			contain: none;
		}
		.pane.d-off {
			display: flex;
		}
		.pane.p-off,
		.slot.p-off {
			display: none;
		}
		.pane {
			--bleed: 14px;
			padding: 12px var(--bleed);
		}
		.chat-pane {
			padding: 0;
		}
		.sign {
			display: none;
		}
	}
	@media (max-width: 760px) {
		/* App-like: the page is one screen tall. Tabs under the header, then the screen, then the active tab fills
		   the rest and scrolls inside itself. 100svh: the height with the browser's bars shown, measured
		   right on Android Chrome and Firefox and iOS Chrome. A fixed inset: 0 page takes the large viewport (bars
		   hidden) and innerHeight read at load can be stale, both hid the tab bar below the screen. */
		.page {
			position: fixed;
			top: 0;
			left: 0;
			right: 0;
			height: 100svh;
			min-height: 0; /* the base 100vh is the bars-hidden height on phones: it overrode every height above */
			display: flex;
			flex-direction: column;
			overflow: hidden;
		}
		.page > :global(header) {
			flex: none;
		}
		main {
			flex: 1 1 0;
			min-height: 0;
			display: flex;
			flex-direction: column;
			flex-wrap: nowrap;
			/* Full width on every tab: the desktop centring (margin: auto) made the column, and the screen in
			   it, shrink to whatever the active tab contained. */
			width: 100%;
			max-width: none;
			margin: 0;
			padding: 8px 6px calc(8px + env(safe-area-inset-bottom)); /* 8px under the header too: every gap the same */
			gap: 8px;
			position: relative; /* the panel coming in during a swipe sits over the current one's box */
			overflow-x: clip;
		}
		[data-panel] {
			touch-action: pan-y; /* sideways drags are the swipe's */
		}
		.game {
			display: contents;
		}
		.screen-slot {
			order: 0;
			flex: none;
			/* The screen is width-bound here, so every pixel of gutter is screen height: thin gutters, and a thin
			   bezel (4px sides, 6px top, 6px under the strip). Width 100vw - 12px gutter - 8px bezel; height adds
			   6 + 4 gap + 28 strip + 6 = 44px. */
			height: min(calc((100vw - 12px - 8px) * 144 / 160 + 44px), 50dvh);
		}
		.screen-slot :global(.fit) {
			container-type: size;
			--bezel-width: min(100cqw, (100cqh - 44px) * 160 / 144 + 8px);
		}
		.screen-slot :global(.fit .bezel) {
			padding: 6px 4px;
			gap: 4px;
		}
		/* Link and Scores cards and the board's panes become the tabs' contents. */
		.mid,
		.board {
			display: contents;
		}
		.pad,
		.slot,
		.pane {
			order: 1;
			flex: 1 1 0;
			min-height: 0;
			max-width: none;
			overflow-y: auto;
		}
		/* Link cable and Your run take exactly the height left under the screen and fit their contents to it (their
		   height container queries drop the least needed parts first), so they don't scroll; a card that still
		   can't fit (a long list of Pibs ready) scrolls inside itself as a last resort. */
		.slot.link,
		.slot.run {
			overflow: hidden;
		}
		.slot.link > :global(.card),
		.slot.run > :global(.card) {
			flex: 1 1 0;
			min-height: 0;
			container-type: size;
			overflow-y: auto;
		}
		.linked-banner {
			order: 0;
			flex: none;
			display: flex;
			align-items: center;
			gap: 10px;
			padding: 8px 10px;
			border: 1px solid var(--link);
			border-radius: 12px;
			background: var(--link-tint);
			font-size: 13px;
		}
		.linked-banner .pair {
			flex: 1 1 auto;
			min-width: 0;
			display: flex;
			align-items: center;
			gap: 6px;
		}
		.linked-banner .cable {
			flex: 1;
			min-width: 12px;
			height: 2px;
			background: repeating-linear-gradient(90deg, var(--link) 0 8px, transparent 8px 14px);
		}
		.lb-text {
			flex: none;
			display: flex;
			flex-direction: column;
		}
		.lb-text span {
			font-size: 12px;
			color: var(--link);
			font-variant-numeric: tabular-nums;
		}
		.unplug {
			flex: none;
			height: 36px;
			padding: 0 12px;
			border: 1px solid var(--danger);
			border-radius: 8px;
			background: transparent;
			color: var(--danger);
			font-weight: 600;
		}
		/* The controller never scrolls: it keeps its full height and the screen above gives way instead. */
		.screen-slot {
			flex: 0 1 auto;
			min-height: 120px;
		}
		/* The Play panel: the controller and the picked strips under the screen. The strips give way first when height
		   runs out (the screen only after them); the triangle in the controller (main.pad-low) puts the strips right
		   under the screen and the controller on the bottom edge. */
		.play-panel {
			order: 1;
			flex: 1 1000 auto;
			min-height: var(--pad-h, auto);
			display: flex;
			flex-direction: column;
			gap: 8px;
		}
		.play-panel > :global(.strips) {
			display: flex;
			flex: 0 1 auto;
		}
		.pad {
			order: 0; /* not the panels' order: 1 above, or the strips would always come first */
			flex: none;
			overflow: hidden;
		}
		.pad-low .play-panel > :global(.strips) {
			order: -1;
		}
		.pad-low .pad {
			margin-top: auto;
		}
		.chat-pane {
			overflow: hidden; /* the chat scrolls its own list; the message box stays at the bottom */
		}
		/* Chat: a card with its heading, as Activity (on desktop the card's tab names it, so the heading hides there). */
		.chat-pane :global(.chat.panel) {
			padding: 16px;
			gap: 12px;
			border: 1px solid var(--border);
			border-radius: 12px;
			background: var(--panel);
		}
		.chat-pane :global(.chat.panel > header),
		.chat-pane :global(.chat.panel > header:not(:has(.filters))) {
			display: flex;
			min-height: 0;
		}
		.chat-pane :global(.chat.panel > header > h2) {
			position: static;
			width: auto;
			height: auto;
			overflow: visible;
			clip-path: none;
		}
		/* Activity and Scoreboard: a card with its heading, like a profile's Recent. */
		.activity-pane,
		.scores-pane {
			padding: 16px;
			border: 1px solid var(--border);
			border-radius: 12px;
			background: var(--panel);
		}
		.pane-h {
			display: block;
			flex: none;
			margin: 0 0 12px;
			font-size: 12px;
			font-weight: 600;
			letter-spacing: 0.08em;
			text-transform: uppercase;
			color: var(--muted);
		}
		.off {
			display: none;
		}
	}
	/* Phone held sideways: a Game Boy Advance. D-pad left, screen in the middle, A/B right, Select/Start under
	   the screen; no header or tabs. The pad's own boxes become grid items via display: contents. */
	@media (orientation: landscape) and (max-height: 520px) {
		/* One rule for alignment: the screen is centred, everything else is centred in the gutter beside it
		   (d-pad over the rail on the left, A/B over Select/Start on the right; the bottom pair share a centre line). */
		.page {
			--screen-w: calc((100dvh - 16px - 76px) * 160 / 144 + 32px);
			--gutter: max(0px, calc((100vw - var(--screen-w)) / 2));
			--bottom-row: 37px; /* centre line of the rail and Select/Start, from the bottom */
		}
		.page.play-root {
			/* the screen fills the height in its own shape: the controls use the band beside it */
			--gutter: max(0px, calc((100vw - 100dvh * 160 / 144) / 2));
		}
		.page {
			height: 100dvh;
			min-height: 0;
			display: flex;
			flex-direction: column;
			overflow: hidden;
		}
		.dex,
		.off,
		.page > :global(header .brand) {
			display: none;
		}
		/* Online + account menu top-right, floating over the corner. */
		.page > :global(header) {
			position: fixed;
			inset: 8px max(12px, env(safe-area-inset-right)) auto max(12px, env(safe-area-inset-left));
			z-index: 32;
			padding: 0;
			border: none;
			background: none;
			backdrop-filter: none; /* else a blurred band over the top of the game */
			pointer-events: none;
		}
		.page > :global(header > *) {
			pointer-events: auto;
		}
		/* Online and the account menu in the top-right corner, over A/B's band; their lists open leftwards. */
		.page > :global(header) {
			justify-content: flex-end;
		}
		.page > :global(header #presence-list),
		.page > :global(header .dropdown) {
			max-height: calc(100dvh - 64px);
			overflow-y: auto;
		}
		.stage,
		.game,
		.play-panel,
		.play-panel.off,
		.pad {
			display: contents;
		}
		/* The first strip the player picked, in the top-left corner of the band beside the screen. */
		.play-panel > :global(.strips) {
			display: flex;
			position: fixed;
			z-index: 21;
			top: 8px;
			left: max(8px, env(safe-area-inset-left));
			width: calc(var(--gutter) - 16px);
		}
		.play-panel > :global(.strips .strip:not(:first-child)) {
			display: none;
		}
		main {
			flex: 1 1 0;
			min-height: 0;
			max-width: none;
			display: grid;
			grid-template-columns: 1fr auto 1fr;
			grid-template-rows: 1fr;
			grid-template-areas: 'dpad screen ab';
			align-items: center;
			justify-items: center;
			gap: 6px 12px;
			padding: 8px max(20px, env(safe-area-inset-right)) 8px max(20px, env(safe-area-inset-left));
		}
		.screen-slot {
			grid-area: screen;
			/* Full height: Select/Start sit under A/B, not under the screen. */
			height: calc(100dvh - 16px);
			width: calc((100dvh - 16px - 76px) * 160 / 144 + 32px);
		}
		.screen-slot :global(.fit) {
			container-type: size;
			--bezel-width: min(100cqw, (100cqh - 76px) * 160 / 144 + 32px);
		}
		.pad :global(.shell),
		.pad :global(.row) {
			display: contents;
		}
		/* Controls pinned near the edges, a little below the middle, where thumbs rest. */
		.pad :global(.dpad),
		.pad :global(.ab) {
			position: fixed;
			z-index: 20;
			top: 50%;
			translate: -50% -50%;
		}
		.pad :global(.dpad) {
			left: calc(var(--gutter) / 2);
		}
		.pad :global(.ab) {
			left: calc(100vw - var(--gutter) / 2);
		}
		.pad :global(.meta) {
			position: fixed;
			z-index: 20;
			left: calc(100vw - var(--gutter) / 2);
			bottom: var(--bottom-row);
			translate: -50% 50%;
			gap: 8px;
		}
		.pad :global(.controls) {
			display: none;
		}
		/* The colour picker lives inside the rail pill here, not in the pad's corner. */
		.pad :global(.picker-corner) {
			display: none;
		}
		.tabs .rail-picker {
			display: flex;
			align-items: center;
			padding: 0 4px;
		}
		/* The game as large as the height allows, in its own shape, on black; the controls float over it. With a sheet
		   open the game moves left of it (--sheet-w), still whole. */
		.screen-slot {
			position: fixed;
			inset: 0;
			z-index: 1;
			width: auto;
			height: auto;
			transition: right 0.25s ease;
		}
		.page.sheet-open .screen-slot {
			right: var(--sheet-w);
		}
		.screen-slot :global(.fit) {
			container-type: normal;
			height: 100%;
		}
		.screen-slot :global(.bezel) {
			width: 100%;
			height: 100%;
			padding: 0;
			gap: 0;
			border-radius: 0;
			align-items: center;
			justify-content: center;
			background: #000;
		}
		.screen-slot :global(.screen) {
			flex: none;
			height: 100%;
			width: auto;
			max-width: 100%;
			border-radius: 0;
		}
		.screen-slot :global(.strip) {
			position: fixed;
			top: 10px;
			left: 50%;
			translate: -50% 0;
			z-index: 33;
			min-height: 0;
			padding: 2px 12px;
			border-radius: 999px;
			background: rgb(0 0 0 / 0.5);
		}
		.pad :global(.dpad),
		.pad :global(.ab),
		.pad :global(.meta) {
			position: fixed;
			z-index: 20;
			opacity: 0.55;
		}

		/* Other tabs: an icon rail in the bottom-left corner; Link, Scores and Chat open as a sheet on the right,
		   with the game still visible. Play closes it. */
		.tabs {
			position: fixed;
			left: max(8px, calc(var(--gutter) / 2));
			bottom: var(--bottom-row);
			translate: max(-50%, calc(8px - var(--gutter) / 2)) 50%;
			z-index: 31;
			display: flex;
			gap: 2px;
			padding: 4px;
			border: 1px solid var(--border);
			border-radius: 999px;
			background: var(--panel);
			box-shadow: 0 4px 16px rgb(0 0 0 / 0.3);
		}
		.tabs button {
			position: relative;
			/* Six buttons across the band beside the screen, never over it. */
			width: clamp(28px, calc((var(--gutter) - 28px) / 6), 40px);
			height: clamp(28px, calc((var(--gutter) - 28px) / 6), 40px);
			padding: 0;
			display: flex;
			align-items: center;
			justify-content: center;
			border: none;
			border-radius: 50%;
			background: transparent;
			color: var(--muted);
		}
		.tabs button[aria-pressed='true'] {
			color: color-mix(in oklab, var(--plate, var(--accent-text)), var(--text) var(--name-dim));
			background: var(--bg);
			box-shadow: none;
		}
		.tabs button svg {
			display: block;
		}
		.tabs button span:not(.badge) {
			position: absolute;
			width: 1px;
			height: 1px;
			overflow: hidden;
			clip: rect(0 0 0 0);
		}
		.badge {
			position: absolute;
			top: 2px;
			right: 2px;
			min-width: 8px;
			height: 14px;
			padding: 0 3px;
			box-sizing: border-box;
			border-radius: 999px;
			background: var(--danger);
			color: #fff;
			font-size: 9px;
			line-height: 14px;
		}
		.badge:empty {
			width: 8px;
			height: 8px;
			padding: 0;
		}
		/* Sheets: a full-height panel on the right edge with a title and ×; the game slides left beside it. */
		.page.play-root {
			--sheet-w: min(400px, 50vw);
		}
		.mid,
		.board {
			position: fixed;
			top: 0; /* over the online/account corner, which is fine while a sheet is open */
			right: 0;
			bottom: 0;
			z-index: 33;
			width: var(--sheet-w);
			max-width: none;
			height: auto; /* not the tablet rule's 640px: wide phones held sideways match it too */
			max-height: none;
			box-sizing: border-box;
			margin: 0;
			padding: 0 max(10px, env(safe-area-inset-right)) 10px 10px;
			border: none;
			border-left: 1px solid var(--border);
			border-radius: 16px 0 0 16px;
			background: var(--bg);
			box-shadow: -8px 0 32px rgb(0 0 0 / 0.45);
			overflow-y: auto;
		}
		.board {
			padding: 0 max(0px, env(safe-area-inset-right)) 0 0;
			min-height: 0; /* the desktop minimum (480px) is taller than the sheet: it hid the message box */
		}
		.sheet-head {
			position: sticky;
			top: 0;
			z-index: 2;
			flex: none;
			display: flex;
			align-items: center;
			justify-content: space-between;
			gap: 8px;
			margin: 0 -10px;
			padding: 10px 12px 10px 16px;
			background: var(--bg);
			border-bottom: 1px solid var(--border);
		}
		.board .sheet-head {
			margin: 0;
		}
		/* One panel per sheet, fitted to its height: no scrolling (the cards drop their least needed parts, lists show
		   the rows that fit). Chat keeps its own scrolling message list. */
		.mid,
		.board {
			overflow: hidden;
		}
		.pane.d-off {
			display: flex;
		}
		.slot.p-off,
		.pane.p-off {
			display: none; /* after d-off: a pane can carry both */
		}
		.board-tabs,
		.pane-h {
			display: none;
		}
		.slot:not(.p-off) {
			flex: 1 1 0;
			min-height: 0;
			display: flex;
			flex-direction: column;
			overflow: hidden;
		}
		.slot > :global(.card) {
			flex: 1 1 0;
			min-height: 0;
			container-type: size;
			overflow: hidden;
		}
		.pane {
			overflow: hidden;
		}
		.fit-list {
			flex: 1 1 0;
			min-height: 0;
			overflow: hidden;
		}
		.sheet-head h2 {
			margin: 0;
			font-size: 15px;
			font-weight: 800;
			color: var(--text);
		}
		.sheet-close {
			display: grid;
			place-items: center;
			width: 32px;
			height: 32px;
			padding: 0;
			border: 1px solid var(--border);
			border-radius: 50%;
			background: var(--panel);
			color: var(--text);
		}
		.mid {
			gap: 10px;
		}
		.pane {
			flex: 1 1 0;
		}
		/* Sheets slide in from the right and back out (kept rendered, moved off-screen when closed). */
		.mid,
		.board {
			display: flex;
			flex-direction: column;
			transition:
				translate 0.25s ease,
				visibility 0.25s;
		}
		.mid.sheet-off,
		.board.sheet-off {
			translate: calc(100% + 24px) 0;
			visibility: hidden;
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.mid,
		.board {
			transition: none;
		}
	}
</style>
