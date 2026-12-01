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
};

export const config = $state<Config>({ challengeSeconds: 60, chatMaxLength: 300, weeklyZone: 'Europe/Amsterdam', weeklyAt: '10:00', nicknameMaxLength: 24,
	daysZone: 'UTC'
});

export async function loadConfig(): Promise<void> {
	try {
		Object.assign(config, await api<Config>('GET', '/public/config'));
	} catch {
		// keep the defaults
	}
}
