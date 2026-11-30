// @ suggestions for a message box (Chat, the M box): the Pibs whose handle, nickname or username starts with what
// follows the @, playing ones first, at most 5 (the scoreboard's rows: watchBoard keeps them).
import { board } from '../board.svelte';
import { nameOf, usernameOf } from '../pictures.svelte';
import { handleFor } from './bubble';

export type Suggestion = { id: string; online: boolean; handle: string };

export function suggest(query: string, me: string | undefined): Suggestion[] {
	const q = query.toLowerCase();
	return board.rows
		.filter((r) => r.userId !== me)
		.map((r) => ({ id: r.userId, online: r.online, handle: handleFor(nameOf(r.userId), usernameOf(r.userId).slice(1)) }))
		.filter((s) => [s.handle, nameOf(s.id), usernameOf(s.id).slice(1)].some((h) => h.toLowerCase().startsWith(q)))
		.sort((a, b) => Number(b.online) - Number(a.online))
		.slice(0, 5);
}
