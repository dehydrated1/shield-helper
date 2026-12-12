# Mod icon artwork

Created with the built-in image-generation tool (not the API/CLI fallback). Artwork is an original, matching pixel-art pair. The generated PNGs were packaged as transparent 128 × 128 PNGs with nearest-neighbor scaling; no gameplay behavior changed.

## Final assets

- Shield Helper: `src/main/resources/assets/shield-helper/icon.png`
- Stun Lite: `stun-lite/src/main/resources/assets/stun-lite/icon.png`

Each mod declares its icon in `fabric.mod.json`. `ModIconTest` checks the declared path, PNG signature, square dimensions, and successful decoding. The Lite test also limits icon size.

## Final generation prompts

### Shield Helper

Use case: stylized-concept. Asset type: a square PNG icon for the Minecraft Fabric mod Shield Helper, shown in a mod list at 32 to 64 pixels. Primary request: create one original clean pixel-art emblem: a sturdy wood-and-metal shield with a single small axe laid diagonally across it, and a very small cobweb accent to suggest shield-disable and web utility. Style: deliberately simple Minecraft-adjacent inventory pixel art with crisp square pixel edges, a strong dark outline, flat block shading, readable silhouette, very few small details. Composition: single centered emblem, occupies most of square, even 8 percent padding, no text or letters, no extra objects or scene, no watermark, no mockup. Background: genuinely transparent alpha, no checkerboard baked into the artwork. Output: compact square game icon, preferably 256 by 256 pixels, not a presentation sheet.

### Stun Lite

Use case: stylized-concept. Asset type: a square PNG icon for the Minecraft Fabric mod Stun Lite, shown in a mod list at 32 to 64 pixels. Primary request: create one original exceptionally simple pixel-art emblem: one compact axe with a small bold lightning-bolt accent, representing a fast shield stun and weapon swap. It is the lightweight companion to a wood-and-metal shield-and-axe utility mod: same Minecraft-adjacent inventory icon family, crisp square pixel edges, strong dark outline, flat block shading. Keep the silhouette simpler than a shield utility emblem; minimal details, no shield or webs in this icon. Composition: single centered emblem, occupies most of square, even 8 percent padding, no text or letters, no extra objects or scene, no watermark, no mockup. Background: genuinely transparent alpha, no checkerboard baked into the artwork. Output: compact square game icon, preferably 256 by 256 pixels, not a presentation sheet.

## Asset packaging

`scripts/package-mod-icons.ps1` prepares both compact PNGs from the original generated images. It refuses to overwrite existing artwork. Original generation files remain in Codex's generated-images directory; the installed jars only need the checked-in, compact assets above.

