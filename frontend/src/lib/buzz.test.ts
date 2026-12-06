import { afterAll, afterEach, describe, expect, it, vi } from 'vitest';
import { buzz, buzzing, setBuzz } from './buzz.svelte';

// The node test environment has no localStorage (Node 25's global is a stub without getItem): an in-memory one.
const store = new Map<string, string>();
vi.stubGlobal('localStorage', {
	getItem: (k: string) => store.get(k) ?? null,
	setItem: (k: string, v: string) => void store.set(k, String(v)),
	removeItem: (k: string) => void store.delete(k)
});

afterAll(() => vi.unstubAllGlobals());

describe('buzz', () => {
	afterEach(() => setBuzz(true));
	it('vibrates while on, stays still when off', () => {
		const vibrate = vi.fn();
		Object.defineProperty(navigator, 'vibrate', { value: vibrate, configurable: true });
		buzz([20, 30]);
		expect(vibrate).toHaveBeenCalledWith([20, 30]);
		setBuzz(false);
		expect(buzzing.on).toBe(false);
		buzz(12);
		expect(vibrate).toHaveBeenCalledTimes(1);
		expect(localStorage.getItem('pppp.buzz')).toBe('off');
	});
});
