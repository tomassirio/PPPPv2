// Mt. Silver on the season's last three days (SeasonCountdown.svelte), after Majora's Mask: a small canvas scaled up in
// whole pixels, like the games. Day 1 a clear dawn, day 2 rain, day 3 New Year's Eve with fireworks, and over them a
// glaring moon that is closer every day. 4 is the new day after them: sunrise behind the peak. draw() paints one frame.

type Spark = { x: number; y: number; vx: number; vy: number; life: number; max: number; color: string };
type Rocket = { x: number; y: number; vy: number; top: number; color: string };

const COLORS = ['#f2c14e', '#ff5d5d', '#7ccbe0', '#b07ce8', '#7ddc84', '#ffffff', '#ff9ad5'];
export type Stage = 1 | 2 | 3 | 4;
/** Per day: the sky's bands from the top down, the mountain (lit, shade, snow lit, snow in shade), the two ridges. */
const LOOK: Record<Stage, { sky: string[]; rock: [string, string, string, string]; ridges: [string, string] }> = {
	1: {
		sky: ['#1b2352', '#2a2f69', '#45407e', '#6b548e', '#9c6a90', '#cd8186', '#eba277', '#f8c983'],
		rock: ['#6a5a86', '#3d3a68', '#fff0dc', '#c3a9c4'],
		ridges: ['#2c2b52', '#151834']
	},
	2: {
		sky: ['#0e131c', '#141b27', '#1b2432', '#232e3e', '#2c394a', '#364556', '#415162', '#4b5c6c'],
		rock: ['#36424f', '#222b37', '#aebbc6', '#6f7e8c'],
		ridges: ['#18202a', '#0c1118']
	},
	3: {
		sky: ['#060818', '#090c22', '#0e112e', '#161640', '#221b50', '#35215c', '#512a63', '#743663'],
		rock: ['#39406e', '#22274c', '#e8edff', '#9aa5d6'],
		ridges: ['#181b3a', '#0c0e20']
	},
	4: {
		sky: ['#141a4a', '#28286a', '#4a3a86', '#7d4f93', '#b8628c', '#e8827a', '#ffb066', '#ffd98a'],
		rock: ['#7a5a86', '#43386c', '#fff6e0', '#d9b4c4'],
		ridges: ['#33284f', '#17142e']
	}
};
/** The moon's size, as a share of the window: closer every day. */
const MOON: Record<Stage, number> = { 1: 0.085, 2: 0.13, 3: 0.19, 4: 0 };

/** One pixel of the moon's face at (u, v), each -1 to 1 from its centre; null outside it. */
function moonPixel(u: number, v: number): string | null {
	const d = Math.hypot(u, v);
	if (d > 1) return null;
	const x = Math.abs(u);
	const eye = Math.hypot((x - 0.4) / 0.25, (v + 0.16) / 0.21);
	const brow = v < -0.36 + (0.62 - x) * 0.42; // slants down to the nose: a scowl over the eyes
	if (eye < 1 && !brow) return Math.hypot(x - 0.36, v + 0.12) < 0.075 ? '#5a0a08' : eye < 0.72 ? '#ffb02e' : '#e0481c';
	if (eye < 1.4) return '#4a3f3c'; // the sockets
	const jaw = 0.5 + 0.1 * Math.cos(u * 3); // a wide mouth, clenched
	if (x < 0.56 && Math.abs(v - jaw) < 0.15) {
		if (Math.abs(v - jaw) > 0.115 || Math.abs(v - jaw) < 0.03) return '#3a2f2e';
		return Math.floor((u + 1) * 7.5) % 2 ? '#d9cfae' : '#b3a888';
	}
	if (x < 0.1 && v > -0.12 && v < 0.24) return u < 0 ? '#c2b49a' : '#6d6158'; // the nose
	for (const [cx, cy, r] of [[-0.62, 0.3, 0.13], [0.25, -0.72, 0.15], [-0.35, -0.68, 0.1], [0.74, 0.18, 0.1], [0, 0.82, 0.09]])
		if (Math.hypot(u - cx, v - cy) < r) return '#7a6d62';
	const light = -u * 0.6 - v * 0.6 - d * 0.35; // lit from the upper left
	return light > 0.25 ? '#c9bba2' : light > -0.25 ? '#a89a86' : light > -0.65 ? '#85786c' : '#5f544e';
}

const pick = <T>(a: readonly T[]) => a[Math.floor(Math.random() * a.length)];

/** Jagged heights for a ridge, the same on every visit. */
function ridge(w: number, base: number, rough: number, seed: number): number[] {
	return Array.from({ length: w }, (_, x) =>
		Math.round(base + rough * (Math.sin((x + seed) / 13) + 0.6 * Math.sin((x + seed) / 5.3) + 0.35 * Math.sin((x + seed) / 2.1)))
	);
}

export function nightSky(canvas: HTMLCanvasElement) {
	const ctx = canvas.getContext('2d')!;
	let w = 0, h = 0;
	let back: HTMLCanvasElement, land: HTMLCanvasElement; // what doesn't move: the sky and moon; the mountain and ridges
	let moonAt = { x: 0, y: 0, r: 0 };
	let peak = { x: 0, y: 0 };
	let risen = 0; // when the sun began to rise
	let stars: { x: number; y: number; phase: number }[] = [];
	let sparks: Spark[] = [];
	let rockets: Rocket[] = [];
	let stage: Stage = 3;

	const layer = () => {
		const c = document.createElement('canvas');
		c.width = w;
		c.height = h;
		return c;
	};

	function resize(cssW: number, cssH: number, day: Stage) {
		stage = day;
		const look = LOOK[day];
		const px = cssW < 700 ? 3 : 4;
		w = canvas.width = Math.ceil(cssW / px);
		h = canvas.height = Math.ceil(cssH / px);
		sparks = [];
		rockets = [];
		stars = Array.from({ length: Math.round(((w * h) / 420) * (day === 3 ? 1 : day === 2 ? 0 : 0.3)) }, () => ({ x: Math.floor(Math.random() * w), y: Math.floor(Math.random() * h * (day === 3 ? 0.62 : 0.25)), phase: Math.random() * 6.3 }));
		back = layer();
		land = layer();
		let s = back.getContext('2d')!;
		// The sky in flat bands, lighter at the horizon.
		const horizon = h * 0.72;
		look.sky.forEach((c, i) => {
			s.fillStyle = c;
			s.fillRect(0, Math.floor((horizon * i) / look.sky.length), w, h);
		});
		if (MOON[day]) {
			const r = Math.round(MOON[day] * Math.min(h, w * 1.15)), cx = Math.round(w * (cssW < 700 ? 0.8 : 0.87));
			// Under the clock, above the crowd.
			const cy = Math.round(h * (cssW < 700 ? 0.39 : 0.46));
			for (let y = -r; y <= r; y++)
				for (let x = -r; x <= r; x++) {
					const c = moonPixel(x / r, y / r);
					if (c) {
						s.fillStyle = c;
						s.fillRect(cx + x, cy + y, 1, 1);
					}
				}
			moonAt = { x: cx, y: cy, r };
			// Not over its face.
			stars = stars.filter((p) => Math.hypot(p.x - cx, p.y - cy) > r + 1);
		}
		// Mt. Silver: a peak in the middle, lit from the left, snow with a ragged edge.
		const peakX = Math.round(w / 2), peakY = Math.round(h * 0.36), foot = Math.round(h * 0.8);
		peak = { x: peakX, y: peakY };
		s = land.getContext('2d')!;
		const slope = Math.max(0.75, Math.min(1.5, w / 200));
		for (let y = peakY; y < foot; y++) {
			const d = y - peakY;
			const jag = Math.round(2 * Math.sin(y / 2.3) + 1.5 * Math.sin(y / 5));
			const left = Math.round(peakX - d * slope - 2 + jag), right = Math.round(peakX + d * slope + 2 - Math.round(2 * Math.sin(y / 3.1)));
			const shade = peakX + Math.round(3 * Math.sin(y / 4)) + Math.round(d * 0.12);
			s.fillStyle = look.rock[0];
			s.fillRect(left, y, shade - left, 1);
			s.fillStyle = look.rock[1];
			s.fillRect(shade, y, right - shade, 1);
			for (let x = left; x < right; x++) {
				const snow = Math.min(h * 0.13, w * 0.16) + 5 * Math.sin(x / 3) + 4 * Math.sin(x / 1.7);
				if (d < snow) {
					s.fillStyle = x < shade ? look.rock[2] : look.rock[3];
					s.fillRect(x, y, 1, 1);
				}
			}
		}
		for (const [base, rough, seed, color] of [[h * 0.7, 3, 11, look.ridges[0]], [h * 0.78, 2.4, 57, look.ridges[1]]] as const) {
			s.fillStyle = color;
			ridge(w, base, rough, seed).forEach((y, x) => s.fillRect(x, y, 1, h - y));
		}
	}

	function launch() {
		// To the sides: the clock is in the middle.
		const side = Math.random() < 0.5 ? 0.04 + Math.random() * 0.26 : 0.7 + Math.random() * 0.26;
		rockets.push({ x: Math.round(w * side), y: h * 0.75, vy: -h * 0.014, top: h * (0.1 + Math.random() * 0.3), color: pick(COLORS) });
	}

	/** The moon goes up in light: sparks of every colour from all over its face. */
	function shatter() {
		for (let i = 0; i < 420; i++) {
			const a = Math.random() * Math.PI * 2, d = Math.sqrt(Math.random()) * moonAt.r, v = 0.4 + Math.random() * 2.2, max = 40 + Math.random() * 40;
			sparks.push({ x: moonAt.x + Math.cos(a) * d, y: moonAt.y + Math.sin(a) * d, vx: Math.cos(a) * v, vy: Math.sin(a) * v, life: max, max, color: COLORS[i % COLORS.length] });
		}
	}

	/** The new day's sun, coming up behind the peak, its rays turning. */
	function sun(t: number) {
		risen ||= t || -1; // -1: a still picture, up already
		const up = risen < 0 ? 1 : Math.min(1, (t - risen) / 9000);
		const r = Math.round(Math.min(h, w) * 0.13), y = peak.y + r * (1.4 - 1 * (1 - (1 - up) ** 3));
		const rays = 14, far = w + h;
		ctx.fillStyle = `rgb(255 226 150 / ${0.2 * up})`;
		for (let i = 0; i < rays; i++) {
			const a = (i / rays) * Math.PI * 2 + t / 14_000, half = Math.PI / rays / 2;
			ctx.beginPath();
			ctx.moveTo(peak.x, y);
			ctx.lineTo(peak.x + Math.cos(a - half) * far, y + Math.sin(a - half) * far);
			ctx.lineTo(peak.x + Math.cos(a + half) * far, y + Math.sin(a + half) * far);
			ctx.fill();
		}
		for (const [k, c] of [[1.35, 'rgb(255 220 140 / 0.35)'], [1.15, '#ffdc8c'], [1, '#fff6d2']] as const) {
			ctx.fillStyle = c;
			const R = Math.round(r * k);
			for (let dy = -R; dy <= R; dy++) {
				const half = Math.round(Math.sqrt(R * R - dy * dy));
				ctx.fillRect(peak.x - half, Math.round(y) + dy, half * 2, 1);
			}
		}
	}

	function burst(r: Rocket) {
		const n = 34, size = 0.55 + Math.random() * 0.5, second = pick(COLORS);
		for (let i = 0; i < n; i++) {
			const a = (i / n) * Math.PI * 2, v = size * (i % 2 ? 1 : 0.62);
			const max = 46 + Math.random() * 22;
			sparks.push({ x: r.x, y: r.y, vx: Math.cos(a) * v, vy: Math.sin(a) * v, life: max, max, color: i % 2 ? r.color : second });
		}
	}

	/** Day 2's rain: the same streaks falling round and round. */
	function rain(t: number) {
		ctx.fillStyle = 'rgb(170 195 215 / 0.45)';
		const n = Math.round((w * h) / 260);
		for (let i = 0; i < n; i++) {
			const y = ((i * 97.3 + t * (0.09 + (i % 5) * 0.012)) % (h + 8)) - 4;
			ctx.fillRect(Math.round((i * 61.7 + 1000 * w - y * 0.25) % w), Math.round(y), 1, 3);
		}
	}

	/** One frame. rate: rockets a second at 30 frames; 0 keeps the sky quiet. */
	function draw(t: number, rate: number) {
		if (!w) return;
		ctx.drawImage(back, 0, 0);
		for (const s of stars) {
			const b = 0.5 + 0.5 * Math.sin(t / 900 + s.phase);
			ctx.fillStyle = b > 0.85 ? '#ffffff' : b > 0.4 ? '#aab2e8' : '#5a6098';
			ctx.fillRect(s.x, s.y, 1, 1);
		}
		if (stage === 4) sun(t);
		ctx.drawImage(land, 0, 0);
		if (stage === 2) rain(t);
		if (Math.random() < rate / 30) launch();
		rockets = rockets.filter((r) => {
			r.y += r.vy;
			ctx.fillStyle = '#fff3c4';
			ctx.fillRect(r.x, Math.round(r.y), 1, 2);
			ctx.fillStyle = '#a8703a';
			ctx.fillRect(r.x, Math.round(r.y) + 2, 1, 2);
			if (r.y > r.top) return true;
			burst(r);
			return false;
		});
		sparks = sparks.filter((p) => {
			p.x += p.vx;
			p.y += p.vy;
			p.vx *= 0.975;
			p.vy = p.vy * 0.975 + 0.007;
			const k = --p.life / p.max;
			if (k > 0.3 || p.life % 3) { // twinkles out
				ctx.globalAlpha = Math.min(1, k * 2);
				ctx.fillStyle = k > 0.8 ? '#ffffff' : p.color;
				ctx.fillRect(Math.round(p.x), Math.round(p.y), k > 0.6 ? 2 : 1, k > 0.6 ? 2 : 1);
				ctx.globalAlpha = 1;
			}
			return p.life > 0;
		});
	}

	return { resize, draw, launch, shatter };
}
