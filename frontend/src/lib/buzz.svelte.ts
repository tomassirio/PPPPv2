// Phone buzzes (radar arrivals, @mentions, progress cards, the pad's tap): on unless the player turned them off in
// Settings › Other (per browser). Every navigator.vibrate goes through buzz().
const KEY = 'pppp.buzz';

function saved(): boolean {
	try {
		return localStorage.getItem(KEY) !== 'off';
	} catch {
		return true;
	}
}

export const buzzing = $state({ on: saved() });

export function setBuzz(on: boolean) {
	buzzing.on = on;
	try {
		localStorage.setItem(KEY, on ? 'on' : 'off');
	} catch {
		/* private mode: not remembered */
	}
}

export function buzz(pattern: number | number[]) {
	if (buzzing.on) navigator.vibrate?.(pattern);
}
