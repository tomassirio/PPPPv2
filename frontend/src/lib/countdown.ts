// The season countdown's sums (SeasonCountdown.svelte), apart from the page so they can be tested.

const DAY = 86_400_000;
/** The season's first day: play began on 27 November 2026. */
const SEASON_START = [2026, 10, 27] as const;

export type Left = { days: number; hours: number; minutes: number; seconds: number };

export function timeLeft(ms: number): Left {
	const s = Math.max(0, Math.ceil(ms / 1000));
	return { days: Math.floor(s / 86_400), hours: Math.floor((s % 86_400) / 3600), minutes: Math.floor((s % 3600) / 60), seconds: s % 60 };
}

/** The viewer's own calendar day, "2026-12-23": the countdown opens once for each. */
export function localDay(at: number): string {
	const d = new Date(at);
	return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/** Which day of the season today is and how many it has, on the viewer's calendar: {day: 27, of: 35}. */
export function seasonDay(now: number, end: number): { day: number; of: number } {
	const midnight = (at: number) => new Date(at).setHours(0, 0, 0, 0);
	const start = new Date(...SEASON_START).getTime();
	const n = (at: number) => Math.round((midnight(at) - start) / DAY) + 1; // round: a day of clock change has 23 or 25 h
	return { day: Math.max(1, n(now)), of: n(end) };
}

/** The last three days, after Majora's Mask: 1 the first, 2 the second, 3 the final one; 0 before them. */
export function dawnOf(now: number, end: number): 0 | 1 | 2 | 3 {
	const { day, of } = seasonDay(now, end);
	const n = 3 - (of - day);
	return n < 1 ? 0 : (Math.min(3, n) as 1 | 2 | 3);
}
