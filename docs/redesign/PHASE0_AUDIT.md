# NOVA redesign: Phase 0 audit and plan

_22 Dec 2026. Covers the frontend at commit d8a0be6._

## 1. What's wrong with the current interface

These findings come from opening the app (light theme, 1280×860) and reading the code.

- **No identity.** Grey on white, Inter, one indigo accent and the default lucide icons. The home screen could be any admin
  template. Nothing tells a first-time user what NOVA is or who it's for.
- **Everything is the same box.** Every section is the same white card with the same border, radius and shadow, so
  nothing stands out and the eye has nowhere to start. The four stat boxes on Home have equal weight.
- **Engineering vocabulary in the UI.** "Phase 7", "Knowledge Graph", "Runs only on the on-device model", "Recent runs",
  confidence numbers, tool names such as `calendar.list`, "pipeline", "lineage". These are accurate but read like a system
  console.
- **Navigation is organised by system module, not by need.** Labels like "Overview", "Finance" and "Personal Memory" have
  no descriptions in the sidebar. Two items are placeholders: Knowledge Graph and Help & Support both show "in
  development".
- **The AI is invisible.** The assistant and agents are pages you have to find. Nothing on screen reacts, thinks or
  celebrates. Finishing a task strikes it through and nothing else happens.
- **No first-run experience.** New users land on an empty dashboard with no explanation and no tour.
- **Weak empty states.** For example "No transactions yet" in grey. They are correct but give no warmth or obvious next
  step beyond a sentence.
- **Mobile.** The sidebar becomes a drawer behind a hamburger. There's no bottom navigation, so the main areas are two taps
  away.
- **Small type everywhere.** 13 px body text and 11 px labels make the app feel dense and technical.
- **A real bug, already fixed:** the theme script was blocked by the production CSP (fixed in b089cff).

What already works well and must survive: an accessible structure (skip link, focus handling, ARIA), honest copy about
privacy and approvals, real data everywhere, a ₹ and en-IN format library, Ctrl+K search, light and dark themes, and axe
checks in the tests.

## 2. Functionality preservation checklist

Every item below must work after the redesign. The before/after report (Phase 8) re-checks each one.

**Account and session**
- [ ] Register, sign in, sign out, silent session refresh, session-expired redirect
- [ ] Edit profile (name, time zone), AI privacy switch (local-only), delete account
- [ ] Light, dark and system theme with no flash before first paint

**Shell**
- [ ] Every live route reachable from navigation: /, /tasks, /calendar, /finance, /documents, /insights, /assistant,
  /agents, /memory, /automations, /activity, /settings
- [ ] Ctrl+K command palette, "New" quick-create menu, "Ask NOVA" entry, notification bell (list, mark read, mark all
  read)
- [ ] Skip link, focus moves to main content on navigation, collapsible sidebar, mobile navigation

**Home**
- [ ] Today's schedule, priority tasks with complete, free time today, due bills, subscription renewals, monthly spending
- [ ] Daily briefing (today, refresh) and the link to set up the briefing automation

**Tasks**
- [ ] List, filters and status, create, edit, delete, complete and reopen, priority, due date, estimates
- [ ] Natural-language quick add (`POST /tasks/parse`), AI task suggestion (`POST /insights/task-suggestion`)

**Calendar**
- [ ] Events in a date range, create, edit, delete, conflicts, free slots (availability)

**Money**
- [ ] Monthly summary and month switcher, charts, transactions (add, delete, CSV import), categories
- [ ] Bills (add, edit, mark paid, delete), subscriptions (add, edit, delete), budgets (set, delete)
- [ ] Bill lineage ("where this bill came from"), the "never connects to your bank" notice

**Documents**
- [ ] Upload, list, search, change type, view text, download, delete, processing status
- [ ] Bill reading and review: pipeline overview, review issues (resolve, dismiss), run again

**Insights**
- [ ] Overview (model status, suggestions, anomalies with dismiss, forecast, workload), patterns
- [ ] Schedule suggestions (accept), what-if calculator, "ML or rules" shown on every result

**Chat with NOVA**
- [ ] Streaming chat, conversations (list, open, delete), private/general routing and its notice, sources, provider
  status

**AI Agents**
- [ ] The 8 agents with on/off switches and tool permissions, run a request (streamed steps), recent runs with step
  details, approvals (approve, reject)

**Memory**
- [ ] List, add, edit, delete, categories, sources

**Automations**
- [ ] Catalog, create (trigger, conditions, action), edit, pause and resume, run now, delete, history per automation,
  approvals for automation actions

**Activity and notifications**
- [ ] Activity history with filters; quiet hours and briefing time settings

**Quality**
- [ ] 69 frontend tests pass (updated only where wording intentionally changed, never weakened), axe checks, tsc, oxlint,
  production build, strict CSP (no inline scripts or external fonts)

## 3. Constraints that shape the design

- **No new external requests.** The CSP is `default-src 'self'`, so fonts are self-hosted (fontsource) and there are no CDNs.
- **Honesty rules carry over.** The companion and the agents never show "working" unless something is actually running (a
  streaming chat, an agent run with status RUNNING, a document being processed). Insights shown on Home come from real
  endpoints. Empty data gets an empty state, never a sample number.
- **Money stays sober.** The Money screen uses the same type and calm colours, with no jokes beside amounts and no
  celebration on spending.
- **All 8 agents already exist** in the backend (`AgentCatalog`) and are live, so the agent profiles are real.
- **Working hours are fixed in the backend** (scheduling 9 am–6 pm, free-time 8 am–9 pm). Making them per-user means a
  migration plus changes in three services. Decision: assess in Phase 7. Until then, onboarding shows the hours NOVA uses,
  not a setting that does nothing.
- **Interests and preferred communication style** have no backend field. They will be stored on this device and used by
  the interface (the companion's tone). The UI will say so. They are not sent to any AI.

## 4. Design plan

**Feeling:** a cheerful, tidy companion. Warm ivory paper, white surfaces, pastel colour only where it means something,
and one character, Nova, who carries the personality so the rest of the interface can stay calm and readable.

**Colour**
| Token | Hex | Role |
|---|---|---|
| Ivory | #FFFCF7 | App background |
| White | #FFFFFF | Surfaces |
| Charcoal | #29283A | Text |
| Lavender grey | #858296 | Secondary text at large sizes and icons. Small body text uses a darker #6A6780 to keep 4.5:1 contrast. |
| Violet | #7462F0 | Primary accent: buttons, focus, active navigation |
| Lavender #E9E2FF, pink #FFDDE8, butter #FFF0B8, mint #DDF5E8, powder blue #DCEEFF, peach #FFE2D0 | | Area tints (below) |

Colour encodes area, so the pastels form a system instead of decoration:
- Tasks: lavender
- Calendar: powder blue
- Money: mint
- Documents: peach
- Insights: butter
- Chat and NOVA: pink

Each tint has a deeper "ink" partner for icons and text on that tint. Status colours (success, warning, danger) stay
separate and accessible.

Dark theme: a night-plum palette (#17151F background, #211E2C surfaces) with the same tints dimmed, so the existing theme
switch keeps working.

**Type**
- Nunito Variable (rounded) for headings, numbers in hero spots and the companion's speech.
- Plus Jakarta Sans Variable for everything else.
- Base size moves from 13 px to 15 px.
- Scale: 13 / 15 / 17 / 20 / 26 / 34 / 44.
- Sentence case everywhere; no all-caps labels.

**Shape and depth**
- Radii follow hierarchy: 12 px controls, 20 px panels, 28 px hero surfaces, full pills for buttons and chips.
- Soft violet-tinted shadows, used only on things that float (menus, the companion, the dragged item).
- Panels sit on the ivory background with a hairline, not a shadow.

**Motion** (the `motion` library plus CSS, honouring `prefers-reduced-motion`)
- One orchestrated moment: Nova arriving with the greeting.
- Otherwise only motion that answers the user: navigation pill sliding, a page cross-fade, a task tick that pops with a
  small confetti burst and a happy Nova, toasts sliding in and out, and agent indicators that pulse only while something
  is running.
- No Lottie: the companion is SVG driven by state, so it's lighter, themable and fully controllable.

**The companion, Nova**
- A small floating star-cloud creature in lavender and pink, with big glossy eyes, blush cheeks and a single spark on top.
- 9 moods as real states: happy, thinking, working, excited, sleepy, confused, supportive, proud, error. Each mood changes
  the eyes, mouth, accessory and movement.
- Mood comes from real app state:
  - thinking while a chat reply streams;
  - working while an agent run or document reading is in progress;
  - excited or proud when all priority tasks are done;
  - supportive on a packed day;
  - sleepy after idle time;
  - confused when an agent needs clarification;
  - error when a request fails.

**Layout**
- Desktop: a slim ivory sidebar grouped as "Everyday" (6 areas) and "NOVA intelligence" (4), with Activity and Settings at
  the bottom. Each item has a plain description shown in tooltips, the page header and search.
- Mobile: a bottom bar with Home, Tasks, Calendar, Money and Chat, plus a "More" sheet for the rest.

Home:
```
┌──────────────────────────────────────────────┬───────────────┐
│ Good evening, Smoke                          │   (Nova)      │
│ 4 things to finish, no events, 2 bills       │  speech bubble│
│ [Help me organise my day]  [Add a task]      │               │
├──────────────────────────────┬───────────────┴───────────────┤
│ Today: timeline + priority   │ Your little daily briefing    │
│ tasks (tick to celebrate)    │ Coming up: bills, deadlines   │
├──────────────────────────────┼───────────────────────────────┤
│ What NOVA did (real activity)│ Insights (real numbers)       │
└──────────────────────────────┴───────────────────────────────┘
```

**Navigation names**
| Brief | Route | Was |
|---|---|---|
| Home | / | Overview |
| My Tasks | /tasks | My Tasks |
| My Calendar | /calendar | Calendar |
| My Money | /finance | Finance |
| My Documents | /documents | Documents |
| My Insights | /insights | Insights |
| Chat with NOVA | /assistant | AI Assistant |
| AI Agents | /agents | AI Agents |
| My Memory | /memory | Personal Memory |
| Automations | /automations | Automations |
| Activity Centre | /activity | Activity History |
| Settings | /settings | Settings |

Knowledge Graph and Help & Support were placeholders with no functionality. They leave the navigation. Help is replaced
by "Take the tour" and keyboard shortcuts in the account menu.

**Review against the brief:** the palette, the fonts and the companion are the brief's own direction. The generic risks
were identical cards and a decorative rainbow. The plan avoids them by tying each tint to an area, varying panel shapes
by role, and keeping motion to user actions plus one entrance.

## 5. Phases

| Phase | Scope | Done when |
|---|---|---|
| 1 | Tokens, fonts, primitives (button, card, badge, input, tabs, toast), motion setup, both themes | All screens pick up the new system; tests green |
| 2 | Sidebar, top bar, mobile bottom bar, page transitions, new names and descriptions | Every route reachable at all widths |
| 3 | Home | Real data only; empty states for a new account |
| 4 | Tasks, Calendar, Money, Documents, Insights | Checklist items pass in the browser |
| 5 | Nova companion with 9 moods wired to real state | Each mood seen in the browser |
| 6 | Chat, Agents, Memory, Automations | Checklist items pass |
| 7 | Welcome, personalisation, tour (persisted) | New account sees it once; can replay from settings |
| 8 | Full audit: build, tsc, lint, tests, routes, console, backend logs, mobile and tablet, axe, before/after report | No open regressions |
