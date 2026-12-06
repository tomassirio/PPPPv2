<script lang="ts">
	import { config, feature, title } from '#lib/config.svelte.ts';
	import favicon from '#lib/assets/favicon.svg';
	import '../app.css';
	import { session } from '#lib/session.svelte.ts';
	import SettingsDialog from '#lib/components/SettingsDialog.svelte';
	import PrayerAlerts from '#lib/components/admin/PrayerAlerts.svelte';
	import { loadConfig } from '#lib/config.svelte.ts';
	import type { LayoutProps } from './$types';

	let { children }: LayoutProps = $props();
	loadConfig();
</script>

<svelte:head>
	{#if config.brand.favicon}<link rel="icon" href={config.brand.favicon} />{:else}<link rel="icon" type="image/svg+xml" href={favicon} />{/if}
	<link rel="preconnect" href="https://fonts.googleapis.com" />
	<link
		rel="stylesheet"
		href="https://fonts.googleapis.com/css2?family=Press+Start+2P&family=Inter:wght@400;500;600;700&display=swap"
	/>
	<title>{title()}</title>
</svelte:head>

{@render children()}
{#if session.me}<SettingsDialog />{/if}
{#if feature('prayers')}<PrayerAlerts />{/if}
