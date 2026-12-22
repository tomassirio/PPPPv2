// The end of service notice (EndOfService.svelte): once per browser per player (localStorage pppp.eol:{user}), the
// first time /play opens, before the daily reward and the weekly report, which wait while it is open.

/** 31 December 2026, 17:00 in Argentina (20:00 UTC): the backend's EndOfService.AT, when its final snapshot is taken. */
export const EOL_AT = Date.UTC(2026, 11, 31, 20);

export const eol = $state({ open: false });

const key = (user: string) => `pppp.eol:${user}`;

/** Opens the notice unless this browser showed it to this player already. */
export function maybeShowEol(user: string) {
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
