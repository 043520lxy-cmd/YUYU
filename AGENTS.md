# Service Hub (`ServiceScreen`) Architecture & Rules

## 1. Page Structure
- Root container MUST be a single `LazyVerticalStaggeredGrid(columns = StaggeredGridCells.Fixed(2))` to avoid nested scrolling.
- Section 1 (`FullLine`): Page title ("校园服务") + fixed 2×4 quick-access grid (`ServiceQuickGrid`).
  - **Borderless flat layout (no outer card container)**: `ServiceQuickGrid` MUST render directly on `appBackground()` with NO outer white card, NO background fill, NO shadow, and NO extra horizontal padding so its left/right edges stay aligned with the 2-column staggered cards below.
  - Slots 1–7 display the first 7 items from the user's persisted `serviceOrder`.
  - Slot 8 (bottom-right) is ALWAYS the "全部" button (`Icons.Rounded.GridView`, neutral gray container with clear contrast on both `#F7F7F9` light and `#08080B` dark canvases) which opens `AllServicesSheet`.
  - Labels for available services (and "全部") MUST use `InkDark` (never muted/grayed out).
- Section 2 (2-column staggered): Interactive service widget cards (`ServiceWidgetCard`) for pinned/frequent services (e.g., Drinking, Shower, Electricity).

## 2. Icons & Tiles
- Standard UI icons: `Icons.Outlined.*`.
- Service entry icons: `Icons.Rounded.*` ONLY.
- **Third-Party App Brand Logos (Scoped Exception)**:
  - Inside `ui/parcel/` for real third-party native apps (Taobao, Tmall, JD, Pinduoduo, Cainiao, etc.), use official brand assets (`res/drawable/ic_parcel_brand_*`) via `ParcelBrandIcon`, rendered in original colors without tint and clipped with `kyant.shapes` continuous rounded corners.
  - Inside `ui/welcome/` for the onboarding showcase gallery ONLY, official third-party campus/e-commerce app icons (`ic_welcome_app_*` and `ic_parcel_brand_*`) may also be rendered in original colors without tint and clipped with `kyant.shapes` continuous rounded corners.
  - All other icons in `ui/parcel/` (stations, lockers, Xiaomi Express, Kuaidi100, settings rows) and all other modules MUST continue using Material Icons (`Icons.Outlined.*` / `Icons.Rounded.*`).
- All quick-grid items MUST use `ServiceIconTile(icon, tone, label, onClick)`:
  - `56.dp` continuous rounded square (`kyant.shapes`, radius `16.dp`), `tone.container` fill, NO border/shadow/gradient.
  - Centered `28.dp` `Icons.Rounded.*` tinted with `tone.glyph`.
  - Label `8.dp` below, `13.sp`, `InkDark`, centered, 2–5 Chinese chars.
- Color tokens: Use fixed `ServiceTone` enum (`Blue`, `Coral`, `Green`, `Amber`, `Purple`, `Indigo`) with Light/Dark pairs. Never hardcode ad-hoc hex colors in screens.

## 3. All-Services Sheet & Drag Reorder
- Clicking "全部" opens a `ModalBottomSheet` displaying all registered `ServiceEntry` items in a 4-column grid.
- Supports drag-and-drop reordering; persist ordered IDs to `SettingsStore` (DataStore).
- On load, reconcile persisted IDs with the current registry (drop removed IDs, append newly added IDs).

## 4. Staggered Service Widget Cards
- All cards use `ServiceWidgetCardFrame(tone, title, footerIcon, footerLabel, onClick)` with `20.dp` continuous rounded corners and soft `tone.container` background.
- Natural staggered heights come from content density (compact status cards vs. tall action/preview cards), NOT arbitrary blank spacers.
- Clicking a card navigates to that service's full screen (or triggers its quick action).

## 5. Adding a New Service
- Register a `ServiceEntry` in the central registry with an `Icons.Rounded.*` icon and `ServiceTone`.
- Optionally provide a composable widget card if it has live status/quick actions.
- NEVER modify the 2×4 grid layout, tile sizing, or card frame styling when adding a service.