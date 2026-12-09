# RCX palette (v3 "Cool Slate + Azure")

Target audience: mainly 20-40 year olds, viewed from about 3 m on a TV in a dim living room. The Fire TV, Android TV and Google TV builds share one palette.

## Research summary

| Finding | Source | Consequence |
|---|---|---|
| Netflix and Spotify use dark charcoal surfaces with one brand colour. Colour otherwise comes from artwork. Spotify stacks three charcoal levels (#121212, #181818, #1f1f1f). | [Spotify design tokens](https://www.shadcn.io/design/spotify), [Netflix visual language](https://github.com/The-Gabri/design-skills/blob/main/skills/netflix/SKILL.md) | Three neutral surfaces (bg, s1, s2) and a single accent. |
| Streaming brands have been moving toward blue (Disney+, Prime Video, Apple TV+ chrome, HBO Max and others). Red, neon green, purple and orange were the older norm. | [Marketing Brew](https://www.marketingbrew.com/stories/2023/04/21/no-you-re-not-imagining-it-streaming-services-new-favorite-color-is-blue) | A blue accent matches what this age group already sees on the other apps on their TV. |
| Avoid pure black as a base surface. Pure black with pure white text causes halation and eye strain. Use dark grey with off-white text. | [Dark mode colour guide](https://github.com/Intense-Visions/harness-engineering/blob/main/agents/skills/codex/design-dark-mode-color/SKILL.md), [Neverent](https://www.neverent.com/blog/dark-mode-design-best-practices/) | bg is #0F1115 and text is #EEF0F4. Pure #FFF stays only for the focus fill. |
| Dark themes should avoid heavily saturated colours. They vibrate against dark surfaces and miss 4.5:1. | [Android design guidance](https://developer.android.com/design/ui/wear/guides/m2-5/styles/color) | The accent is lightened and slightly desaturated (HSL S about 100 %, L 68 %, so it reads as a soft azure and not electric blue). |
| TV layouts need a 5 % overscan-safe margin (48 dp x 27 dp on 960x540). | [Android TV layouts](https://developer.android.com/training/tv/playback/compose/layouts) | Layout concern. Edge colours (background, scrims) must be the same colour as the window so cropped edges never show a seam. themes.xml uses the same bg. |
| Android TV follows the Material colour system and treats colour as a mood and decision driver. | [Android TV colour system](https://developer.android.com/design/ui/tv/guides/styles/color-system), [Color on TV](https://developer.android.com/design/ui/tv/guides/foundations/color-on-tv) | tvScheme maps tokens to the Material roles. |
| WCAG AA: 4.5:1 for normal text, 3:1 for large text and UI components. | [WebAIM](https://webaim.org/articles/contrast/), [WCAG summary](https://www.webability.io/blog/color-contrast-for-accessibility) | Every text token is at least 4.5:1 on bg, s1 and s2. We use that for TV even though it is a distance viewing case. |

Content was rephrased for compliance with licensing restrictions.

Design rules taken from this:
- Base: a slightly cool dark grey (hue about 220 deg, saturation under 20 %). It is not navy (the earlier navy+yellow palette was rejected) and not pure black, so OLED panels do not smear and LCD panels do not bloom.
- Surfaces are separated by lightness steps, with no blur or translucency (no glassmorphism). `line` is used for hairlines.
- All colours are sRGB, which is the Rec.709 gamut used by TV UI output. No wide-gamut or extreme saturated values.
- Colour-blind safety: the accent is blue. Blue vs. the red LIVE badge and the green success colour stays distinguishable for protan, deutan and tritan viewers because they differ in lightness as well as hue (accent L 6.4:1 on bg, live 5.5:1, success 9.9:1) and the red LIVE badge always carries the text "LIVE". A red/coral accent was rejected because it would collide with LIVE and `error`. A green or teal default would collide with `success`.
- Focus: a solid near-white fill (inv) with dark text stays the primary focus treatment. The accent marks selection, progress and primary actions, so the two never share a meaning.

## Dark theme tokens (`RcxDark`)

| Token | Hex | Role |
|---|---|---|
| bg | `#0F1115` | window and screen background |
| s1 | `#161A21` | elevated surface (panels, rails) |
| s2 | `#1F242D` | second elevation, chips, inputs |
| line | `#2B313C` | hairlines, dividers |
| tx | `#EEF0F4` | primary text |
| t2 | `#A9B0BD` | secondary text |
| t3 | `#8A92A1` | tertiary text and hints |
| inv | `#EEF0F4` | focused button fill |
| invTx | `#0F1115` | text on inv |
| acc | `#5B93FF` | accent (default key `blue`) |
| accTx | `#0B0D12` | text on accent fill |
| plate | `#1C2028` | channel logo plate |
| error | `#F2726B` | errors |
| live | `#FF453A` | LIVE badge |
| success | `#32D74B` | online and success |
| focusHighlight | white at 14 % | specular overlay on a focused card |

Legacy `Color.kt` names (`TvDarkBackground`, `TvPrimary`, `TvLiveRed` ...) now point at the same values. `TvPrimaryContainer` is `#1E3158` and `TvOnPrimaryContainer` is `#DCE8FF`.

## Contrast ratios (WCAG 2, computed)

| Pair | on bg | on s1 | on s2 |
|---|---|---|---|
| tx `#EEF0F4` | 16.56 | 15.29 | 13.65 |
| t2 `#A9B0BD` | 8.67 | 8.00 | 7.14 |
| t3 `#8A92A1` | 6.04 | 5.57 | 4.97 |
| acc `#5B93FF` (as text/icon) | 6.35 | n/a | 5.24 |
| live `#FF453A` | 5.55 | 5.12 | 4.57 |
| success `#32D74B` | 9.86 | 9.10 | 8.13 |
| error `#F2726B` | 6.65 | 6.14 | 5.48 |

| Other pair | Ratio |
|---|---|
| accTx `#0B0D12` on acc (button fill) | 6.54 |
| white on acc (rejected) | 2.97 |
| invTx on inv | 16.56 |
| white focus fill on bg | 18.90 |
| acc vs live (hue/lightness separation) | 1.15 (distinguished by hue and label, not by contrast) |
| line on bg (decorative only) | 1.45 |

Dark text on the accent fill is used because white on `#5B93FF` is only 2.97:1.

## Light theme (`RcxLight`, only if the user selects it)

| Token | Hex | Token | Hex |
|---|---|---|---|
| bg | `#F1F3F7` | acc | `#2563EB` |
| s1 | `#FFFFFF` | accTx | `#FFFFFF` |
| s2 | `#E4E8EE` | plate | `#1C2028` |
| line | `#D5DAE2` | error | `#C4332B` |
| tx | `#12151B` | live | `#D70015` |
| t2 | `#4A5260` | success | `#248A3D` |
| t3 | `#5C6472` | inv / invTx | `#12151B` / `#FFFFFF` |

tx 16.45 / t2 7.09 / acc 4.65 / white on acc 5.17, all on bg. The light-theme `success` is 3.96:1 on bg and is only used for icons and large text.

## User-selectable accents

| Key | Dark | Light | Dark on bg | Dark text on dark accent |
|---|---|---|---|---|
| blue (default) | `#5B93FF` | `#2563EB` | 6.35 | 6.54 |
| teal | `#36C5BD` | `#0F766E` | 8.89 | 9.14 |
| purple | `#A98BFF` | `#7C3AED` | 7.04 | 7.24 |
| green | `#4CC38A` | `#15803D` | 8.53 | 8.77 |
| amber | `#F2A93B` | `#E28E0B` | 9.46 | 9.73 |
| rose | `#FF7A8A` | `#E11D48` | 7.56 | 7.78 |

`DEFAULT_ACCENT_KEY = "blue"`. Stored keys (including the old default `amber`) still resolve. A user who never chose an accent now gets blue.

## Launcher icon and banner

The old icon was an amber mark, which no longer matched the app accent. `tools/make_icons.py` and `ic_launcher_{foreground,background}.xml` now use a blue mark gradient (`#7DA8FF` to `#3F78F0`) on the new base gradient (`#1B1F27` to `#0F1115`). PNGs were regenerated.
