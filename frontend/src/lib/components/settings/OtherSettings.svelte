<!-- Settings › Other: phone buzz (touch screens) and the weekly report by email (GET/PUT /me/notifications, sent to
     the sign-in address; hidden while mail is off on the server or the weekly-email feature is). -->
<script lang="ts">
	import { api } from '#lib/api.ts';
	import { config, feature } from '#lib/config.svelte.ts';
	import { buzzing, setBuzz } from '#lib/buzz.svelte.ts';

	let { open }: { open: boolean } = $props();
	type Notifications = { weeklyEmail: boolean; email: string };
	let mine = $state<Notifications | null>(null);
	let saving = $state(false);
	let error = $state('');
	const email = $derived(config.mail && feature('weekly-email') && feature('weekly-report'));

	$effect(() => {
		if (open && email) {
			error = '';
			api<Notifications>('GET', '/me/notifications').then((n) => ((mine = n), (error = '')), () => (error = "Couldn't load your email settings."));
		}
	});

	async function setWeekly(input: HTMLInputElement) {
		saving = true;
		error = '';
		try {
			mine = await api<Notifications>('PUT', '/me/notifications', { weeklyEmail: input.checked });
		} catch {
			error = "Couldn't save that. Try again.";
			input.checked = mine?.weeklyEmail ?? false;
		} finally {
			saving = false;
		}
	}
	const touch = typeof matchMedia !== 'undefined' && matchMedia('(hover: none) and (pointer: coarse)').matches;
</script>

{#if touch}
	<section class="group" aria-labelledby="other-phone-h">
		<h3 id="other-phone-h">Phone</h3>
		<label class="row">
			<span>Buzz <small>when someone is near, tags you, or something happens in your game</small></span>
			<input type="checkbox" checked={buzzing.on} onchange={(e) => setBuzz(e.currentTarget.checked)} />
		</label>
	</section>
{/if}

{#if email}
	<section class="group" aria-labelledby="other-email-h">
		<h3 id="other-email-h">Email</h3>
		<label class="row">
			<span>Send me the weekly report every Sunday{#if mine}<small>to {mine.email}</small>{/if}</span>
			<input type="checkbox" checked={mine?.weeklyEmail ?? false} disabled={!mine || saving} onchange={(e) => setWeekly(e.currentTarget)} />
		</label>
		{#if error}<p class="error" role="alert">{error}</p>{/if}
	</section>
{/if}

{#if !touch && !email}
	<p class="empty">Nothing to set here yet.</p>
{/if}

<style>
	.group { display: grid; gap: 8px; margin-bottom: 18px; }
	.group h3 { margin: 0 0 2px; font-size: 12px; font-weight: 600; letter-spacing: 0.08em; text-transform: uppercase; color: var(--muted); }
	.row { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 8px 10px; border: 1px solid var(--border); border-radius: 10px; cursor: pointer; }
	.row span { display: grid; gap: 2px; }
	.row small { color: var(--muted); font-size: 12px; }
	.row input { width: 16px; height: 16px; margin: 0; flex: none; accent-color: var(--accent-text); cursor: pointer; }
	.error { margin: 0; color: var(--danger); font-size: 13px; }
	.empty { color: var(--muted); }
</style>
