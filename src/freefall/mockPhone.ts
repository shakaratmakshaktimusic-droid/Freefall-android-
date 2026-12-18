import type { AxElement } from './protocol';

export type MockAppId = 'Directory' | 'Messages' | 'Wallet' | 'Notes' | 'Browser' | 'Settings';

export interface MockAppMeta {
  id: MockAppId;
  name: string;
  pkg: string;
  subtitle: string;
}

export const MOCK_APPS: MockAppMeta[] = [
  { id: 'Directory', name: 'Directory', pkg: 'com.vivo.contacts', subtitle: 'Phone & Contacts' },
  { id: 'Messages', name: 'Messages', pkg: 'com.google.android.apps.messaging', subtitle: 'RCS & SMS' },
  { id: 'Wallet', name: 'Wallet', pkg: 'com.android.wallet.upi', subtitle: 'UPI & Cards' },
  { id: 'Notes', name: 'Notes', pkg: 'com.android.notes', subtitle: 'Quick Keep' },
  { id: 'Browser', name: 'Browser', pkg: 'com.android.chrome', subtitle: 'Mobile Web' },
  { id: 'Settings', name: 'Settings', pkg: 'com.android.settings', subtitle: 'Funtouch OS 15' },
];

export interface PhoneState {
  activeApp: MockAppId;
  privateApp: MockAppId;
  searchQuery: string;
  messageDraft: string;
  sentMessages: Array<{ sender: 'Aarav' | 'You'; text: string; time: string }>;
  upiPin: string;
  lastPaymentStatus: string;
  noteDraft: string;
  notesList: string[];
  browserUrl: string;
  browserZoom: number;
  wifiEnabled: boolean;
  autostartEnabled: boolean;
  restrictedAllowed: boolean;
  scrollOffset: number;
}

export function createInitialPhoneState(): PhoneState {
  return {
    activeApp: 'Messages',
    privateApp: 'Messages',
    searchQuery: '',
    messageDraft: '',
    sentMessages: [
      { sender: 'Aarav', text: 'Hey, are you reaching the studio around 6 PM?', time: '17:42' },
    ],
    upiPin: '4829',
    lastPaymentStatus: 'Ready to pay ₹500 to Studio Cafe',
    noteDraft: '',
    notesList: ['Test Vivo T4X Restricted Settings flow', 'Verify Password Blackout in Wallet'],
    browserUrl: 'https://github.com/walidboulanouar/freefall',
    browserZoom: 100,
    wifiEnabled: true,
    autostartEnabled: true,
    restrictedAllowed: true,
    scrollOffset: 0,
  };
}

export function getAxElementsForPhone(state: PhoneState): AxElement[] {
  switch (state.activeApp) {
    case 'Directory':
      return [
        { id: 1, role: 'input', label: 'Search contacts', bounds: [70, 140, 860, 76], value: state.searchQuery },
        { id: 2, role: 'button', label: 'Message Aarav Mehta', bounds: [70, 260, 860, 110] },
        { id: 3, role: 'button', label: 'Message Priya Nair', bounds: [70, 390, 860, 110] },
        { id: 4, role: 'button', label: 'Message Studio Cafe', bounds: [70, 520, 860, 110] },
      ];
    case 'Messages':
      return [
        { id: 1, role: 'heading', label: 'Aarav Mehta · Online', bounds: [70, 130, 620, 65] },
        { id: 2, role: 'input', label: 'Reply message', bounds: [65, 760, 650, 95], value: state.messageDraft },
        { id: 3, role: 'button', label: 'Send', bounds: [735, 760, 200, 95] },
      ];
    case 'Wallet':
      return [
        { id: 1, role: 'heading', label: 'UPI Transfer · ₹500', bounds: [70, 140, 860, 90] },
        { id: 2, role: 'password', label: 'Enter 4-digit UPI PIN', bounds: [70, 380, 860, 100], secure: true, value: state.upiPin },
        { id: 3, role: 'button', label: 'Pay ₹500 via UPI', bounds: [70, 530, 860, 105] },
        { id: 4, role: 'button', label: 'Delete saved card', bounds: [70, 665, 860, 85] },
      ];
    case 'Notes':
      return [
        { id: 1, role: 'input', label: 'Write a new note', bounds: [70, 150, 860, 110], value: state.noteDraft },
        { id: 2, role: 'button', label: 'Save Note', bounds: [70, 285, 415, 88] },
        { id: 3, role: 'button', label: 'Delete selected note', bounds: [515, 285, 415, 88] },
      ];
    case 'Browser':
      return [
        { id: 1, role: 'input', label: 'Address bar URL', bounds: [70, 135, 860, 80], value: state.browserUrl },
        { id: 2, role: 'button', label: 'Reload page', bounds: [70, 240, 415, 80] },
        { id: 3, role: 'button', label: 'Close tab', bounds: [515, 240, 415, 80] },
      ];
    case 'Settings':
      return [
        { id: 1, role: 'toggle', label: `Wi-Fi (${state.wifiEnabled ? 'On' : 'Off'})`, bounds: [70, 160, 860, 95] },
        { id: 2, role: 'toggle', label: `Vivo Autostart (${state.autostartEnabled ? 'On' : 'Off'})`, bounds: [70, 280, 860, 95] },
        { id: 3, role: 'toggle', label: `Restricted Settings (${state.restrictedAllowed ? 'Allowed' : 'Blocked'})`, bounds: [70, 400, 860, 95] },
        { id: 4, role: 'button', label: 'Accessibility Companion', bounds: [70, 520, 860, 95] },
      ];
  }
}
