# Bustling

Bustling adds pedestrian traffic to Minecraft. Draw a route along a station platform, fill a market square with shoppers or guide a crowd through an entrance. By default, each client simulates and renders the walkers without spawning a Minecraft entity for every pedestrian.

[NeoForge 1.21.1](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-beta.3) · [Forge 1.20.1](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-forge-1.20.1-r2) · [Fabric 1.20.1](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-fabric-1.20.1-Fixed)

## Build your first route

1. Install the JAR for your Minecraft version and loader. Open the **Bustling** tab in the Creative inventory.
2. Hold the **Region Editor** and use **Alt + scroll** to select Path mode. Left-click at least two points along a street, then right-click to finish. Use Area mode to outline a plaza.
3. Right-click the layout with the **Object Editor**. Mix models and skin packs by weight, or group walkers into formations.
4. Use the **Point Tool** to draw people toward a stall, keep them away from a work site or guide them through a gate. Open **Map Planner** from **Client Settings** to move nodes from above.

## Customize the scene

- **Diffusion Devices** spread pedestrians around a block. Right-click with an empty hand to adjust the radius, density falloff and redstone controls.
- **Copy Tool** transfers shared settings between layouts. Left-click to copy, right-click to paste and use Alt + right-click to select which properties to transfer.
- **Appearance** includes four built-in packs covering medieval townsfolk, children, soldiers and modern residents. You can import [custom skins and layered outfits](https://github.com/UQRARA/bustling/tree/main/examples) or select compatible Yes Steve Model characters when available.
- **Client Settings** control simulation distance, visible distance, performance presets, shadows and footsteps. Weather and time of day can vary the population.

## Multiplayer

The server shares layouts. With local simulation, walkers can be in different places on different screens. For shared positions, see the [NeoForge 1.21.1 multiplayer beta](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-beta.3). Back up your world and install the same 0.2.0 JAR on the server and participating clients. An administrator can enable shared positions with `/bustling servercompute on`. Ragdolls are optional and require synchronization in multiplayer.

This guide covers Minecraft Java Edition 1.21.1 with NeoForge 21.1.x. Check each 1.20.1 release for its own feature set. The Fabric port follows the Beta 27 feature set.
