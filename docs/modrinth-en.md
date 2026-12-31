# Bustling for Minecraft Java Edition

[中文手册](../README.md) · [Downloads](https://github.com/UQRARA/bustling/releases) · [Report an issue](https://github.com/UQRARA/bustling/issues/new/choose)

Draw a street, set the number of pedestrians, and give them somewhere to stop. Use the same tools to fill a station platform, send a patrol around a square, or make a market sound different after dark.

![Pedestrians in different outfits walking between colourful market stalls](images/market.png)

## Choose a build

This guide describes the **0.3.0 beta branches**. Screenshots show NeoForge 1.21.1 beta.5 with the Chinese interface. GitHub Releases currently offers **0.2.0** builds, which have an earlier feature set.

| Minecraft | Requirements | Source | Released build |
| --- | --- | --- | --- |
| 1.21.1 | Java 21, NeoForge 21.1.x | [main](https://github.com/UQRARA/bustling/tree/main) and [beta](https://github.com/UQRARA/bustling/tree/beta) · beta.5 | [NeoForge](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-beta.5) |
| 1.20.1 | Java 17, Forge 47.3.0 to 47.x | [forge-1.20.1](https://github.com/UQRARA/bustling/tree/forge-1.20.1) · beta.6 | [Forge](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-forge-1.20.1-r5) |
| 1.20.1 | Java 17, Fabric Loader 0.15.11+, Fabric API 0.92.2+ | [fabric-1.20.1](https://github.com/UQRARA/bustling/tree/fabric-1.20.1) · beta.6 | [Fabric](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-fabric-1.20.1-r4) |

Back up your world before upgrading. Put one matching Bustling JAR in the active instance’s `mods/` directory. On Fabric, install Fabric API as well. In Creative mode, look for **Bustling** and hold **Shift** over a tool to see its controls.

## Build a market street

1. Hold the **Region Editor** and use **Alt + scroll** to select **Path**. Left-click the centre of the street twice, about 16 blocks apart. Right-click to finish.
2. Aim at the finished path and right-click again. Set the width to **6** and density to **20**. The planned population for this stretch is 20. Widening the road gives people more space without increasing that count.
3. Switch to the **Point Tool** and choose **Interest**. Left-click in front of a stall to set the centre, then left-click again to set the radius. Right-click the point and try a radius of 3 blocks, a weight of 65 and a 5-second stay.
4. Right-click the path with the **Object Editor**. Open **Entities → Entity models → Skin Packs** and add a built-in pack. You can also [install the Canal Market sample](../examples/README.md#english).
5. Put the tool away and watch from the side. If walkers stand still, check **Client Settings → Core & Range → Active simulation** and move closer. Some walkers wait until they are out of view before appearing.

| [Draw the path](start.md) | [Mix appearances](objects.md) |
| --- | --- |
| [![Highlighted walking area in the market](images/route.png)](start.md) | [![Two built-in skin packs with adjustable weights](images/objects.png)](objects.md) |

## Extend the scene

- **Map Planner** — Left-click with Client Settings. Scroll to zoom, drag with the middle mouse button to pan, and use the cutaway slider to work below a roof. To close a zone in the planner, click its starting point.
- **District Tool** — Left-click at least three corners and right-click to finish. Right-click inside the district to manage its population, entry notices and squads. Drag a squad to the map to deploy it. Hold Shift while dropping it on a path or zone to assign it there.
- **Sound Field Device** — Use Alt + scroll to choose channel A through H. Place several devices on the same channel, then open the musical note in Client Settings to apply a preset. Each listener needs local copies of custom OGG or WAV files under `config/bustling/sounds/`.
- **Appearance and animation** — Built-in skins work on their own. For blinking, use a player model pack that includes eye animations and install its required mods, such as EMF and ETF. Check nearby pedestrians first. Distant crowds use a simpler renderer.

## Multiplayer

Use the same build on the server and participating clients. Layouts are shared by default when both sides have the mod. Each client normally simulates movement locally, so positions may differ. An administrator can use `/bustling servercompute on` to synchronize positions, `/bustling servercompute status` to check load and `/bustling servercompute off` to return to local simulation. Multiplayer ragdolls require synchronization.

The [illustrated walkthrough](start.md), [server guide](server.md) and [build notes](build.md) are in Chinese. The current NeoForge build script requires a separate, exact fix2 base JAR.
