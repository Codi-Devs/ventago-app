## Skill Invocation Policy

Apply `$disciplined-execution` on every task by default.

**Required on all tasks**:
- Start with plan-first execution for non-trivial work.
- Use verification gates before marking work complete.
- Keep task tracking in `tasks/todo.md` and corrections in `tasks/lessons.md`.
- Apply simplicity, root-cause, and minimal-impact principles from the skill.
- Load `[$frontend-design](/Users/oscar/.agents/skills/frontend-design/SKILL.md)` every time you modify any UI-related file.

## Reference Documentation

Before making changes, review the relevant documentation:

- **[Architecture](doc/architecture.md)** — Project structure, layers, data flow, navigation, DI, core services, and key dependencies.
- **[Code Conventions](doc/code-conventions.md)** — Naming, ViewModel/State/Event patterns, Service/Repository/Provider patterns, serialization, error handling, loading states, async, and DI usage.

---

# Keyboard dismiss (iOS numeric keyboards)

iOS number/decimal pads have no dismiss key. Tapping outside an input must close the keyboard on **every** screen.

- Host: `KeyboardDismissHost` in `App.kt` (covers the main graph).
- Text fields: `Modifier.keyboardDismissTarget()` (already on `DMOutlinedTextField` / `DMMoneyOutlinedTextField`).
- Sheets/dialogs: wrap content in `KeyboardDismissHost` because they live in a separate window; the app host does not receive those taps.
- Hide via `rememberHideSoftwareKeyboard()` (iOS `endEditing(true)`). Do not rely only on `LocalSoftwareKeyboardController.hide()`.

---

# UI Style Guide for Selectable Cards

Use this for a short list of choices, such as the business selector. Do not invent a second card style.

- `OutlinedCard`, 12 dp corners, `cardContainerColor()`, elevation 0.
- Unselected border: `outline` at 35% opacity.
- Selected: 1 dp border, check icon and a light fill, all in `colorScheme.secondary`.
- No elevation on these cards. An elevated `Card` plus a border draws a shadow around the whole edge and looks dirty on a bottom sheet.
- Detail and list cards keep their own elevation. See the sections below. Do not copy that elevation onto a selector card.

Reference: `features/auth/ui/BusinessChoiceCard.kt`.

---

# UI Style Guide for Transaction List Screens

Orders define the visual and interaction baseline for transactional lists such as quotes and expenses.

- Render every row with `TransactionListCard`: 16 dp horizontal margin, 16 dp corner radius, 0 dp elevation, 44 dp semantic-icon tile, primary identifier/content on the left, amount and compact status on the right. The row has no shadow: on iOS, Skia recomputes a 2 dp blur on every scroll frame. Quotes and expenses share this card. Detail cards stay at 2 dp.
- Use `ListAutocompleteSearchField` for the main entity search (customer, issuer, etc.). The user selects an autocomplete result before the list is filtered.
- Put the filter action in the top app bar and show the active-filter count. Secondary identifiers such as invoice or document numbers belong in the filter/search sheet, not in the primary entity search.
- Render the record date inside the card with `formatTransactionListDate`, whose display contract is `d MMM yyyy` in lowercase Spanish (for example, `7 sep 2026`). Do not group transactional lists by date unless the product requirement explicitly calls for grouping.
- Use a semantic icon when the domain has a known system category. Custom, mixed, missing, or unresolved categories must use the feature's neutral fallback icon.
- Preserve the primary search when the user clears the secondary filters.

**Reference files:**
- `design_system/molecules/list/TransactionListCard.kt`
- `design_system/molecules/list/ListAutocompleteSearchField.kt`
- `design_system/molecules/orders/OrderListItem.kt`
- `utils/DateUtils.kt`

---

# UI Style Guide for Invoice / Quote / Transaction Detail Screens

This document describes the standard UI patterns used to present invoices, quotes, and transaction details in the VentaGo KMP app.

## Layout Pattern — Card-Based Layout

All detail screens (Orders, Quotes, Expenses) use the same **card-based layout**.

Used by: `OrderDetailsScreen`, `QuoteDetailsScreen`, `ExpenseDetailsScreen`

**Structure:**
```
[Header Card - icon + title + status badge + info rows + divider + summary + total]
[Items Card - icon + title + item rows with dividers]
[Payment/Parties Card - icon + title + payment rows or party info]
[Additional Cards - invoicing, notes, CUFE, etc.]
[Action buttons below cards]
```

**Key Components:**
- **Card:** `Card(elevation = CardDefaults.cardElevation(2.dp), colors = CardDefaults.cardColors(containerColor = cardContainerColor()))`
- **Section headers inside cards:** `Icon(20.dp, MaterialTheme.colorScheme.primary)` + `Spacer(8.dp)` + `Text(bodyMediumBold())`
- **Header card title:** `Icon(22.dp, primary)` + `Spacer(8.dp)` + `Text(titleMediumBold())` + status badge on the right
- **Info rows (label-value):**
  ```kotlin
  @Composable
  private fun InfoRow(label: String, value: String, maxLines: Int = 1) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(label, style = labelSmall(color = onSurfaceVariant), modifier = Modifier.weight(0.4f))
          Text(value, style = bodyMedium(), textAlign = TextAlign.End, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.6f))
      }
  }
  ```
- **Sub-section dividers:** Standard `Divider()` within cards
- **Total row:** `bodyMediumBold()` label + `bodyMediumBold(color = primary)` value in a `Row(SpaceBetween)`
- **Item rows:** Item name (`bodyMedium`) + unit price (`labelSmall(onSurfaceVariant)`) on left, quantity badge (`bodyMediumBold`, e.g. "2x") on right, with `Divider` between items
- **Actions:** Full-width buttons (`ButtonM`, `OutlinedButtonM`, `TextButtonS`) placed below the cards
- **Outer column:** `.padding(16.dp)` + `Arrangement.spacedBy(16.dp)`

**Reference files:**
- `features/orders/ui/order_details/OrderDetailsScreen.kt`
- `features/quotes/ui/details/QuoteDetailsScreen.kt`
- `features/expenses/ui/details/ExpenseDetailsScreen.kt`

---

## Shared Conventions

### Typography (from `design_system/theme/Typography.kt`)
- `bodyMedium()` — standard body text
- `bodyMediumBold()` — emphasized body text, section titles in cards
- `bodySmall()` — secondary info (descriptions)
- `titleMediumBold()` — screen titles, prominent headers
- `labelSmall(color)` — metadata labels, hints, info row labels
- `latoFontFamily()` — used in specific custom text styles

### Formatting Utilities
- **Money:** `formatNumberToMoney(amount: String)` from `utils/StringFormatterUtils.kt`
- **Dates:** `DateFormat.getFormattedDate(input, inputFormat, outputFormat)` from `utils/DateUtils.kt`
- **Order dates:** `DateFormat.getOrdersFormattedDate(isoDate)` — formatted for order/quote context

### Color Tokens
- `cardContainerColor()` — card container background
- `MaterialTheme.colorScheme.primary` — accent color for totals, icons
- `MaterialTheme.colorScheme.onSurfaceVariant` — label text color in info rows
- Status colors: Green (`0xFF4CAF50`/`0xFF2E7D32`), Red (`0xFFF44336`/`0xFFD32F2F`), Amber (`0xFFFF9800`/`0xFFFFA000`)

### Status Badges
- **Pill-style (Orders):** `OrderStatusChip` / `SuggestionChip` with colored container/label
- **Pill-style (Quotes):** `Surface(shape = RoundedCornerShape(50))` with colored text
- **Card-style (Expenses):** `Text` with `.background(statusColor, RoundedCornerShape(4.dp)).padding(horizontal = 6-8.dp, vertical = 2-3.dp)`, white text

### Design System Components
- `ButtonM` — primary action button (full width)
- `OutlinedButtonM` — secondary action button (full width)
- `TextButtonS` — tertiary/link-style action
- `DMOutlinedTextField` — standard text input
- `shimmerBrush()` — loading skeleton animation
- `Card` + `CardDefaults` — section containers

---

## Engineering Guardrails (Expenses + Similar Flows)

- **Never build API JSON manually in ViewModels** (`buildJsonObject`, raw string payloads, etc.). Define `@Serializable` request models and pass typed request objects through `ViewModel -> Service -> Repository -> Provider`.
- **Every user-triggered API action must show `LoadingSheet` feedback** with `LoadingState.LOADING` while executing and `LoadingState.SUCCESS` or `LoadingState.ERROR` when it finishes.
- **API-backed screens must render shimmer/skeleton on first-load states** (list/detail/form fetch flows). Do not use spinner-only placeholders for initial content loading.
- **Repository endpoint calls must be wrapped in `try/catch` with logger tracking** (`ILoggerService`, `Log`, `LogLevel.ERROR`) and rethrow errors after logging context (businessId, resourceId, action).
- **Cross-screen state consistency is mandatory after mutations** (e.g., payments in detail screens impacting list screens). Publish updates from the service layer (shared flow/listener) and update cache so list/detail UIs stay in sync when navigating back without forcing full reloads.
- **All date inputs must use a calendar picker component** (e.g., `InstallmentDueDateFieldKmp`). Avoid manual free-text date entry fields in forms.
- **Never double-count summary metrics when composing cards/charts.** If API fields are hierarchical (e.g., `overdue` is already included in `pending/total`), do not sum parent + child. Treat parent as total and derive sub-buckets (`nonOverdue = total - overdue`) before rendering ratios or totals.
