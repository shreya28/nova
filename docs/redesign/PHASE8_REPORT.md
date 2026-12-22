# NOVA redesign: Phase 8 audit and before/after report

Date: 22 December 2026. Commits: 044a124 (phases 0–1), af029f5 (2), dd49ad7 (3), 2c5dce2 (4), 54f1dd5 (5–6), f0c2315 (7), plus the Phase 8 fix commit.

Backend: no changes. Every screen still uses the same API endpoints with the same request bodies. No database changes.

## 1. Checks run

| Check | Result |
|---|---|
| TypeScript (`tsc -b`) | Clean |
| Lint (`oxlint`) | Clean |
| Frontend tests (`vitest`) | 73 of 73 pass (69 before the redesign; 4 new: calendar views, onboarding flow, skip and replay tour, interest-based chat suggestions) |
| Production build (`vite build`) | Builds. Warning: main chunk is 666 kB minified (see section 4) |
| axe-core in jsdom (test suite) | Passes on every live route |
| axe-core in the real browser, all 12 routes, light and dark | No violations after the fixes in section 3 |
| Mobile width (375 px), all 12 routes | No sideways scrolling after the fixes in section 3 |
| Desktop width (1280 px) | All routes checked visually during phases 2–7 |
| Browser console (current page loads) | No errors. Older entries in the log came from mid-edit reloads and old CORS 403s |
| Backend logs (last 3 hours) | 0 ERROR lines. Only warnings at stack start-up (Kafka coordinator loading, one scheduler tick before the database was ready) |
| Reduced motion | `MotionConfig reducedMotion="user"` for all Motion animations, Nova uses `useReducedMotion` to stop its body movement and spinning accessories, and a CSS `prefers-reduced-motion` rule shortens CSS animations and transitions |

## 2. Functionality preservation checklist (before → after)

Each item was in the Phase 0 checklist. "Kept" means it works as before, verified by tests and/or in the browser.

### Account and shell
- Register, sign in, sign out, silent refresh, session-expired redirect: **kept** (tests).
- Edit profile (name, time zone), AI privacy switch, delete account: **kept**. Name and time zone can now also be set during the welcome.
- Light, dark and system theme with no flash: **kept**; both themes restyled and contrast-checked.
- Every live route reachable from navigation: **kept**. Renamed to friendly names (Home, My Tasks, My Calendar, My Money, My Documents, My Insights, Chat with NOVA, AI Agents, My Memory, Automations, Activity Centre, Settings). Routes are unchanged, so old links still work.
- Ctrl+K palette, New menu, Ask NOVA, notifications: **kept**; the palette also matches old names (for example "finance").
- Skip link, focus on navigation, collapsible sidebar, mobile navigation: **kept**; mobile now has a bottom tab bar plus a More drawer.
- Removed from navigation on purpose: the placeholder Knowledge Graph and Help pages. Neither had any functionality.

### Home
- Today's schedule, priority tasks with complete, free time, bills, renewals, spending: **kept**.
- Daily briefing and the briefing-automation link: **kept** as "Your little daily briefing".
- New: "Help me organise my day" shows real schedule suggestions; nothing is booked without a click. New: "What NOVA did for you" lists real agent runs.

### Tasks, Calendar, Money, Documents, Insights
- Tasks list, filters, create, edit, delete, complete, reopen, natural-language quick add, AI suggestion: **kept**. Added a celebration toast (plain wording in calm style).
- Calendar events, create, edit, delete, conflicts, free slots: **kept**. Added day, week and month views.
- Money summary, charts, transactions, CSV import, bills, subscriptions, budgets, bill lineage, "never connects to your bank" notice: **kept**. Kept sober, with no jokes or companion moods on financial figures.
- Documents upload, list, search, type, text, download, delete, processing, review pipeline: **kept**. Status text is now plain ("Reading your document…", "Read and filed").
- Insights overview, patterns, suggestions, what-if, "ML or rules" on every result: **kept**. Labels reworded to "Learned from your tasks" or "Simple rule". No unexplained scores.

### NOVA intelligence
- Chat streaming, conversations, private/general routing notice, sources, provider: **kept**. Added Nova avatar, typing indicator and suggestion cards. The first suggestion follows the person's interests.
- AI Agents: 8 agents, on/off switches, permissions, streamed runs, approvals, recent runs: **kept**. An agent shows "Working right now" only while its step is actually running. The tool name moved into a tooltip.
- My Memory list, add, edit, delete, categories, sources: **kept**.
- Automations catalog, create, edit, pause, resume, run now, delete, history, approvals, "Asks first": **kept**. The builder is now a visual WHEN → NOVA DOES → THEN recipe.
- Activity history and filters; quiet hours and briefing time: **kept**.

### New in the redesign
- Nova companion with 9 moods (happy, thinking, working, excited, sleepy, confused, supportive, proud, error), each tied to real app state, never faked.
- Welcome flow ("Hey! I'm NOVA."), personalisation, and a 9-step tour with Previous, Next, Skip and Finish. Progress survives reloads, and the tour can be replayed from the account menu or Settings.

## 3. Problems found in this audit and fixed

1. **Colour contrast (WCAG AA).** Four tokens failed 4.5:1 for small text:
   - The brief's lavender grey #858296 (3.6:1 on ivory) → #6F6C84 for text.
   - Pink ink #B43A6A → #A3305C.
   - Violet accent #7462F0 → #6650E6 (white on violet was 4.4:1, violet on its soft tint was 3.8:1).
   - Success green #23845A → #1D7550.

   The hues are unchanged; each is only slightly darker.
2. **Dark-mode calendar "today" marker:** white text on light blue (1.7:1) → dark text.
3. **Sidebar companion link:** its accessible name didn't contain its visible text (axe `label-content-name-mismatch`). It now uses the visible text plus a screen-reader-only "Chat with NOVA".
4. **Mobile sideways scrolling.** On AI Agents, long capability chips couldn't wrap (page was 773 px wide at 375 px). On Home, grid cards overflowed by 6 px. Both are fixed.

## 4. Known limitations and follow-ups

- **Bundle size: done after the audit.** Every page except Home and sign-in now loads on demand, as do the welcome flow, tour and Ctrl+K palette. React and the animation library sit in separate long-cached files. The main app file went from 666 kB to 68 kB, and the build no longer warns.
- **Working hours.** The backend uses fixed daytime hours for free-slot and focus suggestions. Per-person working hours would need a new database column and migration, so it was not done in this UI-only redesign. The welcome says plainly that this isn't available yet.
- **Device-only preferences.** Interests and communication style are kept in this browser only, by design (no personal data sent to the server), so they don't follow the person to another device. The UI says so where they are set.
- **Dependabot pull requests.** About 9 remain open and unreviewed from before the redesign.
