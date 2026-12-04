// use:fitItems: shows only the items (default: li) that fit inside the element's height, hiding the rest from the
// first one that would be cut. Lists fill the space they get without ever scrolling. keep: an item that must stay in
// sight (the player's own row): if it would be cut, the items just above it give way instead. Re-checks on resize and
// when the list changes.
export function fitItems(node: HTMLElement, opts: string | { selector?: string; keep?: string } = 'li') {
	const { selector = 'li', keep } = typeof opts === 'string' ? { selector: opts, keep: undefined } : opts;
	const run = () => {
		const items = [...node.querySelectorAll<HTMLElement>(selector)];
		items.forEach((i) => (i.style.display = ''));
		const bottom = node.getBoundingClientRect().bottom + 0.5;
		let hiding = false;
		for (const i of items) {
			if (!hiding && i.getBoundingClientRect().bottom > bottom) hiding = true;
			if (hiding) i.style.display = 'none';
		}
		const kept = keep ? items.find((i) => i.matches(keep)) : undefined;
		if (!kept) return;
		kept.classList.remove('after-gap');
		kept.style.display = '';
		const at = items.indexOf(kept);
		const fit = () => {
			for (let i = at - 1; i >= 0 && kept.getBoundingClientRect().bottom > bottom; i--) items[i].style.display = 'none';
		};
		fit();
		// Ranked items (data-rank): "after-gap" on the kept one when the item shown before it is not the place above.
		if (kept.dataset.rank) {
			const prev = items.slice(0, at).findLast((i) => i.style.display !== 'none');
			if (prev && Number(prev.dataset.rank) !== Number(kept.dataset.rank) - 1) {
				kept.classList.add('after-gap');
				fit(); // the gap mark takes room too
			}
		}
	};
	const sizes = new ResizeObserver(run);
	sizes.observe(node);
	const changes = new MutationObserver(run);
	changes.observe(node, { childList: true, subtree: true });
	run();
	return {
		destroy() {
			sizes.disconnect();
			changes.disconnect();
		}
	};
}

// use:fitDrops: in an element whose height is set from outside (container-type: size), shows everything, then, while
// its content overflows, gives up parts by priority, lowest number first: [data-squeeze="n"] gets the class
// "squeezed" (a compact form) at step n, [data-drop="n"] is hidden at step n. Elsewhere (the element grows with its
// content) everything shows. Whatever fits again once a bigger part is gone comes back. Re-checks on resize and when
// the content changes.
export function fitDrops(node: HTMLElement) {
	let running = false;
	const run = () => {
		if (running) return;
		running = true;
		const steps: { at: number; el: HTMLElement; squeeze: boolean }[] = [];
		for (const el of node.querySelectorAll<HTMLElement>('[data-drop], [data-squeeze]')) {
			el.style.display = '';
			el.classList.remove('squeezed');
			if (el.dataset.squeeze) steps.push({ at: +el.dataset.squeeze, el, squeeze: true });
			if (el.dataset.drop) steps.push({ at: +el.dataset.drop, el, squeeze: false });
		}
		if (getComputedStyle(node).containerType === 'size') {
			steps.sort((a, b) => a.at - b.at);
			const over = () => node.scrollHeight > node.clientHeight + 1;
			const apply = (s: (typeof steps)[number], on: boolean) =>
				s.squeeze ? s.el.classList.toggle('squeezed', on) : (s.el.style.display = on ? 'none' : '');
			const taken: typeof steps = [];
			for (const s of steps) {
				if (!over()) break;
				apply(s, true);
				taken.push(s);
			}
			// Giving up a big part may have made room for a smaller one taken before it: bring back what fits,
			// the most wanted (last taken) first.
			for (const s of taken.slice(0, -1).reverse()) {
				apply(s, false);
				if (over()) apply(s, true);
			}
		}
		running = false;
	};
	const sizes = new ResizeObserver(run);
	sizes.observe(node);
	const changes = new MutationObserver(run);
	changes.observe(node, { childList: true, subtree: true, characterData: true });
	run();
	return {
		destroy() {
			sizes.disconnect();
			changes.disconnect();
		}
	};
}

// use:fillWindow: on screens at least minWidth wide, sets the element's height to what is left of the window below
// it (less whatever the page keeps under it), never below min px, so the page doesn't scroll; elsewhere it leaves the
// height alone. max: sets max-height instead, so the element may be shorter. Re-checks when the window or the page
// resizes.
export function fillWindow(
	node: HTMLElement,
	{ min = 360, minWidth = 761, max = false }: { min?: number; minWidth?: number; max?: boolean } = {}
) {
	const prop = max ? 'maxHeight' : 'height';
	let running = false;
	const run = () => {
		if (running) return;
		running = true;
		if (innerWidth < minWidth) node.style[prop] = '';
		else {
			// Down to the window's bottom, then back by whatever the page still overflows (padding, anything after it).
			const doc = document.documentElement;
			let h = Math.floor(innerHeight - (node.getBoundingClientRect().top + scrollY));
			node.style[prop] = `${Math.max(min, h)}px`;
			h -= Math.max(0, doc.scrollHeight - innerHeight);
			node.style[prop] = `${Math.max(min, h)}px`;
		}
		running = false;
	};
	const sizes = new ResizeObserver(() => requestAnimationFrame(run));
	sizes.observe(document.body);
	addEventListener('resize', run);
	run();
	return {
		destroy() {
			sizes.disconnect();
			removeEventListener('resize', run);
		}
	};
}
