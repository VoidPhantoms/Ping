# ForgeHouse visual language → Ping native UI

Date: 3 December 2026

## Source reviewed

Public source repository: `VoidPhantoms/ForgeHouse-Gym` (main branch). The stylesheet defines a `#0A0A0A` black base, white/grey type, a configurable violet accent (`#7C4DFF`), translucent `glass` panels, pill buttons/segmented controls, radial accent lighting and a WebGL `#liquid` backdrop. The script creates a ray-marched metaball-like liquid background and supports interactive pointer effects. The app port uses only the visual ideas, not the gym-specific content.

## Adaptation decisions

- Keep Ping's own logo, messaging features and information architecture.
- Use black/white/grey plus the violet accent as the visual foundation.
- Add a mobile-friendly Compose Canvas liquid-ambient backdrop with only two slowly moving radial fields; do not embed the website's JavaScript/WebGL renderer.
- Add translucent rounded glass surfaces to headers, profile cards, list rows, navigation and chat chrome.
- Use pill-shaped auth mode controls, primary actions and bottom navigation.
- Tint outgoing messages violet and keep incoming messages neutral glass.
- Keep typing/live and destructive colours semantic.

## Non-goals

No gym labels, training classes, membership pricing, trainers, fitness images, gym logo, landing-page sections, cursor follower, heavy 3D model, or marketing copy were copied into Ping.

## Performance/accessibility boundary

The backdrop has no touch handlers and does not block input. It is a low-detail Canvas approximation, not a pixel-identical port of the WebGL effect. Device-level frame pacing, OLED brightness, TalkBack, font scaling and contrast still require testing on the actual target devices.
