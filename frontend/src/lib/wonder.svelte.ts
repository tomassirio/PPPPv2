// Wonder Trade's pool as the player sees it (backend WonderTrade, GET /wonder-trade): other Pibs' Pokémon waiting,
// theirs waiting, whether today's trade is used, and what is on its way to their party. Fetched again on WONDER_POOL,
// WONDER_TRADE and WONDER_ARRIVED.

import { api } from '#lib/api.ts';
import { on } from '#lib/events.ts';
import { config } from '#lib/config.svelte.ts';

export type Waiting = { species: number; name: string; nickname: string | null; level: number; shiny: boolean; since: number };
/** open: their Cable Club is (the server's own check; the UI follows the Link cable card's clubClosed). */
export type Pool = { waiting: number; mine: Waiting[]; tradedToday: boolean; incoming: number; open: boolean };

export const wonder = $state<{ pool: Pool | null }>({ pool: null });

export const loadPool = () =>
	api<Pool>('GET', '/wonder-trade').then(
		(p) => (wonder.pool = p),
		() => {}
	);

/** Keeps wonder.pool fresh while mounted; returns the cleanup. */
export function watchPool() {
	loadPool();
	const offs = ['WONDER_POOL', 'WONDER_TRADE', 'WONDER_ARRIVED'].map((t) => on(t, () => loadPool()));
	return () => offs.forEach((off) => off());
}

/**
 * How long until the next Wonder Trade (the day turns at midnight in config.daysZone): "5 h 12 min", "12 min".
 * ponytail: counts a 24 h day, so it is an hour off on the two days the zone changes its clocks.
 */
export function untilTomorrow(now = Date.now(), zone = config.daysZone): string {
	const clock = new Intl.DateTimeFormat('en-GB', { timeZone: zone, hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23' });
	const [h0, m0, s0] = clock.format(now).split(':').map(Number);
	const left = 86_400_000 - ((h0 * 60 + m0) * 60 + s0) * 1000 - (now % 1000);
	const h = Math.floor(left / 3_600_000), m = Math.max(1, Math.ceil((left % 3_600_000) / 60_000));
	return h ? `${h} h ${m} min` : `${m} min`;
}
