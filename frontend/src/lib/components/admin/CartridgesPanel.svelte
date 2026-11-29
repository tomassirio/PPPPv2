<script lang="ts">
	import { onMount } from 'svelte';
	import { api } from '#lib/api.ts';
	import type { Cartridge } from '#lib/cartridges.ts';
	import { act } from './admin.svelte';

	let cartridges = $state<Cartridge[]>([]);
	let file = $state<FileList | null>(null);

	const load = async () => {
		const list = await act('Load cartridges', () => api<Cartridge[]>('GET', '/admin/cartridges'), undefined, true);
		if (list) cartridges = list;
	};
	onMount(load);

	async function upload(e: SubmitEvent) {
		e.preventDefault();
		const form = e.currentTarget as HTMLFormElement; // currentTarget is null once we await
		const f = file?.[0];
		if (!f) return;
		const body = new FormData();
		body.append('file', f);
		if (await act(`Upload ${f.name}`, () => api('POST', '/admin/cartridges', body))) {
			form.reset();
			await load();
		}
	}

	async function remove(id: string) {
		const ok = await act(`Delete ${id}`, () => api('DELETE', `/admin/cartridges/${encodeURIComponent(id)}`).then(() => true), `Delete cartridge ${id}? Players who picked it cannot play until it is uploaded again; their saves stay.`);
		if (ok) await load();
	}
</script>

<section class="panel" aria-labelledby="carts-h">
	<h2 id="carts-h" class="pixel">Cartridges</h2>
	<ul class="carts">
		{#each cartridges as cart (cart.id)}
			<li>
				<span class="info">
					<b>{cart.name}</b>
					<code title={cart.id}>{cart.id}</code>
				</span>
				<span class="muted size">{cart.cgb ? 'GBC' : 'GB'} · {Math.round(cart.size / 1024)} KB</span>
				<button class="danger del" aria-label="Delete {cart.name}" title="Delete" onclick={() => remove(cart.id)}>
					<svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
						><path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13" /></svg
					>
				</button>
			</li>
		{:else}
			<li class="muted">No cartridges uploaded.</li>
		{/each}
	</ul>
	<form class="row upload" onsubmit={upload}>
		<input type="file" accept=".gb,.gbc" required bind:files={file} aria-label="ROM file" />
		<button class="primary">Upload</button>
	</form>
</section>

<style>
	.carts {
		margin: 0;
		padding: 0;
		list-style: none;
	}
	.carts li {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 7px 0;
		border-bottom: 1px solid var(--border);
	}
	.info {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-direction: column;
	}
	code {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
		font-size: 11px;
	}
	.size {
		flex: none;
		font-size: 12px;
	}
	.del {
		flex: none;
		width: 32px;
		height: 30px !important;
		padding: 0 !important;
		display: grid;
		place-items: center;
	}
	.upload {
		flex-wrap: nowrap !important;
		align-items: center !important;
		gap: 8px;
	}
	.upload input {
		flex: 1;
		min-width: 0;
		font-size: 12px;
	}
</style>
