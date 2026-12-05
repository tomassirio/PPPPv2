// Players' Google photos and shown names by id (GET /players/pictures, /players/names), shared by every list that
// shows a player. A shown name is the nickname the player picked, else their Google name; players with neither
// show their e-mail's local part. NAMES_CHANGED {user, name} keeps them current. Usernames are "@" and that part.
import { api } from './api';
import { on } from './events';
import { shortUser } from './play';

export const pictures = $state<{ byUser: Record<string, string>; names: Record<string, string> }>({ byUser: {}, names: {} });

let loadedAt = 0;

let listening = false;

// Everyone a load already answered for, with or without a photo or name. Testing the maps alone refetched (and
// re-rendered every name, the whole chat included) every 10 s while a player without a photo was on screen.
const looked = new Set<string>();

/** Loads photos and names the first time, and again when someone unknown shows up, at most every 10 s. */
export async function needPicture(user: string) {
	if (!listening) {
		listening = true;
		on('NAMES_CHANGED', (e: { user: string; name: string }) => {
			pictures.names = { ...pictures.names, [e.user]: e.name };
		});
	}
	if (looked.has(user) || Date.now() - loadedAt < 10_000) return;
	loadedAt = Date.now();
	try {
		const [byUser, names] = await Promise.all([
			api<Record<string, string>>('GET', '/players/pictures'),
			api<Record<string, string>>('GET', '/players/names')
		]);
		pictures.byUser = byUser;
		pictures.names = names;
		[user, ...Object.keys(byUser), ...Object.keys(names)].forEach((u) => looked.add(u));
	} catch {
		/* initials and e-mail names instead */
	}
}

/** What the player is shown as: their nickname, their Google name, or the local part of their e-mail. */
export const nameOf = (user: string): string => pictures.names[user] ?? shortUser(user);

/** "@" and the local part of the player's e-mail. */
export const usernameOf = (user: string): string => `@${shortUser(user)}`;

/** What an @mention of the player can say: their username, or their nickname without spaces. */
export const handlesOf = (user: string): string[] => [shortUser(user), nameOf(user).replace(/\s+/g, '')];

/** Two letters for an avatar: the first and last word's initials, or the start of one word or the e-mail. */
export function initialsOf(user: string): string {
	return initials(pictures.names[user] ?? '') || [...shortUser(user)].slice(0, 2).join('').toUpperCase();
}

/** Initials of a name, letters only (a nickname may hold emoji or symbols, whose halves would show as boxes). */
export function initials(name: string): string {
	const words = name.split(/[\s@.]+/).filter((w) => /^\p{L}/u.test(w));
	const letter = (w: string) => [...w][0];
	return (words.length > 1 ? letter(words[0]) + letter(words.at(-1)!) : words[0] ? [...words[0]].slice(0, 2).join('') : '').toUpperCase();
}

// Holds live state and event subscriptions: hot-swapping it in dev would leave a fresh copy with no listeners
// while the page keeps the old one, so a change here reloads the page instead.
import.meta.hot?.accept(() => location.reload());
