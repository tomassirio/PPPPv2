<!-- The Game Boy Printer's paper: PRINTED (backend Printouts) for this player opens it as a strip of paper
     coming out, with Download (the PNG) and Print (the browser's print dialog, which can save a PDF). -->
<script lang="ts">
	import { on } from '#lib/events.ts';
	import { session } from '#lib/session.svelte.ts';

	let dialog = $state<HTMLDialogElement>();
	let id = $state<string | null>(null);
	let at = $state(0); // a later part of the same print rewrites the file: a new URL shows it
	const src = $derived(id ? `/api/v1/me/prints/${id}.png` : null);

	$effect(() =>
		on('PRINTED', (p: { user: string; id: string; at: number }) => {
			if (p.user !== session.me?.id) return;
			id = p.id;
			at = p.at;
			if (!dialog?.open) dialog?.showModal();
		})
	);

	// The browser's print dialog (which can also save a PDF) for just the paper: the page itself, with print CSS
	// (below) hiding all but the paper while <html> has .print-paper. Not a hidden iframe: Chrome on Android and
	// iOS Safari don't print an iframe's window.
	function print() {
		const html = document.documentElement;
		html.classList.add('print-paper');
		addEventListener('afterprint', () => html.classList.remove('print-paper'), { once: true });
		window.print();
	}
</script>

<dialog bind:this={dialog} aria-labelledby="print-h" onclick={(e) => e.target === dialog && dialog?.close()}>
	<h2 id="print-h">Printed!</h2>
	{#if src}
		<div class="paper"><img src="{src}?v={at}" alt="What your Game Boy Printer printed" /></div>
	{/if}
	<div class="row">
		<a class="btn primary" href="{src}?download=true&v={at}" download>Download PNG</a>
		<button type="button" class="btn" onclick={print}>Print or PDF</button>
		<button type="button" class="btn" onclick={() => dialog?.close()}>Close</button>
	</div>
</dialog>

<style>
	dialog {
		max-width: min(420px, calc(100vw - 32px));
		max-height: calc(100dvh - 32px);
		padding: 20px;
		border: 1px solid var(--border);
		border-radius: 16px;
		background: var(--panel);
		color: var(--text);
		box-sizing: border-box;
	}
	dialog::backdrop {
		background: rgb(0 0 0 / 0.55);
	}
	h2 {
		margin: 0 0 14px;
		font-size: 18px;
	}
	/* Thermal paper: off-white, a serrated tear at the bottom, sliding out of the printer. */
	.paper {
		max-height: 60dvh;
		overflow-y: auto;
		padding: 14px 14px 22px;
		background: #f7f5ee;
		box-shadow: 0 6px 20px rgb(0 0 0 / 0.3);
		mask: conic-gradient(from -45deg at bottom, #0000, #000 1deg 89deg, #0000 90deg) 50% / 12px 100%;
		animation: feed 1.2s steps(12) both;
	}
	.paper img {
		display: block;
		width: 100%;
		image-rendering: pixelated;
	}
	@keyframes feed {
		from {
			clip-path: inset(0 0 100% 0);
		}
		to {
			clip-path: inset(0 0 0 0);
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.paper {
			animation: none;
		}
	}
	@media print {
		:global(html.print-paper body *) {
			visibility: hidden;
		}
		:global(html.print-paper) dialog,
		:global(html.print-paper) .paper,
		:global(html.print-paper) .paper * {
			visibility: visible;
		}
		:global(html.print-paper) dialog {
			position: absolute;
			inset: 0 auto auto 0;
			max-width: none;
			max-height: none;
			margin: 0;
			padding: 0;
			border: 0;
			background: none;
		}
		:global(html.print-paper) dialog::backdrop {
			display: none;
		}
		:global(html.print-paper) h2,
		:global(html.print-paper) .row {
			display: none;
		}
		:global(html.print-paper) .paper {
			width: 60mm;
			max-height: none;
			overflow: visible;
			padding: 0;
			box-shadow: none;
			mask: none;
			animation: none;
		}
	}
	.row {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
		margin-top: 16px;
	}
	.btn {
		padding: 9px 14px;
		border: 1px solid var(--border);
		border-radius: 10px;
		background: transparent;
		color: var(--text);
		font: inherit;
		font-size: 14px;
		font-weight: 600;
		text-decoration: none;
		cursor: pointer;
	}
	.btn.primary {
		background: var(--accent);
		border-color: var(--accent);
		color: var(--on-accent, #1a1400);
	}
	.btn:focus-visible {
		outline: 3px solid var(--accent-text);
		outline-offset: 2px;
	}
</style>
