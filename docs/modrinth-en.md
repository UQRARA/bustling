# Bustling · Fabric 1.20.1

[Illustrated guide](https://github.com/UQRARA/bustling/blob/main/docs/modrinth-en.md) · [Build notes](build.md)

This branch contains `0.3.0-beta.6`. The linked 0.2.0 release predates these sources.

Bustling adds decorative crowds to Minecraft. Use paths, polygonal areas, or redstone-controlled Diffusion Devices to place crowds in streets, stations, and plazas.

## Main features

- **Crowd layouts.** Draw open paths and closed loops, scatter crowds inside polygonal areas, or place a Diffusion Device with a configurable radius, population limit, and drop-off in density toward the edge.
- **Crowd appearance.** Choose plain white models or configure a weighted mix of entities and skins in the Object Editor. The included skin packs are **Medieval Townsfolk** and **Modern City Residents**. You can also add your own.
- **Reusable settings.** Use the Copy Tool to transfer shared settings between paths, areas, and Diffusion Devices. These include crowd density, step height, ground filters, and model selections with their weights.
- **Local crowd controls.** Set a population cap, standing share, active simulation distance, a separate crowd view radius, and CPU budget. Optional footsteps use the sound of the block underfoot. Time of day and weather can gradually change the target population. Population changes from weather and time happen out of view. Layout edits update the preview immediately.

## Getting started

1. Find the tools in the **Bustling** tab of the Creative inventory.
2. With the **Region Editor** in hand, hold Alt and scroll to switch modes. In Zone or Path mode, left-click to place points and right-click to finish.
3. Right-click a crowd with the **Object Editor** to configure its appearance. To edit a placed **Diffusion Device**, right-click the block with an empty hand.
4. With the **Copy Tool**, left-click a layout or device to copy its settings and right-click another to paste them.
5. Open **Map Planner** from **Client Settings** to edit layouts from above. Scroll to zoom, middle-drag to pan, or scroll over the sidebar to see more settings. Use the cutaway slider to work on lower levels.

## Compatibility

This build targets **Minecraft Java Edition 1.20.1** with **Fabric Loader 0.15.11 or later** and **Fabric API 0.92.2+1.20.1 or later for Minecraft 1.20.1**. In multiplayer, the server stores and synchronizes crowd layouts and Diffusion Device settings. Clients simulate crowds locally by default. Administrators can enable shared positions with `/bustling servercompute on`. Multiplayer editors need the same release on both client and server.

**Optional integration.** With a compatible version of **Yes Steve Model** installed, available YSM models can be selected from the skin pack picker in the Object Editor.

[Download 0.2.0 for Fabric 1.20.1](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-fabric-1.20.1-r4)


## Districts and sound

Use the District Tool to outline a district with three or more corners. Right-click to close it, then open its panel to set population limits or deploy a squad. Use Alt + scroll with a Sound Field Device to select a channel. Open the note icon in Client Settings to manage all devices on that channel.
