// What changed, for players: newest first, written by hand when a release has something to tell (the release number
// is the next patch bump of the latest v* tag: deploy.yml). The account menu marks the version "New" until the player
// opens the changelog (localStorage pppp.changelog = the newest version they saw).

export type Release = { version: string; date: string; items: string[] };

export const CHANGELOG: Release[] = [
	{
		version: '2.3.15',
		date: '2026-12-30',
		items: ['Link battles: only your first win against each Pib each day (UTC) gives points. Rematches still count in your record. Everyone’s past rematches were recounted the same way.']
	},
	{
		version: '2.3.12',
		date: '2026-12-27',
		items: ['The Elite Four medal is now bronze, and Mt. Silver has two more medals to give. One of them does not look right.']
	},
	{
		version: '2.3.11',
		date: '2026-12-26',
		items: ['Something broke on Mt. Silver. Those with nothing left to take from the summit may want to climb it one last time.', 'One more secret achievement.']
	},
	{
		version: '2.3.8',
		date: '2026-12-23',
		items: [
			'The first time you open the game each day, a countdown shows how long the season has left, who is just ahead of you and behind you, and which achievements you are closest to. The last three days look different.',
			'When the season ends, everyone sees the final podium once, even if you come back later.'
		]
	},
	{
		version: '2.3.7',
		date: '2026-12-22',
		items: ['Anyone who has stood at the summit of Mt. Silver before will find it occupied again, without another trip through the Elite Four.']
	},
	{
		version: '2.3.6',
		date: '2026-12-22',
		items: ['Gift Pokémon no longer wait for a free party slot: with a full party they go to the first PC box with room, and the card tells you which one. Any still waiting for you arrive on their own while you walk around.']
	},
	{
		version: '2.3.1',
		date: '2026-12-22',
		items: ['The notice about Mt. Silver fits phone screens and keeps its secret better.', 'The pibgrimage is not over............']
	},
	{
		version: '2.3.0',
		date: '2026-12-21',
		items: [
			'Something stirs on Mt. Silver. Those who have stood at the summit before may want to climb it again.',
			'The Hall of Fame has room for one more story.',
			'Three new secret achievements. You will know them when you see them.'
		]
	},
	{
		version: '2.2.57',
		date: '2026-12-17',
		items: [
			'PPPPv2 ends on 31 December at 17:00 Argentina time. You can keep playing after that, but the final standings, the End of Life Report and the rewards in PPPPv3 come from a snapshot taken at that moment.'
		]
	},
	{
		version: '2.2.56',
		date: '2026-12-08',
		items: ["Your own Pokémon's stats sheet now shows its Hidden Power: type and power. Only you can see it, nobody else's profile view shows it."]
	},
	{
		version: '2.2.54',
		date: '2026-12-07',
		items: [
			"New Hall of Fame page in the menu: every team that beat the Elite Four, and every team that beat Red on Mt. Silver, with each Pokémon's nickname and level. Beat him again with a different team and it gets its own entry."
		]
	},
	{
		version: '2.2.53',
		date: '2026-12-06',
		items: ['HM moves can be forgotten like any other move: teach a TM or a new move over Cut or Flash without a trip to the Move Deleter.']
	},
	{
		version: '2.2.52',
		date: '2026-12-06',
		items: [
			"Settings has a sidebar now: UI, Controller and Other. The Pokédex on the sides and your controller's colour live there (the colour swatch on the controller opens it).",
			'Get the weekly report by email every Sunday: turn it on in Settings › Other. Every mail has a link to stop them.',
			'New in Settings: turn off phone buzzes, the chat floating over the screen, or the daily reward and weekly report opening by themselves.'
		]
	},
	{
		version: '2.2.51',
		date: '2026-12-06',
		items: [
			'Play from a terminal: install pppp with one line (curl -fsSL https://raw.githubusercontent.com/tomassirio/PPPPv2/main/tui/install.sh | sh), run pppp login and approve the code on the page it opens, then run pppp. Same Game Boy, same save, with the scoreboard, chat and link cable beside it.'
		]
	},
	{
		version: '2.2.50',
		date: '2026-12-06',
		items: ["On phones, a trade or battle offer can wait: tap Later and it folds into a small bar at the top, so you can finish what you're doing in the game and open it again to accept."]
	},
	{
		version: '2.2.49',
		date: '2026-12-06',
		items: [
			"In a battle, see the Pokémon you're fighting: its stats and DVs, how good they are, its Hidden Power, held item and moves. Beside the game on a computer; on a phone, tap its name under the screen (and Minimize to put it away)."
		]
	},
	{
		version: '2.2.48',
		date: '2026-12-06',
		items: [
			"When a Pokémon tries to learn a new move, a card shows the move's type, power, accuracy, PP and what it does, next to the four it already knows. While you pick one to forget, the card follows the cursor and tells you how the new move compares.",
			"A Pokémon with a free move slot shows a short card with what it just learned."
		]
	},
	{
		version: '2.2.46',
		date: '2026-12-06',
		items: ['The game no longer slows to a crawl after a long time on /play: a busy chat used to pile up and drag the page down, Fast or not.']
	},
	{
		version: '2.2.44',
		date: '2026-12-05',
		items: ['Linking really works now: in the Trade Center and the Colosseum your Game Boy no longer lags seconds behind your buttons or runs you into the wall.']
	},
	{
		version: '2.2.43',
		date: '2026-12-04',
		items: [
			'Trading and battling over the link cable no longer freezes both Game Boys in the Trade Center or the Colosseum.',
			'A link that ends badly no longer leaves you unable to walk: Reset always frees your arrow keys.'
		]
	},
	{
		version: '2.2.39',
		date: '2026-12-04',
		items: [
			"Wonder Trade no longer overwrites a Pokémon in your saved party when you Reset after a trade. If your saved party is full, save the game with a free slot and the Pokémon on its way will join you."
		]
	},
	{
		version: '2.2.38',
		date: '2026-12-03',
		items: [
			'A new medal: the crown. Whoever stays #1 on the scoreboard the longest in one go wears it, and it moves the moment someone beats that run.',
			"Profiles show your longest run at #1 (or how long you've been on top right now), for everyone to see.",
			"The weekly report tells the week's story: who held #1 and for how long (with a timeline of the week), climbers and fallers, the big moments, the best catches, the Pibs' Pokédex firsts, link rivalries, and your own week against last week.",
			'Achievements show how many Pibs have each one.',
			'Profiles fit the screen without scrolling: a new Badges & stats tab and a livelier Link cable card with your recent links.'
		]
	},
	{
		version: '2.2.37',
		date: '2026-12-03',
		items: [
			'Medals! Beat the Elite Four and a gold medal shines next to your name; beat Red on Mt. Silver for a silver one. They show on your profile, in Your run and on every scoreboard. Hover one to see what it is for.',
			'Profiles: the Link cable card stays beside your party on smaller screens instead of dropping below it.'
		]
	},
	{
		version: '2.2.36',
		date: '2026-12-03',
		items: [
			'In the Trade Center and the Colosseum your partner is now their live ghost, moving as they move, instead of a still figure on the other chair.',
			'Your own chair in those rooms is marked with gold corners until you sit on it.',
			'Crystal: the Trade Center and the Colosseum are redecorated: a yellow trade hall with its big swap machine, and a battle room with a giant Poké Ball on the floor.'
		]
	},
	{
		version: '2.2.35',
		date: '2026-12-03',
		items: [
			'"Playing" and "Offline" are right again on the scoreboard: some Pibs who were playing showed as Offline.',
			'Idle Pibs (tab open, Game Boy paused) get a yellow dot, in "N online" and on the scoreboard.'
		]
	},
	{
		version: '2.2.33',
		date: '2026-12-03',
		items: ['Notes on the ground and bloodstains now stay for 90 days (and up to 50 of each per Pib), so leaving a new note no longer wipes your older ones. The ones that went missing are back.']
	},
	{
		version: '2.2.31',
		date: '2026-12-03',
		items: [
			'Changing boxes in the PC is quick: pick a box and it says "Changing to Box n…" and saves on its own, no questions.',
			'Box full after a catch? Dr. Egg calls instead of Bill, switches you to the next box with room and saves for you. If every box is full, he lets you know.'
		]
	},
	{
		version: '2.2.26',
		date: '2026-12-02',
		items: ["Other Pibs' profiles show their party's stars, stats, friendship and moves too, even if they haven't played since: read from their last save.", 'Legendaries stand out: Mewtwo, Lugia and Ho-Oh are the new S+ tier (Titan), with a dark violet frame and a gold flare going round it. The legendary birds and beasts (Articuno, Zapdos, Moltres, Raikou, Entei, Suicune) are S, in the red-gold frame, and count more towards your Trainer Score than before.']
	},
	{
		version: '2.2.25',
		date: '2026-12-02',
		items: [
			'Saving asks once: Save? Yes and it saves, no more "There is already a save file. Is it OK to overwrite?".',
			'New Pokémon tiers, by base stats: A is now every Pokémon with 525 or more (Gyarados, Snorlax, the final starters, the Eeveelutions...), plus Steelix, Scizor and Heracross. Golbat and Quagsire are C, Bayleef D.',
			'Every Pokémon in your party gets stars next to its tier: how good this one is, from its DVs (its genes) and the Stat Exp it earned battling.',
			'Profiles: click a party Pokémon for its stats sheet (stats, DVs, Stat Exp, friendship). Shiny ones carry a ✦, Pokérus shows as PKRS (☺ once cured), and a heart shows its friendship out of 255, warming up from 💔 to 💖.',
			'Hover a move on a profile (or tab to it) for its power, accuracy, PP left and what it does.'
		]
	},
	{
		version: '2.2.22',
		date: '2026-11-30',
		items: ['Mystery Gift Pokémon (like the Konami code prima donna) wait for a free spot in your party: if yours is full you now get told, and your other gifts keep arriving meanwhile.']
	},
	{
		version: '2.2.21',
		date: '2026-11-30',
		items: ['Your game is safer: the server now keeps your Game Boy every 5 minutes (and a few hours of copies), and a save you made in the game always wins over an older resume point. Sorry to everyone who lost progress today.', 'Praying too often? God lets you know how long until you can pray again.']
	},
	{
		version: '2.2.20',
		date: '2026-11-30',
		items: [
			'/dance in the chat: your trainer spins in place, and everyone around sees it. Stand still in the open to dance.',
			'/help lists the commands; click one to start typing it.',
			'Announcements from the admins pop up on everyone\'s screen.',
			'The M box suggests names after @, like the chat does.',
			'Badges & stats: a Gym Leader stays a mystery until you win their badge.'
		]
	},
	{
		version: '2.2.19',
		date: '2026-11-30',
		items: ['Pray: type /pray and your words in the chat (or tap 🙏 by the message box). Your prayer rises off your screen and reaches god, who may answer... or not. One prayer every 10 minutes.', 'Keys 1, 2 and 3 jump to the Scoreboard, Activity and Chat. M opens a little box to write a message without leaving what you are looking at (change them in Settings).']
	},
	{
		version: '2.2.18',
		date: '2026-11-30',
		items: [
			'Radar: when another Pib is on your map, out of sight but within 20 steps, a ring sweeps in from their side (they see one from you).',
			'Their name sits on the edge of your screen with an arrow pointing at them and how many steps away; phones buzz when someone comes near.',
			"Wave: press B within 3 steps of someone. Radar rings in your name's colour and a 👋 come out of you, for everyone around to see. B also closes the nearby player list that A opens.",
			'Chat: lines that tag you stand out, and @names show in their colour. While one is unread the chat badge says @ instead of a number.',
			'Being tagged is quieter: one line at the top of your screen instead of a big card.',
			'Activity: catches and sightings in a row fold into one line, rare ones stand out in their colour (legendary ones sparkle), points sit in a chip, and days are split into Today, Yesterday...',
			'React to anyone\'s activity with the chat\'s faces, and filter it: Everyone, Me, Catches, Milestones, Link.',
			'Scoreboard: a ⋮ shows the places between the top and you; the Latest list moved out (Activity has it all).'
		]
	},
	{
		version: '2.2.17',
		date: '2026-11-30',
		items: ['Game Boy Printer: "Print or PDF" works on phones too (Android and iPhone).']
	},
	{
		version: '2.2.16',
		date: '2026-11-29',
		items: [
			'Badges & stats: click a badge to meet its Gym Leader and their team (moves too, as your own game has them).',
			'The stats are tiles now, and "Linked with" counts everyone you ever linked with.'
		]
	},
	{
		version: '2.2.15',
		date: '2026-11-29',
		items: [
			'Achievements show how far along you are: a ring around each locked one, and a bar with what is left in its card (Pokémon of a set, levels, items, money, coins, Unown, phone numbers, eggs, trades, link wins; fills in the next time your game runs).',
			'Profiles on a computer show every achievement at once, a row of balls per category; "Next up" lists the ones you are closest to.',
			'Phones: swipe sideways on a profile to change its tab.',
			'The Game Boy Printer works: print from the Pokédex, the PC or Cianwood\'s Photo Studio and get the picture as a PNG (or print it / save a PDF).'
		]
	},
	{
		version: '2.2.14',
		date: '2026-11-29',
		items: [
			'Type @ in the chat to pick who to mention: ↑ ↓ to choose, Tab or Enter to put them in.',
			'↑ in an empty chat box brings back your last message.',
			'The chat no longer greys out while you are linked by cable.',
			'Linking is quicker: the Cable Club saves for the link without asking, and you walk straight in once your friend is connected (trade and battle).'
		]
	},
	{
		version: '2.2.13',
		date: '2026-11-29',
		items: [
			'Field moves ask in one word and go: "Surf?", "Cut?", "Strength?", "Headbutt?", "Rock Smash?", "Whirlpool?", "Waterfall?".',
			'Changing a PC box asks "Change box and save?".',
			'Click someone in the "N online" list to open their profile.'
		]
	},
	{
		version: '2.2.12',
		date: '2026-11-29',
		items: [
			'Chat without the mouse: press M to type, Enter to send (or Esc to leave), and your keys play the game again. Change the key in Settings → Keyboard.'
		]
	},
	{
		version: '2.2.11',
		date: '2026-11-29',
		items: [
			'The weekly report is taken on Sunday at 10:00 and stays the same until the next Sunday.',
			'Saving is as quick as healing: "Save?", then "Saving...".'
		]
	},
	{
		version: '2.2.10',
		date: '2026-11-29',
		items: [
			'Play with a controller: plug one in and press a button. Change its buttons in Settings → Controller.',
			'Full screen on computers: the button next to the volume, or F (change it in Settings → Keyboard).',
			'Phones held sideways: the game fills the height in its own shape, Link cable, Your run, Scores, Activity and Chat each get their own panel, and one strip of your choice shows in the top-left corner (Settings).',
			'"N online" now says who is Idle: their tab is open but their Game Boy is paused.',
			'Icons in the account menu, and this changelog.'
		]
	},
	{
		version: '2.2.9',
		date: '2026-11-29',
		items: [
			'Weekly report on Sundays from 10:00: the Pibs of the week, the week in numbers and its blackouts. Reopen it from Daily rewards.',
			'The online count no longer counts phones that went to sleep.',
			'The Konami code works again on phones.',
			'Consoles nobody is watching pause sooner, so everyone else plays faster.'
		]
	},
	{
		version: '2.2.8',
		date: '2026-11-27',
		items: [
			'React to bloodstains with the chat faces, and watch the replay of how they fell.',
			'Pibs’ Pokédex frames each Pokémon by its tier.',
			'Shared links show a preview picture.'
		]
	},
	{
		version: '2.2.0',
		date: '2026-11-26',
		items: [
			'Wonder Trade, daily rewards, bloodstains, Pibs’ Pokédex and your link history.',
			'A new intro from Professor TOM, and calls from someone on Mt. Silver…'
		]
	}
];

const KEY = 'pppp.changelog';
export const changelog = $state({ seen: read(), open: false });

function read(): string | null {
	try {
		return localStorage.getItem(KEY);
	} catch {
		return null;
	}
}

/** Whether there is an entry newer than the last one this browser saw. */
export const hasNew = () => !!CHANGELOG[0] && changelog.seen !== CHANGELOG[0].version;

export function openChangelog() {
	changelog.open = true;
	changelog.seen = CHANGELOG[0]?.version ?? null;
	try {
		if (changelog.seen) localStorage.setItem(KEY, changelog.seen);
	} catch {
		// not remembered
	}
}
