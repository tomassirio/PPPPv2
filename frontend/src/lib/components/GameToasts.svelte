<!-- The player's own scored progress (their PROGRESS events) as a card dropping over the top of the game screen, one
     at a time, so it is seen on any tab (an @mention is MentionPing's quiet line instead). Each card: what it is as
     the games would shout it (GOTCHA!, BADGE GET!), the Pokémon's sprite or the badge from the player's ROM (else the
     tier's ball), the line itself, the points, framed in the tier's colour (tierOf); epic and legendary ones shine and
     sparkle. A bar runs down the time it stays. Text only (never HTML). Place inside a positioned container. -->
<script lang="ts">
	import { buzz } from '#lib/buzz.svelte.ts';
	import { config } from '#lib/config.svelte.ts';
	import { fly } from 'svelte/transition';
	import { backOut } from 'svelte/easing';
	import { on } from '#lib/events.ts';
	import { game, loadTiers, tiers } from '#lib/game.svelte.ts';
	import { entryRarity, JOHTO, tierOf, type Rarity, type ScoreEvent } from '#lib/play.ts';
	import { api } from '#lib/api.ts';
	import { nameOf } from '#lib/pictures.svelte.ts';
	import { REACTIONS } from '#lib/chat/messages.ts';
	import { session } from '#lib/session.svelte.ts';
	import RarityBall from '#lib/components/RarityBall.svelte';
	import { tip } from '#lib/tour.svelte.ts';
	import { giftArt } from '#lib/daily.svelte.ts';
	import { commandLine } from '#lib/chat/bubble.ts';
	import type { ChatMessage } from '#lib/chat/messages.ts';

	const SHOW_MS = 4200;
	const showMs = (e: { type: string }) => (e.type === 'ANNOUNCE' || e.type === 'GIFT_WAIT' ? 8000 : SHOW_MS); // time to read a sentence
	const still = typeof matchMedia !== 'undefined' && matchMedia('(prefers-reduced-motion: reduce)').matches;

	let queue = $state<(ScoreEvent & { src?: string })[]>([]);
	const current = $derived(queue[0]);

	// user: whose cards these are (an admin watching a player passes theirs); default the signed-in player.
	let { user: watched }: { user?: string } = $props();
	const whose = $derived(watched ?? session.me?.id);
	const mine = $derived(!watched || watched === session.me?.id);
	$effect(() =>
		on('PROGRESS', (e: ScoreEvent) => {
			if (e.user === whose) queue = [...queue, e].slice(-5);
		})
	);
	// A Mystery Gift an admin sent just landed in their PC (backend MysteryGifts).
	$effect(() =>
		on('MYSTERY_GIFT', (g: { user: string; name: string; quantity: number; pokemon?: boolean; box?: number }) => {
			if (g.user !== whose) return;
			const name = g.name.replace(/\s*\(.*\)$/, ''); // "Celebi (GS Ball, Lv 30)" -> "Celebi"
			const who = name === 'Odd Egg' ? 'An Odd Egg' : name;
			const detail = g.box ? `${who} is in your PC, Box ${g.box}: your party was full` : g.pokemon ? `${who} joined your party` : `${g.quantity}× ${name} in your PC`;
			queue = [...queue, { user: g.user, type: 'GIFT', detail, points: 0, at: Date.now(), src: giftArt(g.name)?.src }].slice(-5);
			if (mine) buzz([20, 30, 20, 30, 60]);
		})
	);
	// An event Pokémon with no room in the party or any PC box yet (the server says so every 30 minutes until it fits).
	$effect(() =>
		on('MYSTERY_GIFT_WAITING', (g: { user: string; name: string }) => {
			if (g.user !== whose) return;
			const name = g.name.replace(/\s*\(.*\)$/, '');
			const detail = `${name} is waiting for you! Your party and PC boxes are full: make room, then save.`;
			queue = [...queue, { user: g.user, type: 'GIFT_WAIT', detail, points: 0, at: Date.now(), src: giftArt(g.name)?.src }].slice(-5);
			if (mine) buzz([20, 30, 20]);
		})
	);
	// Someone Wonder Traded and got the Pokémon this player had put in the pool.
	$effect(() =>
		on('WONDER_TRADE', (t: { user: string; from: string; got: { species: number; name: string; nickname: string | null } }) => {
			if (t.from !== whose) return;
			const detail = `${nameOf(t.user)} got your ${t.got.nickname ?? t.got.name}: theirs is on its way to you`;
			queue = [...queue, { user: t.user, type: 'WONDER', detail, points: 0, at: Date.now(), src: `/api/v1/game/icons/${t.got.species}.png` }].slice(-5);
		})
	);
	// What another Pib sent for theirs just joined the party (backend WonderTrade.deliver).
	$effect(() =>
		on('WONDER_ARRIVED', (a: { user: string; from: string; got: { species: number; name: string; nickname: string | null; level: number } }) => {
			if (a.user !== whose) return;
			const detail = `${nameOf(a.from)}'s ${a.got.nickname ?? a.got.name} (Lv ${a.got.level}) joined your party. Your game was saved.`;
			queue = [...queue, { user: a.user, type: 'WONDER', detail, points: 0, at: Date.now(), src: `/api/v1/game/icons/${a.got.species}.png` }].slice(-5);
			if (mine) buzz([20, 40, 60]);
		})
	);
	// Another Pib reacted to one of this player's bloodstains (backend Bloodstains.react; first reaction each).
	$effect(() =>
		on('STAIN_REACTION', (r: { user: string; from: string; reaction: string; foe: string }) => {
			if (r.user !== whose) return;
			const face = REACTIONS.find((x) => x.id === r.reaction);
			const detail = `${nameOf(r.from)} reacted ${face?.label ?? r.reaction} to your blackout to ${r.foe}`;
			queue = [...queue, { user: r.from, type: 'STAIN', detail, points: 0, at: Date.now(), src: face?.src }].slice(-5);
		})
	);
	// The first Pib to catch a species (backend GroupDex).
	$effect(() =>
		on('DEX_FIRST', (f: { user: string; species: string }) => {
			if (f.user !== whose) return;
			queue = [...queue, { user: f.user, type: 'FIRST', detail: f.species, points: 0, at: Date.now() }].slice(-5);
		})
	);
	// An admin's /announce: a card on everyone's screen (its line in the chat too).
	$effect(() =>
		on('CHAT_MESSAGE', (m: ChatMessage) => {
			const c = m.kind === 'USER' ? commandLine(m.text) : null;
			if (c?.kind !== 'announce') return;
			queue = [...queue, { user: m.user, type: 'ANNOUNCE', detail: c.text.replace(/^📣 /, ''), points: 0, at: Date.now() }].slice(-5);
			if (mine) buzz([30, 40, 30]);
		})
	);
	$effect(() => {
		if (current && mine) tip('toast');
	});
	$effect(() => {
		if (!current || held) return; // a finger (or mouse) on the card holds it
		const t = setTimeout(() => (queue = queue.slice(1)), showMs(current));
		return () => clearTimeout(t);
	});

	// Swiped away (sideways, or up) with a finger or the mouse; let go short of it and it springs back.
	let dx = $state(0), dy = $state(0), held = $state(false), outX = $state(0);
	let start: { x: number; y: number; t: number } | null = null;
	function grab(e: PointerEvent) {
		if (e.button !== 0 || (e.target as HTMLElement).closest('.x')) return;
		start = { x: e.clientX, y: e.clientY, t: performance.now() };
		held = true;
		(e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
	}
	function drag(e: PointerEvent) {
		if (!start) return;
		dx = e.clientX - start.x;
		dy = Math.min(0, e.clientY - start.y);
	}
	function drop() {
		if (!start) return;
		const fast = Math.abs(dx) / Math.max(1, performance.now() - start.t) > 0.5;
		start = null;
		if (Math.abs(dx) > 80 || (fast && Math.abs(dx) > 20) || dy < -40) {
			outX = dy < -40 && Math.abs(dx) < 40 ? 0 : Math.sign(dx) * 360;
			queue = queue.slice(1);
		}
		dx = dy = 0;
		held = false;
	}
	$effect(() => {
		void current;
		outX = 0;
	});

	const KICKERS: Record<string, string> = {
		CAUGHT: 'Gotcha!',
		SEEN: 'New Pokédex data',
		BADGE: 'Badge get!',
		LEVEL: 'Level up!',
		ACHIEVEMENT: 'Achievement!',
		TITLE: 'New title',
		HALL_OF_FAME: 'Hall of Fame!',
		LINK_WIN: 'Link battle won!',
		LINK_LOSS: 'Link battle',
		GIFT: 'Mystery Gift!',
		WONDER: 'Wonder Trade',
		STAIN: 'Bloodstain',
		FIRST: `First ${config.brand.player} to catch it!`,
		ANNOUNCE: 'Announcement',
		GIFT_WAIT: 'Mystery Gift waiting'
	};
	// The card's main line: the thing itself, not a sentence about "You".
	function line(e: ScoreEvent): string {
		switch (e.type) {
			case 'BADGE':
				return `${e.detail} Badge`;
			case 'LEVEL':
				return `A Pokémon reached Lv. ${e.detail}`;
			case 'HALL_OF_FAME':
				return 'You became Champion';
			case 'LINK_WIN':
				return e.detail ? `You beat ${nameOf(e.detail)}` : 'You won';
			case 'LINK_LOSS':
				return e.detail ? `${nameOf(e.detail)} won this time` : 'Better luck next time';
			case 'GIFT':
				return `${e.detail}. Save to keep it!`;
			default:
				return e.detail;
		}
	}
	// A sprite for catches and sightings (the Pokédex names in the player's own summary), the badge for badges.
	const badgeArt = import.meta.glob('../assets/badges/*.png', { eager: true, import: 'default' }) as Record<string, string>;
	function icon(e: ScoreEvent & { src?: string }): string | null {
		if (e.src) return e.src;
		if (e.type === 'CAUGHT' || e.type === 'SEEN' || e.type === 'FIRST') {
			const n = game.summary?.collection.names.findIndex((name) => name?.toLowerCase() === e.detail.toLowerCase()) ?? -1;
			return n >= 0 ? `/api/v1/game/icons/${n + 1}.png` : null;
		}
		if (e.type === 'BADGE') {
			const i = JOHTO.indexOf(e.detail);
			return i >= 0 ? `/api/v1/game/badges/${i}.png` : (badgeArt[`../assets/badges/${e.detail.toLowerCase()}.png`] ?? null);
		}
		return null;
	}
	// Catches and sightings take the Pokémon's own tier (its Power Rating: legends legendary ... F common), the rest
	// their points' (tierOf).
	$effect(loadTiers);
	const tier = (e: ScoreEvent): Rarity =>
		e.type === 'FIRST' || e.type === 'ANNOUNCE' ? 'epic' : e.type === 'WONDER' ? 'rare' : e.type === 'STAIN' ? 'uncommon' : entryRarity(e, game.summary?.collection.names ?? [], tiers.list);
	const loud = (e: ScoreEvent) => tier(e) === 'epic' || tier(e) === 'legendary';
	let broken = $state(false);
	$effect(() => {
		void current;
		broken = false;
	});
</script>

<div class="toasts" role="status" aria-live="polite">
	{#if current}
		{#key current}
			{@const src = icon(current)}
			<div
				class="toast {tier(current)}"
				class:loud={loud(current)}
				class:held
				style:--show="{showMs(current)}ms"
				style:translate="{dx}px {dy}px"
				style:opacity={1 - Math.min(0.6, (Math.abs(dx) + Math.abs(dy)) / 300)}
				in:fly={{ y: -24, duration: still ? 0 : 420, easing: backOut }}
				out:fly={{ x: outX, y: outX ? 0 : -12, duration: still ? 0 : outX ? 180 : 200 }}
				role="group"
				aria-label="Notification"
				onpointerdown={grab}
				onpointermove={drag}
				onpointerup={drop}
				onpointercancel={drop}
			>
				<span class="art" aria-hidden="true">
					{#if (current.type === 'GIFT' || current.type === 'GIFT_WAIT') && !src}
						<span class="gift">🎁</span>
					{:else if current.type === 'ANNOUNCE'}
						<span class="gift">📣</span>
					{:else if src && !broken}
						<img {src} alt="" onerror={() => (broken = true)} />
					{:else}
						<RarityBall rarity={tierOf(current)} size={30} />
					{/if}
				</span>
				<span class="words">
					<span class="kicker">{KICKERS[current.type] ?? current.type.toLowerCase()}</span>
					<span class="line">{line(current)}</span>
				</span>
				{#if current.points}<span class="points">+{current.points}</span>{/if}
				{#if loud(current) && !still}
					{#each [12, 38, 64, 88] as x, i (i)}
						<span class="sparkle" style:left="{x}%" style:--d="{0.15 + i * 0.18}s" aria-hidden="true">✦</span>
					{/each}
				{/if}
				<button type="button" class="x" aria-label="Dismiss" onclick={() => (queue = queue.slice(1))}>×</button>
				<span class="timer" aria-hidden="true"></span>
			</div>
		{/key}
	{/if}
</div>
<style>
	.toasts {
		position: absolute;
		top: 12px;
		left: 50%;
		translate: -50% 0;
		width: min(92%, 400px);
		z-index: 4;
		pointer-events: none;
		display: grid;
	}
	.toast {
		--c: var(--r-common);
		grid-area: 1 / 1; /* the leaving card and the next overlap instead of stacking */
		position: relative;
		display: flex;
		align-items: center;
		gap: 12px;
		padding: 10px 14px 12px 10px;
		border-radius: 14px;
		overflow: hidden;
		background:
			linear-gradient(100deg, color-mix(in srgb, var(--c) 26%, transparent), transparent 55%),
			linear-gradient(180deg, rgb(30 34 42 / 0.74), rgb(16 19 24 / 0.74));
		backdrop-filter: blur(6px);
		-webkit-backdrop-filter: blur(6px);
		pointer-events: auto; /* the card itself can be swiped away */
		touch-action: none;
		cursor: grab;
		user-select: none;
		transition:
			translate 0.2s ease,
			opacity 0.2s ease;
		color: #fff;
		border: 2px solid var(--c);
		box-shadow:
			0 10px 28px rgb(0 0 0 / 0.45),
			0 0 0 1px rgb(0 0 0 / 0.4),
			0 0 22px color-mix(in srgb, var(--c) 35%, transparent);
	}
	.toast.uncommon {
		--c: var(--r-uncommon);
	}
	.toast.rare {
		--c: var(--r-rare);
	}
	.toast.epic {
		--c: var(--r-epic);
	}
	.toast.legendary {
		--c: var(--r-legendary);
	}
	/* The sprite or badge on a little stand of the tier's colour. */
	.art {
		flex: none;
		display: grid;
		place-items: center;
		width: 44px;
		height: 44px;
		border-radius: 50%;
		background: radial-gradient(circle at 50% 40%, color-mix(in srgb, var(--c) 45%, #fff 10%), color-mix(in srgb, var(--c) 18%, #111) 70%);
		box-shadow: inset 0 -3px 0 rgb(0 0 0 / 0.25);
		color: #fff;
	}
	.art img {
		width: 40px;
		height: 40px;
		image-rendering: pixelated;
		object-fit: contain;
		filter: drop-shadow(0 2px 0 rgb(0 0 0 / 0.35));
	}
	.gift {
		font-size: 26px;
		line-height: 1;
	}
	.words {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-direction: column;
		gap: 5px;
	}
	.kicker {
		font: 9px/1.2 var(--pixel-font);
		letter-spacing: 0.06em;
		text-transform: uppercase;
		color: color-mix(in srgb, var(--c) 75%, #fff);
	}
	.line {
		font-size: 14px;
		font-weight: 700;
		line-height: 1.25;
		overflow: hidden;
		text-overflow: ellipsis;
		display: -webkit-box;
		-webkit-line-clamp: 2;
		line-clamp: 2;
		-webkit-box-orient: vertical;
	}
	.points {
		flex: none;
		padding: 4px 8px;
		border-radius: 999px;
		background: var(--c);
		color: #14161a;
		font: 10px/1 var(--pixel-font);
	}
	/* The time the card stays, running out along its foot. */
	/* Keyboard (and mouse) dismiss; fingers swipe. */
	.x {
		position: absolute;
		top: 4px;
		right: 6px;
		width: 22px;
		height: 22px;
		padding: 0;
		border: none;
		border-radius: 50%;
		background: transparent;
		color: rgb(255 255 255 / 0.55);
		font: 700 16px/1 var(--body-font);
		cursor: pointer;
	}
	.x:hover,
	.x:focus-visible {
		color: #fff;
		background: rgb(255 255 255 / 0.12);
	}
	.x:focus-visible {
		outline: 2px solid var(--c);
	}
	.toast.held {
		transition: none;
		cursor: grabbing;
	}
	.toast.held .timer {
		animation-play-state: paused;
	}
	.timer {
		position: absolute;
		left: 0;
		bottom: 0;
		height: 3px;
		width: 100%;
		background: var(--c);
		transform-origin: left;
		animation: run var(--show) linear both;
		opacity: 0.8;
	}
	@keyframes run {
		to {
			transform: scaleX(0);
		}
	}
	/* Epic and legendary: a gleam sweeps across, sparkles pop. */
	.loud::after {
		content: '';
		position: absolute;
		inset: 0;
		background: linear-gradient(105deg, transparent 35%, rgb(255 255 255 / 0.28) 50%, transparent 65%);
		translate: -100% 0;
		animation: gleam 1.4s 0.3s ease-in-out 2;
	}
	@keyframes gleam {
		to {
			translate: 100% 0;
		}
	}
	.sparkle {
		position: absolute;
		top: 50%;
		color: #fff;
		font-size: 12px;
		text-shadow: 0 0 6px var(--c);
		opacity: 0;
		animation: pop 0.9s var(--d) ease-out both;
	}
	@keyframes pop {
		30% {
			opacity: 1;
			scale: 1.3;
		}
		to {
			opacity: 0;
			translate: 0 -26px;
			scale: 0.4;
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.timer,
		.loud::after {
			animation: none;
		}
	}
</style>
