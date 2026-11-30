// Chat commands: text starting with "/" (typed in Chat or the M box) goes to the server (POST /chat/commands): /dance,
// and the admins' tools (/announce writes a line everyone sees: see commandLine); it may answer only you ({reply}).
// /pray keeps its own endpoint: past one per 10 minutes, Prayer.svelte says how long god needs (prayerWait).
import { api, ApiError } from '../api';
import { prayerWait } from './prayer.svelte';

export type Command = { usage: string; about: string; admin: boolean };

/** Runs one command; resolves to a line only you see (or null). Throws ApiError for a refusal. */
export async function runCommand(text: string): Promise<string | null> {
	const prayer = /^\/pray(?:\s+([\s\S]*))?$/i.exec(text);
	if (prayer) {
		if (!prayer[1]?.trim()) throw new ApiError(400, 'Say something after /pray.');
		try {
			await api('POST', '/me/prayers', { text: prayer[1] });
		} catch (e) {
			if (!(e instanceof ApiError && e.status === 429)) throw e;
			prayerWait.text = e.detail;
			prayerWait.at = Date.now();
		}
		return null;
	}
	const r = await api<{ reply: string | null }>('POST', '/chat/commands', { text });
	return r?.reply ?? null;
}

let listed: Promise<Command[]> | null = null;
/** The commands you may use (the Aa menu), fetched once. */
export function commands(): Promise<Command[]> {
	listed ??= api<Command[]>('GET', '/chat/commands').catch(() => ((listed = null), []));
	return listed;
}
