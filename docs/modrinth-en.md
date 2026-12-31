# Bustling · NeoForge 1.21.1

[Illustrated guide](https://github.com/UQRARA/bustling/blob/main/docs/modrinth-en.md) · [Build notes](build.md)

This branch contains `0.3.0-beta.5`. The linked 0.2.0 release predates these sources.

Bustling adds pedestrian traffic to Minecraft. Draw a route along a station platform, fill a market square with shoppers or guide a crowd through an entrance. By default, each client simulates and renders the walkers without spawning a Minecraft entity for every pedestrian.

[Released NeoForge 0.2.0 build](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-beta.5)

## Build your first route

1. Install the JAR for your Minecraft version and loader. Open the **Bustling** tab in the Creative inventory.
2. Hold the **Region Editor** and use **Alt + scroll** to select Path mode. Left-click at least two points along a street, then right-click to finish. Use Zone mode to outline a plaza.
3. Right-click the layout with the **Object Editor**. Mix models and skin packs by weight, or group walkers into formations.
4. Use the **Point Tool** to draw people toward a stall, keep them away from a work site or guide them through a gate. Open **Map Planner** from **Client Settings** to move nodes from above.

## Customize the scene

- **Diffusion Devices** spread pedestrians around a block. Right-click with an empty hand to adjust the radius, density falloff and redstone controls.
- **Copy Tool** transfers shared settings between layouts. Left-click to copy, right-click to paste and use Alt + right-click to select which properties to transfer.
- **Appearance** includes four built-in packs covering medieval townsfolk, children, soldiers and modern residents. You can import [custom skins and layered outfits](https://github.com/UQRARA/bustling/tree/main/examples) or select compatible Yes Steve Model characters when available.
- **Client Settings** control simulation distance, visible distance, performance presets, shadows and footsteps. Weather and time of day can vary the population.

## Multiplayer

The server shares layouts. With local simulation, walkers can be in different places on different screens. Back up your world and install the same Bustling build on the server and participating clients. An administrator can enable shared positions with `/bustling servercompute on`. Ragdolls are optional and require synchronization in multiplayer.

## Districts and sound

Use the District Tool to outline a district with three or more corners. Right-click to close it, then open its panel to set population limits or deploy a squad. Use Alt + scroll with a Sound Field Device to select a channel. Open the note icon in Client Settings to manage all devices on that channel.
