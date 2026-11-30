// A prayer refused for now (one per 10 minutes): the server's words ("God is listening… try again in 7 min"), shown
// on the player's own screen by Prayer.svelte.
export const prayerWait = $state({ text: '', at: 0 });
