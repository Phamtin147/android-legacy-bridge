# Android Legacy Bridge — Design System (`DESIGN.md`)

## Visual Direction (Operate Mode — Dark Technical Workbench)
- **Aesthetic**: Restrained OLED hardware diagnostic workbench. Flat tonal surfaces separated by `1dp` hairline borders (`outlineVariant`), zero neon glows, zero purple/cyan gaming clichés, zero nested card stacks, zero emojis.
- **Colour Discipline**: Colour is reserved strictly for diagnostic status, live telemetry, and primary CTA (~3–5% of viewport pixels).

## Color Tokens

### Dark Scheme (Default First-Class Theme)
| Role | Hex | Usage |
| :--- | :--- | :--- |
| `background` | `#0B0F17` | Main viewport ground |
| `surface` | `#0B0F17` | Top bar, navigation chrome |
| `surfaceContainerLow` | `#101622` | Telemetry strip, navigation container |
| `surfaceContainer` | `#131A26` | Primary cards, patch module list rows |
| `surfaceContainerHigh` | `#1A2333` | Elevated panels, log viewer, active chips |
| `outlineVariant` | `#243044` | 1dp hairline borders & rules |
| `onSurface` | `#F1F5F9` | Primary text (> 14:1 contrast) |
| `onSurfaceVariant` | `#94A3B8` | Secondary metadata (> 6.5:1 contrast) |
| `primary` (Signal Emerald) | `#22C55E` | Primary CTA, Pass status (`onPrimary = #052E16`, > 8:1 contrast) |
| `tertiary` (Diagnostic Cyan) | `#38BDF8` | Live telemetry readouts (API, ELF `0x4000`, package ID) |
| `warning` (Caution Amber) | `#F59E0B` | Shizuku bypass / runtime tuning needed (`onWarning = #1C1404`) |
| `error` (Critical Crimson) | `#EF4444` | 32-bit hardware wall / fatal crash (`onError = #FFFFFF`) |

### Light Scheme (Full Parity)
| Role | Hex | Usage |
| :--- | :--- | :--- |
| `background` | `#F4F6F9` | Clean daylight instrument ground |
| `surfaceContainer` | `#FFFFFF` | Flat cards with `1dp` `#CBD5E1` border |
| `surfaceContainerHigh` | `#E8EEF5` | Telemetry & code panels |
| `onSurface` | `#0F172A` | Primary ink (> 15:1 contrast) |
| `onSurfaceVariant` | `#475569` | Secondary ink (> 6.4:1 contrast) |
| `primary` | `#15803D` | Accessible daylight emerald (`onPrimary = #FFFFFF`, > 5.0:1) |
| `tertiary` | `#0369A1` | Accessible telemetry blue (> 5.6:1) |
| `warning` | `#B45309` | Accessible daylight amber |
| `error` | `#DC2626` | Accessible daylight crimson |

## Typography
- Standard Android Material 3 type scale (`sp` units only, honors Dynamic Font Scaling up to `1.3x`+).
- Clean geometric sans (`FontFamily.SansSerif`) for UI chrome, headings, and labels; `FontFamily.Monospace` strictly for code/data/measurements (SDK levels, ABI tokens, ELF hex alignments `0x4000`, package IDs, and Logcat traces).

## Iconography (100% Standardized)
- **Single icon system**: Official **Lucide Icons** (`com.composables:icons-lucide-cmp:2.2.1`) with consistent stroke weight.
- **Zero emojis**, zero ad-hoc hallucinated SVGs.
- Decorative icons beside visible text carry `contentDescription = null`; standalone interactive icons carry descriptive localized `contentDescription` and `>= 48x48dp` touch targets.

## Adaptive Navigation & Insets
- `enableEdgeToEdge()` enabled globally with full status bar, navigation bar, cutout, and IME inset handling.
- Compact width (`< 600dp`): Material 3 `NavigationBar` (4 destinations: Chẩn đoán, Vá APK, Tinh chỉnh, Bác sĩ).
- Medium/Expanded width (`>= 600dp`, tablets/landscape): Material 3 `NavigationRail` on the start edge.
