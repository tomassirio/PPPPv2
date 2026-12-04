import { describe, expect, it } from 'vitest';
import { bestCatches, climbers, moments, timeOnTop } from './weekly';

const ev = (user: string, type: string, detail: string, points: number, at: number) => ({ user, type, detail, points, at });

describe('weekly report', () => {
	it('picks the big moments, rarest first, shown in time order', () => {
		const m = moments(
			[
				ev('a', 'BADGE', 'Plain', 50, 5),
				ev('b', 'BADGE', 'Plain', 50, 6),
				ev('a', 'ACHIEVEMENT', 'Champion', 25, 7),
				ev('c', 'HALL_OF_FAME', '', 100, 9),
				ev('c', 'BADGE', 'Zephyr', 50, 1),
				ev('a', 'ACHIEVEMENT', 'Champion', 25, 8)
			],
			3
		);
		expect(m.map((x) => [x.kind, x.title, x.users])).toEqual([
			['badge', 'Plain Badge', ['a', 'b']],
			['epic', 'Champion', ['a']],
			['hof', 'entered the Hall of Fame', ['c']]
		]);
	});
	it('ranks catches by tier', () => {
		const names = ['Bulbasaur', 'Mewtwo', 'Pidgey'];
		const tiers = [null, 'C', 'S+', 'F'];
		expect(bestCatches({ Pidgey: ['a'], Mewtwo: ['b'], Bulbasaur: ['a', 'b'] }, names, tiers, 'C').map((c) => c.species)).toEqual(['Mewtwo', 'Bulbasaur']);
	});
	it('finds climbers and fallers and time on top', () => {
		const c = climbers([
			{ user: 'a', from: 10, to: 2 },
			{ user: 'b', from: 2, to: 3 },
			{ user: 'c', from: 5, to: 4 }
		]);
		expect(c.up.map((m) => m.user)).toEqual(['a', 'c']);
		expect(c.down.map((m) => m.user)).toEqual(['b']);
		expect(timeOnTop([{ user: 'a', from: 0, to: 5, current: false }, { user: 'b', from: 5, to: 7, current: false }, { user: 'a', from: 7, to: 9, current: false }])).toEqual([
			{ user: 'a', ms: 7 },
			{ user: 'b', ms: 2 }
		]);
	});
});
