import { describe, expect, it } from 'vitest';
import { untilTomorrow } from './wonder.svelte.ts';

describe('untilTomorrow', () => {
	const at = Date.UTC(2026, 11, 1, 22, 30); // 22:30 UTC, 23:30 in Amsterdam
	it('counts to midnight in the given zone', () => {
		expect(untilTomorrow(at, 'UTC')).toBe('1 h 30 min');
		expect(untilTomorrow(at, 'Europe/Amsterdam')).toBe('30 min');
	});
});
