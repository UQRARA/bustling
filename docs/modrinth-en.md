Bustling adds editable decorative crowds to Minecraft. Draw paths through a station, scatter people across a plaza, or place a redstone-controlled Diffusion Device. Clients simulate and render the crowds. In multiplayer, the server stores and shares the layouts.

## What you can build

- **Paths and areas.** Draw open paths, loops, and polygonal areas across different elevations. Adjust density, walking speed, path width, and ground filters. Connect branches to an existing path for alternate routes. Branches inherit the main path's settings and use half its density. Crowds can use the path shoulders briefly when yielding.
- **Crowd appearance and groups.** Use white figures, entity models, or skin packs. The included packs are **Medieval Townsfolk** and **Modern City Residents**. Add multiple entries with separate weights, organize them into roaming groups or formations, and give them optional equipment.
- **Information points and seating.** Interest points draw nearby people in for a configurable stay. Aversion points steer them away, and guide points direct them through. You can also assign blocks as seats in Client Settings.
- **Map Planner.** Draw and edit from above, use the cutaway slider to work below the surface, and filter the displayed layers. Select a node to move it or change its corner radius. You can also connect endpoints, box-select multiple items, or copy settings between layouts.
- **Local performance controls.** Set crowd visibility from 64 to 512 blocks separately from the vanilla render distance. Active simulation is centered on the player through 64 blocks. From 65 to 96 blocks it uses forward camera depth and excludes off-screen crowds. Performance, Balanced, and Quality presets can be toggled off to restore custom settings.

## Getting started

1. Put the matching JAR in your `mods` folder. Find the tools under **Bustling** in the Creative inventory.
2. Hold **Alt** and scroll with the **Region Editor** to switch modes. In Path mode, left-click to place at least two nodes and right-click to finish. Click the first node again to close a loop with three or more nodes. In Area mode, left-click points around the boundary and right-click to close it.
3. Right-click the finished layout with the **Object Editor** to change its models or ground filters. Choose **Entity models** and open **Skin Packs** to preview or add a pack. You can select objects in the list and right-click to group them.
4. Use the **Point Tool** to add local behavior. **Alt** + scroll changes the point mode. Left-click to place a point and right-click it to edit. To configure a **Diffusion Device**, place it and right-click it with an empty hand.
5. Left-click a layout with the **Copy Tool** to copy settings and right-click another to apply them. **Alt** + right-click opens the field checklist. A paste applies the selected settings the target supports.
6. Right-click with **Client Settings** in hand and click the map icon to open **Map Planner**. Scroll to zoom and middle-drag to pan. In Select mode, use **Delete** to remove a selection and **Ctrl+Z** or **Ctrl+Y** to undo or redo. Tap **Ctrl** on a selected interior path node to start a branch.

## Multiplayer and custom content

Use the same release on both sides when sharing layouts in multiplayer. A client with Bustling can keep local layouts on a server without the mod. Players without Bustling can join a modded server and will see Diffusion Devices as vanilla spawners.

Place custom PNG skin packs in `config/bustling/skin-packs/`. Servers use the same folder and send installed packs to modded clients. With a compatible **Yes Steve Model** installation, select YSM models from the top of the skin pack list. Structure blocks can export layouts alongside the structure template, and data packs can attach layouts to naturally generated structures. [Structure layout guide](https://github.com/UQRARA/bustling/blob/main/docs/structures.md)

On NeoForge, Diffusion Devices can be placed on assembled **Sable** structures. Place paths and areas on static terrain. Opaque far terrain occlusion was tested with **Voxy 0.2.16** and **Roxy** in the standard rendering pipeline.

## Downloads

- **Minecraft 1.21.1** · NeoForge 21.1.x · Java 21. [Beta 27](https://github.com/UQRARA/bustling/releases/tag/v0.1.0-beta.27)
- **Minecraft 1.20.1** · Forge 47.4.0 · Java 17. [Forge Beta 27](https://github.com/UQRARA/bustling/releases/tag/v0.1.0-beta.27-forge-1.20.1)
- **Minecraft 1.20.1** · Fabric Loader 0.15.11+ · Fabric API 0.92.2+1.20.1 · Java 17. [Fabric Beta 27](https://github.com/UQRARA/bustling/releases/tag/v0.1.0-beta.27-fabric-1.20.1)
