// The server's settings the page needs (GET /api/v1/public/config, the backend's pppp.* properties, so a ConfigMap
// change reaches the browser without a rebuild). Loaded once by the root layout; until then (or if it fails) the
// defaults below, which match the backend's.
import { api } from '#lib/api.ts';

export type Config = {
	/** How long a link challenge waits for an answer. */
	challengeSeconds: number;
	/** The longest chat line. */
	chatMaxLength: number;
	/** The weekly report shows on Sundays from weeklyAt ("HH:mm") in this zone. */
	weeklyZone: string;
	weeklyAt: string;
	/** The longest nickname. */
	nicknameMaxLength: number;
	/** Where a day starts: daily rewards, Wonder Trade's one a day, the scoreboard's moves since today. */
	daysZone: string;
	/** Features switched off here (the backend's pppp.features). */
	disabled: Feature[];
	/**
	 * The product's name, what its players are called, its full title (alt texts) and image URLs in place of the
	 * bundled art (empty: the bundled one).
	 */
	brand: { name: string; player: string; players: string; title: string; logo: string; banner: string; signInTitle: string; favicon: string };
	/** The Fast button's speed; 1: no fast forward (no button). */
	fast: number;
	/** Wonder Trades a player may send a day. */
	wonderPerDay: number;
	/** Mails go out (pppp.mail.enabled): the email setting hides when off. */
	mail: boolean;
	/** B waves at players this many steps away or closer. */
	waveSteps: number;
	/** The Konami opera's diva: her name and face (an image URL; empty: the bundled one). */
	konami: { diva: string; face: string };
};

/** What an operator may switch off (backend Feature, kebab-case). */
export type Feature =
	| 'chat' | 'prayers' | 'god-messages' | 'dance' | 'waves' | 'radar' | 'notes' | 'bloodstains' | 'spectating'
	| 'feed-reactions' | 'link-cable' | 'wonder-trade' | 'daily-rewards' | 'mystery-gifts' | 'group-dex'
	| 'weekly-report' | 'weekly-email' | 'konami' | 'intro' | 'oak-face' | 'names' | 'helicopter' | 'credits' | 'aaaa' | 'short-texts';

/** Whether a feature is on (everything is, unless the server says otherwise). */
export const feature = (f: Feature) => !config.disabled.includes(f);

export const config = $state<Config>({ challengeSeconds: 60, chatMaxLength: 300, weeklyZone: 'Europe/Amsterdam', weeklyAt: '10:00', nicknameMaxLength: 24,
	daysZone: 'UTC',
	disabled: [],
	brand: { name: 'PPPPv2', player: 'Pib', players: 'Pibs', title: 'Pibs & Pibettes Play Pokémon V2', logo: '', banner: '', signInTitle: '', favicon: '' },
	fast: 4,
	wonderPerDay: 1,
	mail: false,
	waveSteps: 3,
	konami: { diva: 'PIBSIGNO.', face: '' }
});

/** "1 Pib", "3 Pibs" in this server's word for players. */
export const players = (n: number) => `${n} ${n === 1 ? config.brand.player : config.brand.players}`;

/** A page title: "Scoreboard · PPPPv2". */
export const title = (page?: string) => (page ? `${page} · ${config.brand.name}` : config.brand.name);

export async function loadConfig(): Promise<void> {
	try {
		Object.assign(config, await api<Config>('GET', '/public/config'));
	} catch {
		// keep the defaults
	}
}
