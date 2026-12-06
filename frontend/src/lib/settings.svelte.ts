// The one Settings dialog (SettingsDialog, mounted by the root layout): the account menu and the controller's colour
// swatch open it, the swatch on the UI section. The section picked is kept while the page lives.
export type SettingsSection = 'ui' | 'controller' | 'other';

export const settings = $state<{ open: boolean; section: SettingsSection }>({ open: false, section: 'ui' });

export function openSettings(section?: SettingsSection) {
	if (section) settings.section = section;
	settings.open = true;
}
