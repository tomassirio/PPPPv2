<script lang="ts">
	import { feature } from '#lib/config.svelte.ts';
	import favicon from '#lib/assets/favicon.svg';
	import '../app.css';
	import PrayerAlerts from '#lib/components/admin/PrayerAlerts.svelte';
	import { loadConfig } from '#lib/config.svelte.ts';
	import type { LayoutProps } from './$types';

	let { children }: LayoutProps = $props();
	loadConfig();
</script>

<svelte:head>
	<link rel="icon" type="image/svg+xml" href={favicon} />
	<link rel="preconnect" href="https://fonts.googleapis.com" />
	<link
		rel="stylesheet"
		href="https://fonts.googleapis.com/css2?family=Press+Start+2P&family=Inter:wght@400;500;600;700&display=swap"
	/>
	<title>PPPPv2</title>
</svelte:head>

{@render children()}
{#if feature('prayers')}<PrayerAlerts />{/if}
