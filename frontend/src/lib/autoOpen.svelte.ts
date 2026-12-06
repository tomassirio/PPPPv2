// Whether the daily reward and the weekly report open by themselves (Settings › UI; per browser, both on by default).
// Asked for (Your run's "Day N", /play?weekly, the daily dialog's link) they open either way.
const KEY = 'pppp.autoOpen';
type Which = 'daily' | 'weekly';

function saved(): Record<Which, boolean> {
	try {
		const v = JSON.parse(localStorage.getItem(KEY) ?? '{}');
		return { daily: v.daily !== false, weekly: v.weekly !== false };
	} catch {
		return { daily: true, weekly: true };
	}
}

export const autoOpen = $state(saved());

export function setAutoOpen(which: Which, on: boolean) {
	autoOpen[which] = on;
	try {
		localStorage.setItem(KEY, JSON.stringify(autoOpen));
	} catch {
		/* private mode: not remembered */
	}
}
