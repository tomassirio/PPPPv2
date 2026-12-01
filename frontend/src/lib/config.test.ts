import { describe, expect, it } from 'vitest';
import { config, feature } from './config.svelte.ts';

describe('feature', () => {
	it('is on unless the server switched it off', () => {
		expect(feature('chat')).toBe(true);
		config.disabled = ['chat', 'konami'];
		expect(feature('chat')).toBe(false);
		expect(feature('wonder-trade')).toBe(true);
		config.disabled = [];
	});
});
