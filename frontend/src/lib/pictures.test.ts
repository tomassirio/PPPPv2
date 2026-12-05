import { afterEach, describe, expect, it, vi } from 'vitest';

const api = vi.fn(async (_m: string, path: string) => (path === '/players/names' ? { 'b@x.io': 'Bea' } : {}));
vi.mock('./api', () => ({ api }));
vi.mock('./events', () => ({ on: () => () => {} }));

const { initials, needPicture, usernameOf } = await import('./pictures.svelte');

describe('names', () => {
	it('makes initials from letters only', () => {
		expect(initials('Ash Ketchum')).toBe('AK');
		expect(initials('Tomás 🔥 Test')).toBe('TT');
		expect(initials('🔥 Ölaf')).toBe('ÖL');
		expect(initials('🔥')).toBe('');
	});
	it('makes usernames from the e-mail', () => {
		expect(usernameOf('ash.k@x.com')).toBe('@ash.k');
	});
});

describe('needPicture', () => {
	afterEach(() => vi.useRealTimers());

	it('looks a player without a photo up once, not every 10 s', async () => {
		vi.useFakeTimers();
		await needPicture('a@x.io'); // no photo, no name
		vi.advanceTimersByTime(11_000);
		await needPicture('a@x.io');
		await needPicture('b@x.io'); // came back in the first answer
		expect(api).toHaveBeenCalledTimes(2); // pictures + names, once
	});
});
