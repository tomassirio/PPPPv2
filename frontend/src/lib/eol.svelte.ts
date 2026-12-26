// The end of service notice (EndOfService.svelte): once per browser per player (localStorage pppp.eol:{user}), the
// first time /play opens, before the daily reward and the weekly report, which wait while it is open.

import { localDay } from '#lib/countdown.ts';

/** 31 December 2026, 17:00 in Argentina (20:00 UTC): the backend's EndOfService.AT, when its final snapshot is taken. */
export const EOL_AT = Date.UTC(2026, 11, 31, 20);

export const eol = $state({ open: false });

const key = (user: string) => `pppp.eol:${user}`;

/** Opens the notice unless this browser showed it to this player already. */
export function maybeShowEol(user: string) {
	if (countdown.open || glitch.open) return; // asked for by its address
	try {
		if (localStorage.getItem(key(user))) return;
		localStorage.setItem(key(user), '1');
	} catch {
		// no storage: show it anyway
	}
	eol.open = true;
}

// The last patch's notice (StirsNotice.svelte): once per browser per player, right after the end of service notice
// (or at once when that was seen), before the daily reward.
export const stirs = $state({ open: false });

/** Opens it unless this browser showed it to this player already; false when it did not open. */
export function maybeShowStirs(user: string): boolean {
	if (countdown.open || glitch.open) return false;
	const k = `pppp.stirs.v2:${user}`; // v2: the final notice (eyes, no catchphrase) again for everyone who saw the first
	try {
		if (localStorage.getItem(k)) return false;
		localStorage.setItem(k, '1');
	} catch {
		// no storage: show it anyway
	}
	stirs.open = true;
	return true;
}

// AAAA++'s notice (GlitchNotice.svelte): once per browser per player, right after StirsNotice, before the countdown.
export const glitch = $state({ open: false });

/** Opens it unless this browser showed it to this player already; false when it did not open. */
export function maybeShowGlitch(user: string): boolean {
	if (countdown.open || eol.open || stirs.open) return false;
	const k = `pppp.glitch.v1:${user}`;
	try {
		if (localStorage.getItem(k)) return false;
		localStorage.setItem(k, '1');
	} catch {
		// no storage: show it anyway
	}
	glitch.open = true;
	return true;
}

// The season countdown (SeasonCountdown.svelte): the first time /play opens each day (the browser's calendar) until the
// end, and once more after it, however late, for the ending; after the two notices above and before the daily reward. ahead: ms added to the clock, to look at another
// moment (/play?countdown=<seconds left>, dev builds only).
export const countdown = $state({ open: false, ahead: 0 });

/** The ending was seen: it doesn't open again. */
export const sawEnding = (user: string) => {
	try {
		localStorage.setItem(`pppp.countdown:${user}`, 'end');
	} catch {
		// no storage: it opens again
	}
};

/** Opens it unless this browser showed it to this player today (or, once the season is over, the ending); false when it did not open. */
export function maybeShowCountdown(user: string): boolean {
	if (eol.open || stirs.open || glitch.open || countdown.open) return false;
	const k = `pppp.countdown:${user}`;
	const today = Date.now() >= EOL_AT ? 'end' : localDay(Date.now());
	try {
		if (localStorage.getItem(k) === today) return false;
		localStorage.setItem(k, today);
	} catch {
		// no storage: show it anyway
	}
	countdown.open = true;
	return true;
}
