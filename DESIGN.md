---
name: Campus Ledger
description: A student's money drawn as objects they recognise, bank cards, category-coloured budget rows, and a lit ink header, in one light warm-stone theme.
colors:
  ground: "#F1EFEA"
  panel: "#FBFAF7"
  hairline: "#E4E0D6"
  control-border: "#D5CFC3"
  ink: "#1A1F2E"
  muted: "#6B6658"
  header-band: "#16233A"
  header-panel-fill: "#1F2F4C"
  header-panel-border: "#34466A"
  header-track: "#2A3B5C"
  muted-on-ink: "#A9B2C6"
  brass-rule: "#B8954A"
  brass-accent: "#D9B76A"
  brass-text-light: "#8A5A00"
  income: "#1E6B45"
  income-bg: "#DFF1E6"
  danger: "#B23A28"
  danger-bg: "#FBEDEA"
  warn: "#C8811A"
  unusual-bg: "#FFF6E0"
  unusual-border: "#E8C77A"
  money-in-on-ink: "#9FDDB9"
  money-out-on-ink: "#F2B8A8"
  cat-food: "#8A5A00"
  cat-food-bg: "#F7EBD0"
  cat-bills: "#1F3F95"
  cat-bills-bg: "#E7ECF8"
  cat-transport: "#0E6A65"
  cat-transport-bg: "#E3F0EE"
  cat-entertainment: "#6B2E7A"
  cat-entertainment-bg: "#F0E4F3"
  cat-other: "#6B6658"
  cat-other-bg: "#ECE8DE"
  card-savings: "#1F3F95"
  card-ewallet: "#0E7C76"
  card-usdt: "#2A2C31"
typography:
  display:
    fontFamily: "EB Garamond, Georgia, Times New Roman, serif"
    fontSize: "52px"
    fontWeight: 500
    lineHeight: 1.1
    letterSpacing: "-0.3px"
    fontFeature: "lining-nums tabular-nums"
  headline:
    fontFamily: "EB Garamond, Georgia, Times New Roman, serif"
    fontSize: "22px"
    fontWeight: 500
    lineHeight: 1.25
  title:
    fontFamily: "EB Garamond, Georgia, Times New Roman, serif"
    fontSize: "18px"
    fontWeight: 500
    lineHeight: 1.3
  body:
    fontFamily: "EB Garamond, Georgia, Times New Roman, serif"
    fontSize: "17px"
    fontWeight: 400
    lineHeight: 1.5
  control:
    fontFamily: "EB Garamond, Georgia, Times New Roman, serif"
    fontSize: "16px"
    fontWeight: 500
    lineHeight: 1.2
  caption:
    fontFamily: "EB Garamond, Georgia, Times New Roman, serif"
    fontSize: "14px"
    fontWeight: 400
    lineHeight: 1.35
rounded:
  control: "8px"
  panel: "12px"
  card: "14px"
  pill: "999px"
spacing:
  page-pad: "32px"
  page-pad-mobile: "16px"
  gap-sm: "8px"
  gap-md: "16px"
  gap-lg: "28px"
components:
  button-ink:
    backgroundColor: "{colors.header-band}"
    textColor: "#FFFFFF"
    rounded: "{rounded.control}"
    height: "40px"
    padding: "0 16px"
    typography: "{typography.control}"
  button-brass:
    backgroundColor: "{colors.brass-accent}"
    textColor: "{colors.header-band}"
    rounded: "{rounded.control}"
    height: "40px"
  button-default:
    backgroundColor: "{colors.panel}"
    textColor: "{colors.ink}"
    rounded: "{rounded.control}"
    height: "40px"
  button-danger:
    backgroundColor: "{colors.danger}"
    textColor: "#FFFFFF"
    rounded: "{rounded.control}"
    height: "40px"
  input:
    backgroundColor: "#FFFFFF"
    textColor: "{colors.ink}"
    rounded: "{rounded.control}"
    height: "40px"
    padding: "0 12px"
    typography: "{typography.control}"
  panel:
    backgroundColor: "{colors.panel}"
    textColor: "{colors.ink}"
    rounded: "{rounded.panel}"
    padding: "20px"
  bank-card:
    backgroundColor: "{colors.card-savings}"
    textColor: "#FFFFFF"
    rounded: "{rounded.card}"
    padding: "18px 20px"
  appbar:
    backgroundColor: "{colors.header-band}"
    textColor: "#FFFFFF"
---

# Design System: Campus Ledger

Recorded from the shipped files `src/main/resources/web/{styles.css,index.html,app.js,icons.svg,fonts/}`. Where `.impeccable/surfaces/src-main-resources-web-index-html.md` and the build differ, the build is described. `.impeccable/mocks/` is a non-shipping comp and is not a source.

## Overview

**Creative North Star: "The Wallet on the Desk"**

A student's money held as the objects they recognise: accounts are real bank cards, budgets are category-coloured prepaid rows, net worth sits in a lit ink header. One light theme only (dark mode was removed). Warm stone ground, ink navy, brass used sparingly, EB Garamond for everything including money. Density is calm: 28px between sections, hairline-bordered panels, no shadows at rest.

The product refuses the category default of grey KPI tiles and donut charts above a table. Charts are plain SVG bars and a stacked bar; budgets are cards, not dials.

**Key Characteristics:**
- One serif face, lining tabular figures for every amount (`.num`).
- Ink header band with a 3px brass rule is the single dark anchor on each page.
- One category palette drives transaction icons, budget rows, notices, and the category chart.
- Every form control is 40px tall with 16px text.
- Flat surfaces separated by 0.5px hairlines.

## Colors

Warm stone neutrals, an ink-navy band, brass accents, and five category hues. Values are in the frontmatter.

### Primary
- **Ink Band** (header-band): app bar, Ledger hero, primary buttons, active Banking task, step 2 Director bar, send button, checked switches.
- **Brass Accent** (brass-accent): active tab underline, unread badge, brass button, "+ Add expense", step badge, selected card outline. Brass Rule (brass-rule) is the 3px band underline and pending-state dashed borders.
- **Brass Text** (brass-text-light): brass-coloured text on light ground only (links on hover, citations, "waiting" states). Brass accent is never used as text on light.

### Neutral
- **Stone Ground** (ground) page; **Panel** (panel) cards and panels; **Hairline** (hairline) 0.5px dividers and panel borders; **Control Border** (control-border) 1px on inputs and secondary buttons; **Ink** (ink) text; **Muted** (muted) secondary text and placeholders.
- On ink: **Muted on Ink** (muted-on-ink), panel fill and border, track.

### Semantic
- Income green (income, income-bg), danger red (danger, danger-bg), warn amber (warn) for near-threshold fills, unusual cream (unusual-bg, unusual-border) for flagged entries. On ink, money in/out use the pale mint and salmon tints.

### Category palette
Food amber, Bills blue (also Transfer), Transport teal, Entertainment plum, Income green, Other stone. Each is a foreground plus a tint, applied through `--cat-fg` / `--cat-bg` on `.cat-*` classes so icon circles, budget cards, notices, and chart bars read the same variable. Account composition uses `--comp-savings #5B7FD6`, `--comp-ewallet #3FB8AF`, `--comp-usdt #C9CDD6`, `--comp-other #8B93A7`; bank card faces use card-savings, card-ewallet, card-usdt. Persona cards add their own faces (`#9A4A12`, `#6B2E7A`, `#1E6B45`, plus the card colours).

### Named Rules
**The Brass Is Small Rule.** Brass marks one thing at a time: the active tab, the one primary action on ink, a selected card. It is never a large fill on the light ground.

**The One Palette Rule.** A category has one colour pair everywhere. Do not introduce a second hue for the same category in a chart or badge.

## Typography

**Font:** EB Garamond, self-hosted (`fonts/eb-garamond-latin.woff2`, italic file, weights 400-800 variable), fallback Georgia, Times New Roman, serif. No external font URLs. Monospace appears only in the tool-call payload block.

**Character:** a bookish, ledger-like serif that makes money feel written down. Hierarchy comes from size and weight 500/600, not from a second family.

### Hierarchy
- **Display** (500, 52px / 44px mobile, 1.1, -0.3px): net worth whole units; cents at 32px / 26px in muted-on-ink.
- **Headline** (500, 22px, 1.25): page section headings (`.h2`, `.bank-title`, `.demo-step-title`); chat empty title is 30px.
- **Title** (500, 18px, 1.3): sub-sections, loans title, sidebar titles at 17px.
- **Body** (400, 17px, 1.5; 16px under 760px): default; assistant messages 17px / 1.6.
- **Control** (500, 16px): every button, input, select, tab-like control.
- **Caption** (14-15px, muted): sublines, field labels, table cells at 15px, helper text. 13px is the floor for labels and pills; 11-12px appears only on the mini DuitNow cards and unread badge.

### Named Rules
**The Lining Figures Rule.** Every amount, balance, count and percentage uses `lining-nums tabular-nums` (`.num` class, plus table amount cells and `.field-prefix` inputs) so columns align.

**The Same Size Rule.** Inputs, selects and buttons are 40px tall, 16px text, 8px radius, with one exception: the pill-shaped header "+ Add expense" is 44px. Weight, not size, marks an amount field (600).

## Layout

Page container is 1240px max with 32px side padding (16px under 760px). The Ledger hero band is full width with content inset to the same column. Sections stack with 28px gaps; grids use 16px gaps.

- **Ledger:** hero 3fr/2fr grid (net worth 52px, composition bar, 3-column legend; right panel with month switcher, In/Out bars, flagged row, full-width brass "+ Add expense"). Below: three bank cards in one row (horizontal snap scroller at 82% width on mobile), then two columns Recent transactions / Budgets, All transactions with search and a "Filter and sort" disclosure, Insights (2-column chart grid, the account distribution card spans both columns), then two management panels ("Manage accounts", "Manage budgets").
- **Assistant:** chat column (messages max 640px, centred; empty state 520px with heading, composer, 2x2 suggestion tiles) plus a fixed 230px sidebar (Notices, Sources, Tool activity as panels). Under 760px the sidebar stacks and panels become collapsible.
- **Banking:** 150px task list / fluid task panel / 200px Loans column, 24px gaps. Under 1024px Loans drops under the task; under 760px the task list becomes a horizontal pill scroller.
- **Demos:** step 1 persona grid (3 columns, 2 at 1024, 1 at 760); step 2 Director block with an ink title bar and a 3fr/2fr body (triggers and controls left, log right). Persona selection and Director are separate panels.
- Breakpoints: 1024px and 760px only. Data tables collapse to labelled cards under 760px.

## Elevation & Depth

Flat. Depth is carried by tone (ground, panel, white fields) and 0.5px hairlines. The one shadow is the receipt dialog (`0 18px 60px rgba(22,35,58,.28)` over a 50% ink backdrop). Bank cards use a 135deg white-to-transparent sheen, not a shadow.

**The Flat Surface Rule.** Panels, cards and rows carry no shadow at rest or on hover; hover is a background tone shift.

## Shapes

Radii: 8px controls and small buttons, 12px panels, 14px bank cards (10px on mini cards), 999px pills and chips, 50% icon circles and avatars. Brass-ruled or dashed borders mark pending states. Bank cards are 1.7:1 (persona cards 2.1:1) with a 36x27 gold chip at left-middle, a 2x3 cell grid inside a 5px-rounded plate.

## Components

### Buttons
- Shared: 40px, 16px, 8px radius, 1px border, 0.15s background transition.
- **Default:** panel fill, control-border; hover `#ECE8DF`.
- **Ink / primary:** ink band fill, white text; hover `#1F3152`.
- **Brass:** brass-accent fill, ink text, weight 600; hover `#E1C27A`. The header "+ Add expense" is a full-width brass pill.
- **Ghost:** transparent, 1px ink border. **Danger:** danger fill; **danger ghost:** danger text on a pale red border.
- **Disabled:** 55% opacity, `not-allowed`. Icon-only buttons are 32-40px.
- **Focus:** two-tone ring, 2px ink outline plus 4px brass halo; on ink and card surfaces, a 2px brass outline.

### Inputs / Fields
White fill, 1px control-border, 8px radius, 12px padding, muted 14px labels above. Currency fields show an "RM" prefix inside the 40px box. Error: `aria-invalid="true"` turns the border danger and a 14px danger message follows. Disabled: `#EFEBE2` fill, muted text. Checkboxes and radios are 18px with ink accent. The "Force Override Budget Limit" checkbox row (`allowOverBudget`) appears in the receipt dialog and the Banking cash, bill and DuitNow forms.

### Segmented control, switches
Deposit | Withdraw is an 8px-radius segmented control, checked segment ink with white text. Notice review switches are 40x24 pills, checked ink track with a brass knob.

### Pills and badges
13px, 999px radius. States: ok (white, outlined in category colour), near (category fill, white text), over (danger fill), unusual (cream with amber border), pending (brass outline). Type and status pills use category tints (Savings blue, E-wallet teal, Stablecoin grey, Active/Paid green, Rejected red, Pending cream). Count and unread badges are 18-20px ink or brass.

### Bank card
Account types SAVINGS (`#1F3F95`), STUDENT_EWALLET (`#0E7C76`), STABLECOIN (`#2A2C31`). Top row type and id (13px), middle row chip then balance (22px), bottom name and rule line (display-only mirrors, see Known gaps). White text on all faces. Mini version with a 30x22 chip is the DuitNow "From" radio: checked state is a 2px brass outline plus a brass check badge.

### Budget card
Category-tinted fill and border, white icon disc, 21px "left" amount, 5px meter on white. Fill is category colour; near-threshold turns warn amber; over turns danger red and the left amount turns red. A 2px tick marks the alert threshold. Cards sort over, then near, then rest by burn rate.

### Transaction rows and table
Recent list: 36px category icon circle, 16px title, 14px muted sub line, right-aligned amount (income green), "unusual" pill on flagged entries. All-transactions table: 15px, 13px muted headers, 0.5px row rules, right-aligned tabular amounts, delete icon action that reddens on hover. A newly saved row flashes cream for 2.5s.

### Navigation
App bar: ink band, brass bottom rule 3px (rule becomes ink on the Ledger tab), brand left, tabs right. Tabs are 17px text buttons, muted-on-ink inactive, white with a 2px brass underline active, `role="tab"`/`aria-selected`. An outlined brass pill shows the active demo persona with a "Restore" link. Banking task list: 40px pill buttons, active is ink.

### Assistant
Composer is a 24px-radius panel with a send disc (ink, brass icon) and character count. Suggestion tiles are 56px cards with a brass-text icon; once a chat exists they become a single 34px pill row. User messages are `#E4E0D6` bubbles; assistant messages are unframed text. Thinking and tool calls fold into 32px disclosure rows; notices carry a 3px category left border, with read state at reduced weight.

### Receipt dialog (Add expense)
Native `<dialog>` 480px wide, 14px radius, with its own exception banner slot; full screen under 760px.

### Loan and persona cards
Loan cards: panel fill, 5px green progress bar, pending loans have a brass dashed border and approve/reject buttons. Persona cards are bank cards with their own face colours, a brass "Loaded" pill, white Load button; active card has a brass outline. Director tiles are 40px bordered rows with states done (muted), current (brass inset ring), buster (danger).

### Banners and bars
Exception banner (`#exception-banner`): sticky, danger-bg, 4px danger left border, 40px dismiss. Persistence bar (`#persistence-bar`): footer in panel fill with a 14px muted status line and a reload button.

### Icons
40 Tabler-style outline symbols in `icons.svg`, referenced as `<svg class="i"><use href="icons.svg#i-…"/>`, 18px default (14-17px inside discs and buttons), stroke `currentColor`.

## AGENTS.md section 5.2 map

- **Four charts:** Category spending bars (`#chart-category`), Income vs Expense cashflow bars (`#chart-cashflow`), Account distribution stacked bar with row legend (`#chart-accounts`), all in the Ledger "Insights" section; Budget burn-rate gauges are the budget cards in `#gauges` ("Budgets" section). All SVG, drawn by `drawCategoryChart`, `drawCashflowChart`, `drawAccountChart`, `drawGauges` from `GET /api/analytics/summary`.
- **Threshold-coloured gauges:** budget meter fill changes at the alert threshold (amber) and over 100% (red) in `.budget-card--near` / `.budget-meter__fill--over`.
- **Force Override Budget Limit:** checkbox `allowOverBudget` in the receipt dialog and Banking forms.
- **Anomaly badges:** "unusual" pill on Recent and All-transactions rows, the Ledger hero flagged row, and "unusual spending" notices in the Assistant sidebar.
- **Server-side filter/sort:** "Filter and sort" disclosure and search above All transactions; state `txFilterState` is sent as query parameters to `GET /api/transactions`.
- **Exception banner:** `#exception-banner` below the app bar. **Persistence status:** `#persistence-bar`, a chip in the sidebar.
- **AI console:** the floating Assistant window (mode badge, sources, tool activity).

## Do's and Don'ts

### Do:
- **Do** use the 40px / 16px / 8px control spec for every new input, select and button.
- **Do** wrap amounts in `.num`.
- **Do** colour any category-linked element through `--cat-fg` / `--cat-bg`.
- **Do** keep brass accent on ink or on small marks; use brass-text-light for brass text on light ground.
- **Do** keep the two-tone focus ring on light surfaces and brass outline on ink and card surfaces.
- **Do** keep business logic out of the GUI: filtering, sorting, totals and rules come from the Java API; JS only formats and draws.

### Don't:
- **Don't** add a dark theme or a second font family.
- **Don't** add shadows to panels, cards or rows; the receipt dialog is the lone shadow.
- **Don't** add grey KPI tiles or donut charts.
- **Don't** hardcode a second palette for categories.
- **Don't** reference external fonts, icon sets or URLs.

## Known gaps

- **Display constants mirrored from Java in `app.js` (line ~1502):** `EWALLET_CAP = 1500`, `STABLECOIN_FEE = 1`, `SAVINGS_RATE_PCT = 2.5` feed card sublines and the fee pill. Display only, but they will drift silently if the Java rules change; the backend should expose them.
- **User-locked exceptions:** the uppercase tracked labels "NET WORTH" (`.nw-eyebrow`), "SCRIPT" / "EVENT LOG" (`.demo-label`) and the bank-card type line (`.bank-card__type`) are in the user's locked design and stay. They are not a pattern for new surfaces; `.notice__new` follows them only by accident. Text below 13px on mini cards and badges is under the stated floor.
- Colour literals (`#16233A`, `#D9B76A`, hover tints, `#ECE8DF`, white) are repeated outside the custom properties; persona face colours and the comp colours have no tokens beyond the stylesheet.
- Chart colours come from the CSS custom properties at draw time (`catColor` reads `--cat-*-fg`), so the stylesheet stays the single source; the SVG ink uses the `INK` helpers.
