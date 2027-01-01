# LogiFlow Design System

This document defines the shared visual identity and
UI conventions of the LogiFlow platform.

All Flutter, Next.js and Keycloak interfaces must
follow these design decisions.

## 1. Design Principles

- Maintain a consistent visual identity across platforms.
- Use a clean, professional and minimal design.
- Follow Material 3-inspired UI conventions.
- Prioritize accessibility, clarity and usability.
- Use reusable components instead of duplicating UI code.
- Use English as the initial interface language.
- Support responsive layouts across screen sizes.
- Maintain visual parity between equivalent components
  in Flutter and Next.js.

## 2. Typography

Inter, available through Google Fonts, is the official
LogiFlow typeface.

Host font assets locally to avoid external runtime
font dependencies.

### Font Weights

| Weight | Usage |
|---|---|
| 400 | Body text |
| 500 | Navigation and labels |
| 600 | Headings and buttons |
| 700 | Strong emphasis |

### Typography Scale

| Element | Size | Weight |
|---|---:|---:|
| Page heading | 28 | 600 |
| Section heading | 22 | 600 |
| Body text | 16 | 400 |
| Secondary text | 14 | 400 |
| Button text | 14 | 600 |
| Navigation label | 12 | 500 |

Sizes are expressed in CSS pixels for Next.js
and logical pixels for Flutter.

## 3. Color Palette

| Token | Color | Usage |
|---|---|---|
| Primary | #173B67 | Brand and primary actions |
| Primary Hover | #102B4D | Interactive states |
| Primary Container | #DCE8F8 | Selected elements |
| Primary Soft | #A9C6EA | Scheduled delivery, in the admin |
| Primary Light | #3F74B5 | Delivery being picked up, in the admin |
| Primary Medium | #28568F | Delivery in transit, in the admin |
| Background | #F6F8FC | Application background |
| Surface | #FFFFFF | Cards and navigation |
| Foreground | #1E293B | Primary text |
| Muted | #64748B | Secondary text |
| Border | #CBD5E1 | Borders and dividers |
| Success | #15803D | Successful operations |
| Error | #B91C1C | Errors and destructive actions |
| Warning | #B45309 | Warnings |
| Accent | #6D28D9 | Accounts not yet activated |

Light mode is the initial supported appearance.

Colors must be accessed through centralized design
tokens rather than repeated hardcoded values.

Equivalent components must use the same color tokens
across platforms.

## 4. Spacing

Use a spacing scale based on multiples of four:

`4, 8, 12, 16, 20, 24, 32, 40, 48, 64`

| Element | Value |
|---|---:|
| Page padding | 24 |
| Card padding | 24 |
| Component spacing | 8–16 |
| Section spacing | 24–32 |
| Input minimum height | 48 |
| Button minimum height | 52 |
| Application header height | 64 |
| Navigation bar minimum height | 80 |

## 5. Shapes

| Component | Border radius |
|---|---:|
| Button | 12 |
| Input | 12 |
| Workspace card | 12 |
| Authentication card | 20 |
| Navigation indicator | Fully rounded |

Use subtle borders and avoid unnecessary shadows
or decorative visual effects.

## 6. Icons

Lucide is the official icon library of LogiFlow.

### Libraries

| Platform | Library |
|---|---|
| Next.js | lucide-react |
| Flutter | lucide_icons_flutter |
| Keycloak | Lucide SVG files hosted in the theme |

### Conventions

- Use consistent outlined icons across platforms.
- Use a reference stroke width of 2.
- Preserve consistent icon shapes, sizes and colors.
- Use color and background indicators for selected
  navigation destinations.
- Avoid mixing different icon libraries.
- Provide accessible labels for icon-only actions.
- Use decorative icons without redundant accessibility
  announcements.

### Icon Sizes

| Usage | Size |
|---|---:|
| Small icon | 16 |
| Secondary icon | 20 |
| Standard icon | 24 |
| Brand icon | 28 |
| Workspace card icon | 40 |
| Empty state icon | 64 |

### Common Icon Mapping

| Purpose | Lucide icon |
|---|---|
| LogiFlow brand | Truck |
| Home | House |
| Deliveries | Package |
| Driver | Truck |
| Account | UserRound |
| Security | ShieldCheck |
| Sign out | LogOut |
| Refresh | RefreshCw |
| Settings | Settings |
| Location | MapPin |
| Loading | LoaderCircle |
| Error | CircleAlert |
| Success | CircleCheck |

### Resources

- https://lucide.dev/icons/
- https://lucide.dev/guide/react
- https://pub.dev/packages/lucide_icons_flutter

## 7. Shared Components

Maintain consistent visual and behavioral conventions
for the following components:

- Application header.
- Workspace shell.
- Navigation bar.
- Primary and outlined buttons.
- Surface cards.
- Form inputs.
- Loading indicators.
- Empty states.
- Error states.

Workspace content uses a maximum width of 720.
Pages with a data table use the full available width,
with a horizontal padding of 64 on large screens. Tables
never scroll horizontally: on small screens, each row
becomes a block of labelled values.
Application authentication content uses a maximum
width of 400.

Navigation may adapt to screen size while preserving
the shared visual identity.

## 8. Navigation

The initial workspace layout consists of:

- A common application header.
- A centered main content area.
- A bottom navigation bar.

Use outlined Lucide icons for both active and
inactive navigation destinations.

Selected destinations use the Primary Container
background and Primary foreground color.

Inactive destinations use the Muted foreground color.

Navigation labels and indicators must remain consistent
across platforms.

## 9. Authentication Interfaces

Authentication interfaces must share the same
typography, colors, components and visual identity.

Credential entry remains delegated to Keycloak.

Never implement custom password collection inside
Flutter or Next.js.

## 10. Accessibility

- Maintain sufficient text contrast.
- Provide visible keyboard focus indicators.
- Support keyboard navigation.
- Do not communicate status through color alone.
- Respect reduced-motion preferences.
- Provide readable loading, empty and error states.
- Use semantic elements and accessible labels.

## 11. Implementation References

| Component | Source |
|---|---|
| Next.js design tokens | admin/src/app/globals.css |
| Next.js typography | admin/src/app/layout.tsx |
| Next.js layout | admin/src/components/layout/ |
| Next.js UI components | admin/src/components/ui/ |
| Flutter theme | mobile/lib/core/theme/app_theme.dart |
| Flutter layout | mobile/lib/core/widgets/workspace_shell.dart |
| Keycloak theme | infra/keycloak/themes/logiflow/ |

## 12. Implementation Status

The Next.js workspace implements the shared design
tokens, Inter typography and Lucide icons.

Flutter uses the Inter typeface and Lucide icons with
a Material 3 theme derived from the LogiFlow primary
color.

Flutter must subsequently be aligned with this
design system:

- Explicit shared color tokens.
- Shared component styles.
- Typography scale and spacing conventions.

The Keycloak login page implements the core LogiFlow
palette, the Inter typeface and Lucide icons. Its
remaining component styles must be aligned with this
document. Screens that are not enabled, such as OTP or
WebAuthn, still use the default Keycloak icons.

Fonts and icons are hosted by each application, without
external requests at runtime.

Visual parity across all platforms must be validated
after these changes.

## 13. Design Governance

This document is the reference for shared design
decisions.

Any significant change to typography, colors,
icons, spacing or component conventions must
be coordinated between contributors and documented
here.

New features must reuse the existing design system
before introducing new components or styles.
