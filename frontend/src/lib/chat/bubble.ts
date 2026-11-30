// What a chat line looks like over a player's head on the game screen (GameScreen). Plain text, never HTML: the line
// is cut into segments and each is rendered as text (or an icon) in its own element.
//
// Inline:  **rainbow**  !!shout!!  ~~wobble~~  _glitch_  ((whisper))  @name (a player: their colour, and a ping)
//          a Pokémon's name (as their game spells it) turns into its icon; :shrug: ¯\_(ツ)_/¯; :fucku: 🖕
// Alone:   ok 👍 · gg 🏆 · lol / haha 😂 · :fucku: 🖕 · <3 a pulsing pixel heart · ? a red ! (an NPC noticing you)
//          zzz floating Z's · :youlost: an upside-down 👌 by the right leg (the circle game) · ((whisper)) a dashed bubble
// Unclosed or empty markers stay as typed.

export type Effect = 'rainbow' | 'shout' | 'wobble' | 'glitch' | 'whisper';
export type BubbleSeg =
	| { kind: 'text'; text: string }
	| { kind: Effect; text: string }
	| { kind: 'mention'; text: string; user: string }
	| { kind: 'mon'; text: string; species: number };
export type Special = 'heart' | 'notice' | 'zzz' | 'youlost';
export type Bubble = { emoji: string } | { special: Special } | { segs: BubbleSeg[]; whisper: boolean };

/** Who can be mentioned (handle: what follows the @, e.g. their username) and the Pokémon names (index + 1 = species). */
export type BubbleContext = { players?: { id: string; handles: string[] }[]; species?: string[] };

const SHRUG = '¯\\_(ツ)_/¯';
const ALONE: [RegExp, Bubble][] = [
	[/^(ok|okay|oki|okey)[.!]*$/i, { emoji: '👍' }],
	[/^gg+[.!]*$/i, { emoji: '🏆' }],
	[/^(lo+l+|lmao+|(ha){2,}h?|(ja){2,}j?)[.!]*$/i, { emoji: '😂' }],
	[/^:fucku:$/i, { emoji: '🖕' }],
	[/^<3+$/, { special: 'heart' }],
	[/^\?+$/, { special: 'notice' }],
	[/^z{3,}$/i, { special: 'zzz' }],
	[/^:youlost:$/i, { special: 'youlost' }]
];

const MARKS: [RegExp, Effect][] = [
	[/\*\*(.+?)\*\*/y, 'rainbow'],
	[/!!(.+?)!!/y, 'shout'],
	[/~~(.+?)~~/y, 'wobble'],
	[/\(\((.+?)\)\)/y, 'whisper'],
	[/_([^_]+?)_(?![\p{L}\p{N}_])/uy, 'glitch']
];

export function bubble(text: string, ctx: BubbleContext = {}): Bubble {
	const t = text.trim();
	for (const [re, b] of ALONE) if (re.test(t)) return b;
	const segs = parse(text, ctx);
	return { segs, whisper: segs.length === 1 && segs[0].kind === 'whisper' };
}

function parse(text: string, ctx: BubbleContext): BubbleSeg[] {
	const segs: BubbleSeg[] = [];
	let plain = '';
	const flush = () => {
		if (plain) segs.push({ kind: 'text', text: plain });
		plain = '';
	};
	const species = new Map((ctx.species ?? []).map((n, i) => [n.toLowerCase(), i + 1]));
	const handles = new Map((ctx.players ?? []).flatMap((p) => p.handles.map((h) => [h.toLowerCase(), p.id] as const)));
	let i = 0;
	outer: while (i < text.length) {
		const prev = i ? text[i - 1] : ' ';
		for (const [re, kind] of MARKS) {
			// _glitch_ only where an underscore starts a word (snake_case stays as typed).
			if (kind === 'glitch' && /[\p{L}\p{N}_]/u.test(prev)) continue;
			re.lastIndex = i;
			const m = re.exec(text);
			if (m && m[1].trim()) {
				flush();
				segs.push({ kind, text: m[1] });
				i = re.lastIndex;
				continue outer;
			}
		}
		if (text.startsWith(':shrug:', i)) {
			plain += SHRUG;
			i += 7;
			continue;
		}
		if (text.startsWith(':fucku:', i)) {
			plain += '🖕';
			i += 7;
			continue;
		}
		if (text[i] === '@' && !/[\p{L}\p{N}]/u.test(prev)) {
			const m = /@([\p{L}\p{N}._-]+)/uy;
			m.lastIndex = i;
			const hit = m.exec(text);
			const handle = hit?.[1].replace(/[._-]+$/, '');
			const user = handle ? handles.get(handle.toLowerCase()) : undefined;
			if (hit && handle && user) {
				flush();
				segs.push({ kind: 'mention', text: `@${handle}`, user });
				i += handle.length + 1;
				continue;
			}
		}
		if (/[\p{L}]/u.test(text[i]) && !/[\p{L}\p{N}]/u.test(prev)) {
			// Letters, then letters, digits, ' ♀ ♂ - or a dot between letters: Porygon2, Mr.Mime, Farfetch'd, Nidoran♀.
			const w = /[\p{L}](?:[\p{L}\p{N}'♀♂-]|\.(?=\p{L}))*/uy;
			w.lastIndex = i;
			const word = w.exec(text)![0];
			const n = species.get(word.toLowerCase());
			if (n) {
				flush();
				segs.push({ kind: 'mon', text: word, species: n });
			} else plain += word;
			i += word.length;
			continue;
		}
		plain += text[i++];
	}
	flush();
	return segs;
}

/**
 * An emote rather than something said: a lone swap (ok, gg, <3, :youlost: ...) or :shrug: alone. These show over the
 * player's head only; the chat list and overlay leave them out (unless an admin turns emotes on). A line with effects
 * (**rainbow**, !!shout!! ...) is something said: the list shows it with the markers taken out (plainText).
 */
export function isEmote(text: string): boolean {
	return !('segs' in bubble(text)) || /^\s*:shrug:\s*$/i.test(text);
}

/**
 * A line a chat command wrote (only the server writes lines starting with "/"): "/me waves", "/roll 17 d20",
 * "/flip heads", "/announce Tonight!". Null for anything else.
 */
export function commandLine(text: string): { kind: 'me' | 'roll' | 'flip' | 'announce'; text: string } | null {
	const m = /^\/(me|roll|flip|announce) ([\s\S]+)$/.exec(text);
	if (!m) return null;
	const kind = m[1] as 'me' | 'roll' | 'flip' | 'announce';
	if (kind === 'roll') {
		const [n, die] = m[2].split(' ');
		return { kind, text: `🎲 rolled ${n}${die ? ` (${die})` : ''}` };
	}
	if (kind === 'flip') return { kind, text: `🪙 flipped ${m[2]}` };
	if (kind === 'announce') return { kind, text: `📣 ${m[2]}` };
	return { kind, text: m[2] };
}

/** What a line says out loud (speech bubbles, the screen's chat lines): a command line's words, a /me whispered. */
export function spoken(text: string): string {
	const c = commandLine(text);
	return !c ? text : c.kind === 'me' ? `((${c.text}))` : c.text;
}

/** The line as plain text: the effect markers taken out (**hi** -> hi), :shrug: and :fucku: drawn. */
export const plainText = (text: string) => parse(text, {}).map((s) => s.text).join('');

/** What the chat's formats panel lists (:youlost: left out on purpose: a surprise). */
export const FORMATS: { example: string; insert: string; label: string }[] = [
	{ example: '**rainbow**', insert: '**text**', label: 'Rainbow' },
	{ example: '!!shout!!', insert: '!!text!!', label: 'Shout' },
	{ example: '~~wobble~~', insert: '~~text~~', label: 'Wobble' },
	{ example: '_glitch_', insert: '_text_', label: 'Glitch' },
	{ example: '((whisper))', insert: '((text))', label: 'Whisper' },
	{ example: '@name', insert: '@', label: 'Mention a Pib' },
	{ example: 'Pikachu', insert: 'Pikachu', label: 'A Pokémon becomes its icon' }
];
export const EMOTES: { example: string; shows: string }[] = [
	{ example: 'ok', shows: '👍' },
	{ example: 'gg', shows: '🏆' },
	{ example: 'lol', shows: '😂' },
	{ example: '<3', shows: '❤️' },
	{ example: '?', shows: '❗' },
	{ example: 'zzz', shows: '💤' },
	{ example: ':shrug:', shows: '¯\\_(ツ)_/¯' },
	{ example: ':fucku:', shows: '🖕' }
];

/** Whether a chat line mentions this player (any of their handles). */
export function mentions(text: string, handles: string[]): boolean {
	const lower = handles.map((h) => h.toLowerCase());
	for (const m of text.matchAll(/(^|[^\p{L}\p{N}])@([\p{L}\p{N}._-]+)/gu)) {
		if (lower.includes(m[2].replace(/[._-]+$/, '').toLowerCase())) return true;
	}
	return false;
}

/** The @word being typed just before the cursor: where its @ is and what follows it, or null. */
export function mentionAt(text: string, cursor: number): { start: number; query: string } | null {
	const m = /(^|[^\p{L}\p{N}])@([\p{L}\p{N}._-]*)$/u.exec(text.slice(0, cursor));
	return m ? { start: cursor - m[2].length - 1, query: m[2] } : null;
}

/** What to write after the @ for a player: their nickname without spaces, else (emoji, symbols) their username. */
export const handleFor = (nickname: string, username: string) => {
	const nick = nickname.replace(/\s+/g, '');
	return /^[\p{L}\p{N}._-]+$/u.test(nick) ? nick : username;
};

/** The letters of a segment, one element each (emoji and accented letters kept whole). */
export const letters = (text: string) => Array.from(text);
