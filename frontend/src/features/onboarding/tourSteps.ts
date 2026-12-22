import type { NovaMood } from '../../components/nova/moods'

/** The guided tour: one stop per place, in the order people use them. */
export const tourSteps: { path: string; title: string; body: string; mood: NovaMood }[] = [
  { path: '/', title: 'This is Home', body: 'Your day at a glance: what’s due, what’s on, and a little daily briefing. Tap “Help me organise my day” whenever things feel busy.', mood: 'happy' },
  { path: '/tasks', title: 'My Tasks', body: 'Type tasks the way you’d say them, like “Call mum tomorrow 7pm”. I’ll work out the date, time and priority.', mood: 'excited' },
  { path: '/calendar', title: 'My Calendar', body: 'Switch between day, week and month. I’ll point out overlaps and show you your free time.', mood: 'thinking' },
  { path: '/finance', title: 'My Money', body: 'Bills, subscriptions, budgets and spending. I only record what you enter or import. I never touch your bank.', mood: 'supportive' },
  { path: '/documents', title: 'My Documents', body: 'Drop in bills and receipts. I’ll read them, file them and even record bills for you.', mood: 'working' },
  { path: '/insights', title: 'My Insights', body: 'Patterns and forecasts from your own data, each with a plain explanation of how it was worked out.', mood: 'thinking' },
  { path: '/assistant', title: 'Chat with NOVA', body: 'Ask me anything. Private questions are answered right here on your device.', mood: 'happy' },
  { path: '/agents', title: 'AI Agents', body: 'My little team can look things up and suggest changes, but nothing changes until you say yes.', mood: 'proud' },
  { path: '/automations', title: 'Automations', body: 'Little recipes for repetitive things: when this happens, NOVA does that. That’s the tour. Have fun!', mood: 'excited' },
]
