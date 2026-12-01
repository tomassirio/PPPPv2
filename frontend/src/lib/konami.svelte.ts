// The Konami code on /play: the player's own presses (each key or finger going down once) are matched here.
import { feature } from '#lib/config.svelte.ts';

const CODE = ['up', 'up', 'down', 'down', 'left', 'right', 'left', 'right', 'b', 'a'];
let typed: string[] = [];

/** `at` changes each time the code is entered; KonamiOpera watches it. */
export const konami = $state({ at: 0 });

export function konamiPress(button: string) {
	if (!feature('konami')) return;
	typed = [...typed, button].slice(-CODE.length);
	if (typed.join() !== CODE.join()) return;
	typed = [];
	konami.at = Date.now();
}
