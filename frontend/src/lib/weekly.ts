// The weekly report's shapes (GET /weekly, WeeklyReport.java) and the story bits the dialog draws from them.
import { JOHTO, KANTO, type Reign, type ScoreEvent } from './play';

export type WeekTop = {
	user: string;
	points: number;
	caught: number;
	badges: number;
	achievements: number;
	seen?: number;
	linkWins?: number;
	blackouts?: number;
	/** Their best achievement this week and its points (version 3). */
	rarest?: string | null;
	rarestPoints?: number;
	/** Days played this week, 0-7 (version 3). */
	days?: number;
};
export type Report = {
	from: number;
	to: number;
	top: WeekTop[];
	totals: Record<string, number>;
	players: number;
	rarest: { user: string; name: string; points: number } | null;
	mostBlackouts: { name: string; count: number } | null;
	deadliest: { name: string; count: number } | null;
	// version 2
	everyone?: WeekTop[] | null;
	days?: number[] | null;
	reigns?: Reign[] | null;
	lastTotals?: Record<string, number> | null;
	lastPlayers?: number | null;
	lastPoints?: Record<string, number> | null;
	// version 3
	moves?: { user: string; from: number; to: number }[] | null;
	moments?: ScoreEvent[] | null;
	catches?: Record<string, string[]> | null;
	dexFirsts?: { species: string; user: string; at: number }[] | null;
	rivalries?: { a: string; b: string; aWins: number; bWins: number; trades: number }[] | null;
};

/** Power Rating letters, best first: the order catches are ranked in. */
export const TIER_ORDER = ['S+', 'S', 'M', 'A', 'B', 'C', 'D', 'E', 'F'];
const rank = (t: string | null | undefined) => (t ? TIER_ORDER.indexOf(t) : 99);

/** A species' dex number from its name (names: by dex number - 1), 0 when unknown. */
export const dexOf = (species: string, names: (string | null)[]) => names.findIndex((n) => n?.toLowerCase() === species.toLowerCase()) + 1;

export type Catch = { species: string; dex: number; tier: string | null; users: string[] };

/** The week's catches, best tier first (then most catchers), only those of tiers up to `worst`. */
export function bestCatches(catches: Record<string, string[]>, names: (string | null)[], tiers: (string | null)[], worst = 'A'): Catch[] {
	return Object.entries(catches)
		.map(([species, users]) => {
			const dex = dexOf(species, names);
			return { species, dex, tier: dex ? (tiers[dex] ?? null) : null, users };
		})
		.filter((c) => rank(c.tier) <= rank(worst))
		.sort((a, b) => rank(a.tier) - rank(b.tier) || b.users.length - a.users.length || a.dex - b.dex);
}

export type Moment = { at: number; kind: 'hof' | 'legendary' | 'epic' | 'badge'; title: string; users: string[]; badge?: string };

/**
 * The week's big moments, at most `max`, in time order: Hall of Fame entries, legendary (50 pts) and epic (25)
 * achievements, then badges; one moment per thing, with everyone who got it (from the first time). When there are
 * more, the rarer kinds win the places.
 */
export function moments(events: ScoreEvent[], max = 8): Moment[] {
	// One moment per thing (a badge, an achievement, the Hall of Fame): who got it, from the first time.
	const by = new Map<string, Moment>();
	for (const e of [...events].sort((a, b) => a.at - b.at)) {
		const m: Moment | null =
			e.type === 'HALL_OF_FAME'
				? { at: e.at, kind: 'hof', title: 'entered the Hall of Fame', users: [e.user] }
				: e.type === 'ACHIEVEMENT'
					? { at: e.at, kind: e.points >= 50 ? 'legendary' : 'epic', title: e.detail, users: [e.user] }
					: e.type === 'BADGE'
						? { at: e.at, kind: 'badge', title: `${e.detail} Badge`, users: [e.user], badge: e.detail }
						: null;
		if (!m) continue;
		const key = `${m.kind}|${m.title}`;
		const was = by.get(key);
		if (!was) by.set(key, m);
		else if (!was.users.includes(e.user)) was.users.push(e.user);
	}
	const KIND = { hof: 0, legendary: 1, epic: 2, badge: 3 };
	return [...by.values()]
		.sort((a, b) => KIND[a.kind] - KIND[b.kind] || b.users.length - a.users.length || a.at - b.at)
		.slice(0, max)
		.sort((a, b) => a.at - b.at);
}

/** Badge art: Johto's from the ROM by index, Kanto's bundled (art: the bundled files by path). */
export function badgeSrc(name: string, art: Record<string, string>): string | null {
	const j = JOHTO.indexOf(name);
	if (j >= 0) return `/api/v1/game/badges/${j}.png`;
	return KANTO.includes(name) ? (art[`../assets/badges/${name.toLowerCase()}.png`] ?? `/api/v1/game/badges/${8 + KANTO.indexOf(name)}.png`) : null;
}

/** Biggest climbers and fallers, at most n each (places gained: from - to). */
export function climbers(moves: { user: string; from: number; to: number }[], n = 3) {
	const by = (dir: 1 | -1) =>
		moves
			.filter((m) => dir * (m.from - m.to) > 0)
			.sort((a, b) => dir * (b.from - b.to) - dir * (a.from - a.to) || a.to - b.to)
			.slice(0, n);
	return { up: by(1), down: by(-1) };
}

/** Each Pib's time at #1 in these runs, longest first. */
export function timeOnTop(reigns: Reign[]): { user: string; ms: number }[] {
	const t = new Map<string, number>();
	for (const r of reigns) t.set(r.user, (t.get(r.user) ?? 0) + r.to - r.from);
	return [...t].map(([user, ms]) => ({ user, ms })).sort((a, b) => b.ms - a.ms);
}
