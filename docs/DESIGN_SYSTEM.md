# Ping visual system — After Hours

Ping uses the supplied 3D logo as the expressive brand asset. The interface around it is intentionally quieter: graphite, warm off-white, mineral periwinkle and a small amount of sea-glass teal. The logo is allowed to be colourful; the interface does not compete with it.

## Design principles

- **Conversation first.** Large decorative gradients, blurred neon glows and rainbow outlines are avoided in the main chat surfaces.
- **Warm neutral reading surface.** Text uses a slightly warm near-white, while secondary labels use a clear grey-green neutral.
- **One primary accent.** Muted periwinkle marks selected navigation, primary actions and focused controls.
- **A secondary accent with meaning.** Sea-glass teal is reserved for live/presence states and occasional secondary emphasis.
- **Coral is semantic.** It is reserved for destructive actions or warnings, not decorative colour.
- **Motion is functional.** Message entrance, send feedback and typing dots communicate an action or state; there are no continuous background animations.

## Tokens

| Token | Hex | Role |
|---|---|---|
| Background | `#0E1112` | Main canvas, system bars |
| Surface | `#171C1E` | Cards, message panels |
| Surface 2 | `#20282B` | Inputs, selected panels |
| Border | `#303A3D` | Separators and outlines |
| Primary | `#929BD2` | Main action and selection |
| Primary soft | `#BBC2E8` | High-emphasis selected text |
| Secondary | `#78AEB2` | Sea-glass accent |
| Live | `#83B7A5` | Presence/typing state |
| Destructive | `#D18E79` | Block/delete/error emphasis |
| Text | `#F0EEE8` | Primary copy |
| Muted | `#A4AAA6` | Secondary copy |
| Outgoing bubble | `#263B43` | Sent message surface |

## Component rules

- Keep body copy at readable contrast and size; do not use colour alone to convey message state.
- Primary buttons are solid, not multi-stop neon gradients.
- Use the supplied logo only for identity surfaces (launcher, sign-in and brand header); do not turn it into a repeating page background.
- Avoid adding a new accent colour unless it communicates a distinct state.
- Respect system font scaling and touch targets. Interactive targets should remain comfortably tappable on phones and tablets.

This is a restrained design direction, not a substitute for accessibility testing. Validate contrast, font scaling, talkback labels, landscape/tablet layout and colour-blind state distinction on real devices before a public release.
