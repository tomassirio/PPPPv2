import { describe, expect, it } from 'vitest';
import { dawnOf, localDay, seasonDay, timeLeft } from './countdown';

const at = (d: number, h = 12) => new Date(2026, 11, d, h).getTime(); // local time, as the browser counts days
const end = at(31, 17);

describe('season countdown', () => {
	it('splits the time left', () => {
		expect(timeLeft(((8 * 24 + 6) * 3600 + 5 * 60 + 9) * 1000)).toEqual({ days: 8, hours: 6, minutes: 5, seconds: 9 });
		expect(timeLeft(1)).toEqual({ days: 0, hours: 0, minutes: 0, seconds: 1 });
		expect(timeLeft(-5000)).toEqual({ days: 0, hours: 0, minutes: 0, seconds: 0 });
	});
	it('goes by the calendar, not by 24 hours', () => {
		expect([28, 29, 30, 31].map((d) => dawnOf(at(d, 0), end))).toEqual([0, 1, 2, 3]);
		expect(dawnOf(at(30, 23), end)).toBe(2); // 18 hours left, but not the final day yet
		expect(localDay(at(5, 0))).toBe('2026-12-05');
	});
	it('counts the season from 27 November', () => {
		expect(seasonDay(new Date(2026, 10, 27, 9).getTime(), end)).toEqual({ day: 1, of: 35 });
		expect(seasonDay(at(23), end)).toEqual({ day: 27, of: 35 });
		expect(seasonDay(end, end)).toEqual({ day: 35, of: 35 });
	});
});
