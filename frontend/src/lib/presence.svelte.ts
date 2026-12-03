// Who has a tab open (GET /presence, PRESENCE): the top bar's "N online", and "Idle" on the scoreboard for those whose
// Game Boy is paused (open here, not online there).
import { api } from './api';
import { on, onOpen } from './events';

export type Viewer = { id: string; name: string; picture: string | null };

export const presence = $state<{ viewers: Viewer[]; ids: Set<string> }>({ viewers: [], ids: new Set() });

function set(v: Viewer[]) {
	presence.viewers = v;
	presence.ids = new Set(v.map((x) => x.id));
}

let watchers = 0;
let offs: (() => void)[] = [];

/** Keeps `presence` live while at least one component watches; returns the stop function. */
export function watchPresence(): () => void {
	if (watchers++ === 0) {
		const load = () => api<Viewer[]>('GET', '/presence').then(set, () => {});
		offs = [on('PRESENCE', set), onOpen(load)]; // our own stream is registered by onOpen, so the list includes us
		load();
	}
	return () => {
		if (--watchers === 0) {
			offs.forEach((off) => off());
			offs = [];
		}
	};
}

import.meta.hot?.accept(() => location.reload());
