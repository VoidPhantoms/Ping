# Ping visual system — Violet Liquid Glass

**Reference:** the user's ForgeHouse-Gym site (`https://voidphantoms.github.io/ForgeHouse-Gym/`). Ping borrows its visual language only. Gym branding, copy, imagery, navigation, business content and fitness-specific layouts are not part of Ping.

## Art direction

Ping uses a near-black canvas, crisp white and grey typography, a single violet accent, soft liquid light in the background and translucent glass-like surfaces. The overall treatment is intentionally quieter than the reference landing page so that conversations remain readable. The supplied Ping logo is preserved byte-for-byte.

## Tokens

| Token | Hex / value | Role |
|---|---|---|
| Background | `#0A0A0A` | Main canvas and system bars |
| Raised background | `#121214` | Dialog and raised surface base |
| Surface | `#E6121217` | Translucent glass panel fill |
| Surface 2 | `#F01A1A21` | Inputs and menus |
| Border | white at 14% | Glass edge and separators |
| Primary | `#7C4DFF` | Main action, active navigation and focus |
| Primary soft | `#B9A2FF` | Selected labels and secondary emphasis |
| Secondary | `#A78BFF` | Soft violet highlight |
| Live | `#83D4B2` | Online and typing state |
| Destructive | `#FF746E` | Delete, block and caution states |
| Text | `#FFFFFF` | Primary copy |
| Muted | white at 64% | Secondary copy |
| Outgoing bubble | `#251C3D` | Sent message base |

## Components ported to native Compose

- **Liquid ambience:** two slow, low-alpha radial fields over black. The web reference uses a WebGL ray-marched liquid/metaball canvas; Ping uses a small native Canvas approximation to avoid shipping the web shader, cursor tracking or a continuous high-cost effect onto phones.
- **Glass cards:** 26 dp rounded corners, translucent white/violet linear fill, 1 dp low-contrast border and a restrained elevation.
- **Pill controls:** rounded segmented auth mode, rounded primary actions and a floating pill bottom navigation.
- **Message treatment:** outgoing bubbles use a subtle violet tint and soft border; incoming bubbles use a transparent glass fill.
- **Motion:** message entry, typing dots and send feedback remain short and state-driven. The liquid background drifts slowly and does not affect touch input.

## Usage rules

- Do not use gym imagery, dumbbell motifs, ForgeHouse wording or gym section layouts in Ping.
- Keep the supplied Ping logo unchanged and use it only as the identity asset.
- Preserve readability: bubbles and input surfaces remain more opaque than the background; do not place animated light over text.
- Avoid turning every screen into a gradient. Violet is the only decorative accent; green and coral remain semantic state colours.
- Keep tappable areas comfortably sized and respect system font scaling.
- Recheck contrast, animation performance, landscape/tablet layout, TalkBack labels and font scaling on real devices before release.

This is a native visual adaptation, not a copy of the ForgeHouse website's HTML, CSS, JavaScript or gym-specific content. The liquid shader is approximated with Compose Canvas rather than embedded WebGL.
