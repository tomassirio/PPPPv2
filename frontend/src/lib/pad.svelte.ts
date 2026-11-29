// Controller bindings, per browser (a controller belongs to the device): localStorage pppp.padmap. Gamepad.svelte reads
// the controller every frame with these; SpeedControl toggles when `fastAt` changes, FullscreenToggle on `fullAt`; Settings rebinds (while it
// listens, the console gets nothing).
import { PAD_DEFAULT, type PadBindings } from './play';

const KEY = 'pppp.padmap';

function stored(): PadBindings {
	try {
		const v = JSON.parse(localStorage.getItem(KEY) ?? 'null');
		if (v && typeof v === 'object') return { ...PAD_DEFAULT, ...v };
	} catch {
		// none or unreadable
	}
	return PAD_DEFAULT;
}

export const pad = $state<{ bindings: PadBindings; listening: boolean; fastAt: number; fullAt: number }>({
	bindings: typeof localStorage === 'undefined' ? PAD_DEFAULT : stored(),
	listening: false,
	fastAt: 0,
	fullAt: 0
});

export function setPadBindings(b: PadBindings) {
	pad.bindings = b;
	try {
		localStorage.setItem(KEY, JSON.stringify(b));
	} catch {
		// kept for this visit only
	}
}
