<script lang="ts">
	// Medals beside a Pib's name: the Elite Four (bronze), then Mt. Silver's trainer: AAAA (silver), AAAA+ (gold)
	// and AAAA++ (glitched), only once earned,
	// and the longest run at #1 on the scoreboard of anyone (violet, a gold crown; it moves when someone beats it). ids: the achievement ids they hold (others are ignored); size: the medal's height in px.
	import { board } from '#lib/board.svelte.ts';
	import { session } from '#lib/session.svelte.ts';

	let { ids = [], size = 30 }: { ids?: string[]; size?: number } = $props();
	// Mt. Silver's trainer is Red until the viewer has beaten him themselves (no spoiler; as /hall-of-fame's rival).
	// Nor are AAAA+ and AAAA++ named to anyone who has not beaten them.
	const mine = $derived(board.rows.find((r) => r.userId === session.me?.id)?.medals ?? []);
	const beat = $derived(mine.includes('the-silent-summit'));
	const secret = (id: string, name: string) => (mine.includes(id) ? `Beat ${name} on Mt. Silver` : '??? on Mt. Silver');

	// Pixel art on a 14x20 grid, [x, y, w, h, part]: a striped ribbon, its clasp, the disc's rim, face, shade and shine,
	// then an emblem (a star; Mt. Silver's snowy peak).
	type Px = [number, number, number, number, string];
	const BASE: Px[] = [
		[2, 0, 4, 7, 'rb'], [8, 0, 4, 7, 'rb'], [3, 0, 2, 7, 'rb2'], [9, 0, 2, 7, 'rb2'], [4, 7, 6, 1, 'rim'],
		[4, 8, 6, 1, 'rim'], [2, 9, 10, 1, 'rim'], [1, 10, 12, 8, 'rim'], [2, 18, 10, 1, 'rim'], [4, 19, 6, 1, 'rim'],
		[4, 9, 6, 1, 'face'], [2, 10, 10, 8, 'face'], [4, 18, 6, 1, 'face'],
		[4, 17, 8, 1, 'sh'], [11, 12, 1, 5, 'sh'], [3, 10, 3, 1, 'hi'], [2, 11, 1, 3, 'hi']
	];
	const STAR: Px[] = [[6, 11, 2, 2, 'em'], [3, 13, 8, 1, 'em'], [4, 14, 6, 1, 'em'], [5, 15, 4, 1, 'em'], [4, 16, 2, 1, 'em'], [8, 16, 2, 1, 'em']];
	const PEAK: Px[] = [[6, 12, 2, 1, 'snow'], [5, 13, 4, 1, 'em'], [6, 13, 2, 1, 'snow'], [4, 14, 6, 1, 'em'], [3, 15, 8, 2, 'em']];
	// AAAA+: the peak with his two red eyes in it.
	const EYES: Px[] = [...PEAK, [5, 15, 1, 1, 'gem'], [8, 15, 1, 1, 'gem']];
	// AAAA++: the same medal cut into rows, some torn sideways (row -> px), with stray blocks. Each row's class (t0-t3)
	// lets the style jerk it about. tools/eol-report/build.py draws the same one, still.
	const TORN: Record<number, number> = { 3: -1, 4: -1, 10: 2, 11: 2, 14: -2, 17: 1 };
	const NOISE: Px[] = [[0, 5, 3, 1, 'cy'], [11, 2, 3, 1, 'mg'], [9, 11, 3, 1, 'cy'], [2, 13, 3, 1, 'mg'], [10, 16, 3, 1, 'mg'], [1, 17, 2, 1, 'cy']];
	const GLITCH: Px[] = [
		...[...BASE, ...EYES].flatMap(([x, y, w, h, part]) =>
			Array.from({ length: h }, (_, i): Px => [x + (TORN[y + i] ?? 0), y + i, w, 1, `${part} t${((y + i) >> 1) % 4}`])
		),
		...NOISE
	];
	const CROWN: Px[] = [
		[3, 11, 1, 1, 'em'], [6, 11, 2, 1, 'em'], [10, 11, 1, 1, 'em'], [3, 12, 2, 1, 'em'], [6, 12, 2, 1, 'em'],
		[9, 12, 2, 1, 'em'], [3, 13, 8, 3, 'em'], [5, 14, 1, 1, 'gem'], [8, 14, 1, 1, 'gem'], [6, 14, 2, 1, 'snow']
	];
	const MEDALS = $derived([
		{ id: 'champion-of-johto', kind: 'e4', label: 'Champion: beat the Elite Four', px: [...BASE, ...STAR] },
		{ id: 'the-silent-summit', kind: 'red', label: `Beat ${beat ? 'AAAA' : 'Red'} on Mt. Silver`, px: [...BASE, ...PEAK] },
		{ id: 'aaaa-plus', kind: 'plus', label: secret('aaaa-plus', 'AAAA+'), px: [...BASE, ...EYES] },
		{ id: 'aaaa-plus-plus', kind: 'glitch', label: secret('aaaa-plus-plus', 'AAAA++'), px: GLITCH },
		{ id: 'longest-reign', kind: 'reign', label: 'Longest reign at #1 of anyone', px: [...BASE, ...CROWN] }
	]);
	const shown = $derived(MEDALS.filter((m) => ids.includes(m.id)));

	// The label under the hovered medal, in the top layer (a popover) so no row's overflow or transform clips it.
	let tip: HTMLElement | undefined = $state();
	let tipText = $state('');
	function show(e: MouseEvent, label: string) {
		if (!tip) return;
		tipText = label;
		const r = (e.currentTarget as HTMLElement).getBoundingClientRect();
		// /play zooms the page: undo it here, so the tip is full size and left/top are plain viewport pixels.
		tip.style.zoom = String(1 / ((tip.parentElement as HTMLElement & { currentCSSZoom?: number }).currentCSSZoom ?? 1));
		tip.style.left = `${r.left + r.width / 2}px`;
		tip.style.top = `${r.bottom + 8}px`;
		tip.showPopover();
	}
	const hide = () => tip?.hidePopover();
</script>

{#if shown.length}
	<span class="medals" style:--s="{size / 20}px">
		{#each shown as m (m.id)}
			<span class="medal m-{m.kind}" role="img" aria-label={m.label} onmouseenter={(e) => show(e, m.label)} onmouseleave={hide}>
				<svg viewBox="0 0 14 20" width={size * 0.7} height={size} shape-rendering="crispEdges" aria-hidden="true">
					{#each m.px as [x, y, w, h, part], i (i)}<rect {x} {y} width={w} height={h} class={part} />{/each}
				</svg>
				<i class="twinkle" aria-hidden="true"></i>
			</span>
		{/each}
	</span>
	<span class="tip" popover="manual" bind:this={tip} aria-hidden="true">{tipText}</span>
{/if}

<style>
	.medals {
		display: inline-flex;
		flex: none;
		gap: calc(var(--s) * 4);
		vertical-align: middle;
	}
	/* Pixel art with a soft glow in its metal and a twinkle on the disc now and then. */
	.medal {
		--metal: #d08a4e;
		--deep: #4f2609;
		--shade: #a5602b;
		--shine: #ffd9b0;
		--em: #6f380f;
		--rbn: #2f62d6;
		--rbn2: #f4f6ff;
		position: relative;
		display: inline-flex;
		flex: none;
		filter: drop-shadow(0 calc(var(--s) * 1.3) 0 rgb(0 0 0 / 0.35)) drop-shadow(0 0 calc(var(--s) * 4) color-mix(in oklab, var(--metal), transparent 55%));
		transition: transform 0.15s ease;
		cursor: default;
	}
	.medal:hover {
		transform: translateY(-2px) rotate(-6deg);
	}
	.rb { fill: var(--rbn); }
	.rb2 { fill: var(--rbn2); }
	.rim { fill: var(--deep); }
	.face { fill: var(--metal); }
	.sh { fill: var(--shade); }
	.hi { fill: var(--shine); }
	.em { fill: var(--em); }
	.snow { fill: #fff; }
	.gem { fill: #e0314b; }
	.m-red {
		--metal: #d9dee6;
		--deep: #3d4450;
		--shade: #a3acb9;
		--shine: #ffffff;
		--em: #5b6573;
		--rbn: #c8242b;
		--rbn2: #1b1b20;
	}
	.m-plus {
		--metal: #f5c842;
		--deep: #7a4a00;
		--shade: #d39a16;
		--shine: #fff6c8;
		--em: #8a5400;
		--rbn: #1b1b20;
		--rbn2: #f5c842;
	}
	.m-plus .twinkle {
		animation-delay: 3s;
	}
	.m-glitch {
		--metal: #3a2a5c;
		--deep: #0c0716;
		--shade: #241640;
		--shine: #29e6ff;
		--em: #ff2fd0;
		--rbn: #ff2fd0;
		--rbn2: #29e6ff;
		/* Its colours come apart to either side. */
		filter: drop-shadow(var(--s) 0 0 rgb(41 230 255 / 0.75)) drop-shadow(calc(var(--s) * -1) 0 0 rgb(255 47 208 / 0.75));
	}
	.m-glitch svg {
		overflow: visible;
	}
	.cy { fill: #29e6ff; }
	.mg { fill: #ff2fd0; }
	.m-glitch .cy, .m-glitch .mg { animation: medal-noise 2.6s steps(1) infinite; }
	.m-glitch .mg { animation-delay: -1.1s; }
	.t0 { animation: medal-tear 2.6s steps(1) infinite; }
	.t1 { animation: medal-tear 3.4s steps(1) -1s infinite reverse; }
	.t3 { animation: medal-tear 4.2s steps(1) -2s infinite; }
	@keyframes medal-tear {
		0%, 100% { transform: none; }
		70% { transform: translateX(2px); }
		76% { transform: translateX(-2px); }
		82% { transform: translateX(1px); }
		88% { transform: none; }
	}
	@keyframes medal-noise {
		0%, 100% { opacity: 1; }
		40% { opacity: 0; }
		65% { opacity: 1; transform: translate(-2px, 1px); }
		80% { opacity: 1; transform: translate(2px, -2px); }
	}
	.m-reign {
		--metal: #b9a3ff;
		--deep: #2e1d66;
		--shade: #8a6fe6;
		--shine: #f1ecff;
		--em: #f5c842;
		--rbn: #6a3fd4;
		--rbn2: #f5c842;
	}
	.m-reign .twinkle {
		animation-delay: 1s;
	}
	/* A four-point twinkle over the disc's top right. */
	.twinkle {
		position: absolute;
		left: calc(var(--s) * 8.7);
		top: calc(var(--s) * 8);
		width: calc(var(--s) * 6);
		height: calc(var(--s) * 6);
		background: #fff;
		clip-path: polygon(50% 0, 60% 40%, 100% 50%, 60% 60%, 50% 100%, 40% 60%, 0 50%, 40% 40%);
		opacity: 0;
		animation: medal-twinkle 4s ease-in-out infinite;
		pointer-events: none;
	}
	.m-red .twinkle {
		animation-delay: 2s;
	}
	@keyframes medal-twinkle {
		0%, 80%, 100% { opacity: 0; transform: scale(0.2) rotate(0deg); }
		88% { opacity: 1; transform: scale(1) rotate(45deg); }
	}
	.tip {
		inset: auto;
		margin: 0;
		position: fixed;
		transform: translateX(-50%);
		padding: 5px 8px;
		border: 0;
		border-radius: 6px;
		background: var(--text);
		color: var(--bg);
		font: 600 12px / 1.2 system-ui, sans-serif;
		white-space: nowrap;
		pointer-events: none;
		box-shadow: 0 4px 12px rgb(0 0 0 / 0.3);
	}
	@media (prefers-reduced-motion: reduce) {
		.twinkle, .m-glitch rect { animation: none; }
		.medal { transition: none; }
	}
</style>
