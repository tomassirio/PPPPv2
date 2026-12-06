// The Pokémon the player is fighting (BATTLE_FOE from backend BattleFoe), shared by BattleFoe's docked card, its
// chip under the screen and its window (phones), and whether that window is open.
import { on } from '#lib/events.ts';

export type FoeMove = { name: string; type: string; category: string; power: number | null; accuracy: number; pp: number; maxPp: number; description: string | null };
export type Foe = {
	user: string;
	state: 'battle' | 'closed';
	wild: boolean;
	species: number;
	name: string;
	level: number;
	tier: string | null;
	types: string[];
	item: string | null;
	hp: number;
	maxHp: number;
	status: string | null;
	shiny: boolean;
	stats: number[];
	dvs: number[];
	dvTotal: number;
	stars: number;
	hiddenPower: { type: string; power: number };
	moves: FoeMove[];
};

export const battle = $state<{ foe: Foe | null; open: boolean }>({ foe: null, open: false });

/** Keeps battle.foe for user; call from an $effect (returns the unsubscribe). */
export function watchFoe(user: string | undefined) {
	return on('BATTLE_FOE', (e: Foe) => {
		if (e.user !== user) return;
		if (e.state === 'closed') {
			battle.foe = null;
			battle.open = false;
		} else battle.foe = e;
	});
}
