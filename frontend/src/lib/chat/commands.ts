// Chat commands: text starting with "/" (typed in Chat or the M box) goes to the server (POST /chat/commands), which
// writes the lines everyone sees (/me, /roll, /flip, /announce: see commandLine) or acts (whisper, challenge, gg,
// admin tools) and may answer only you ({reply}). /pray keeps its own endpoint: past one per 10 minutes it is lost in
// the void, silently.
import { api, ApiError } from '../api';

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

/** A WHISPER event: only its two players get it. */
export type Whisper = { from: string; to: string; text: string; at: number };
