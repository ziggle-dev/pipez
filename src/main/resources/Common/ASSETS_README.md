# Pipes Plugin - Required Assets

This document lists all the texture and model assets required for the Pipes Plugin.

## Textures Required

### Block Textures
Location: `Common/Textures/Pipes/`

| Filename | Description | Suggested Size |
|----------|-------------|----------------|
| `Basic_Pipe.png` | Gray stone-like pipe texture | 32x32 or 64x64 |
| `Copper_Pipe.png` | Copper/orange metallic pipe texture | 32x32 or 64x64 |
| `Gold_Pipe.png` | Gold/yellow metallic pipe texture | 32x32 or 64x64 |
| `Diamond_Pipe.png` | Blue/cyan crystalline pipe texture | 32x32 or 64x64 |

### Item Icons
Location: `Common/Textures/Items/`

| Filename | Description | Suggested Size |
|----------|-------------|----------------|
| `Basic_Pipe.png` | Inventory icon for basic pipe | 32x32 |
| `Copper_Pipe.png` | Inventory icon for copper pipe | 32x32 |
| `Gold_Pipe.png` | Inventory icon for gold pipe | 32x32 |
| `Diamond_Pipe.png` | Inventory icon for diamond pipe | 32x32 |

## Models Required

Location: `Common/Models/Pipes/`

The pipe models should be 3D models representing a pipe segment that can connect
to adjacent blocks. The exact model format used by Hytale needs to be verified,
but likely options include:

- `.vox` - Voxel format (MagicaVoxel compatible)
- `.glb` / `.gltf` - GL Transmission Format
- Hytale's proprietary format

### Model Files Needed

| Filename | Description |
|----------|-------------|
| `Basic_Pipe.*` | Stone/gray pipe segment model |
| `Copper_Pipe.*` | Copper pipe segment model |
| `Gold_Pipe.*` | Gold pipe segment model |
| `Diamond_Pipe.*` | Diamond pipe segment model |

### Model Design Notes

- Each pipe model should be a cylindrical or rectangular tube shape
- Consider having connection points on all 6 faces for pipe-to-pipe connections
- Models can be created using:
  - **MagicaVoxel** - Free voxel editor (recommended for Hytale's art style)
  - **Blockbench** - Free 3D model editor popular for voxel games
  - **Blender** - Export to glTF/GLB format

## Asset Editor

Hytale includes an **in-game Asset Editor** that can be used to create and edit
models and textures in real-time. This is the recommended way to create assets
that match Hytale's visual style.

To use the Asset Editor:
1. Start the Hytale server with the plugin loaded
2. Access the Asset Editor in-game
3. Create/import your models and textures
4. Assets will be saved to the appropriate locations

## Testing Without Assets

The plugin will still function without custom assets - it will just use
placeholder/missing textures. You can test the item transfer logic before
adding visual assets.
