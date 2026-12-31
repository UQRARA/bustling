package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

/** Configure a group's mount, mount gear inventory (saddle/armor/carpet/chest), or custom entity. */
final class CrowdMountScreen extends UiScreen {
    private enum Tab { GEAR, INVENTORY, ALL_MOBS }

    private record EntityEntry(String id, String label, String nbt, ItemStack icon) {}

    private static final int PRESET_COLUMNS = 6;
    private static final int INVENTORY_COLUMNS = 9;
    private static final int HOTBAR = INVENTORY_COLUMNS;
    private static final int LIST_ROW_H = 14;
    private static final int LIST_ROW_PITCH = 15;
    private static final int GEAR_SLOT_COUNT = 3;
    private static final int GEAR_SLOT_STRIDE = 19;
    private static final int QUICK_STRIDE = 16;

    private final net.minecraft.client.gui.screens.Screen parent;
    private final CrowdEdits.Key key;
    private final CrowdTeams.Team target;
    private final String presetId;
    private final Runnable onPresetChanged;
    private Tab tab = Tab.GEAR;
    private long revision = Long.MIN_VALUE;
    private CrowdData.Emitter layout;
    private CrowdTeams.Team group;
    private String search = "";
    private int scroll;
    private List<EntityEntry> allEntries = List.of();
    private List<EntityEntry> filtered = List.of();

    private EditBox searchBox;
    private UiButton tabGear, tabInventory, tabAll, gearClearBtn, clearBtn;
    private UiValue offsetField;
    private int leftW, sideX, sideW, sideY, presetX, presetY, presetStride;
    private int inventoryStride, gearInventoryStride, gearSlotsY, quickY, gearInvY;
    private int listX, listY, listW, listH;

    CrowdMountScreen(net.minecraft.client.gui.screens.Screen parent, CrowdData.Emitter layout, CrowdTeams.Team team, String scope) {
        super(tr("mount.title", scope));
        this.parent = parent;
        this.key = CrowdEdits.key(layout);
        this.target = team;
        this.presetId = null;
        this.onPresetChanged = null;
        this.tab = team != null && team.mount() != null ? Tab.GEAR : Tab.INVENTORY;
    }

    private CrowdMountScreen(net.minecraft.client.gui.screens.Screen parent, String presetId, String scope, Runnable onChanged) {
        super(tr("mount.title", scope));
        this.parent = parent;
        this.key = null;
        this.target = null;
        this.presetId = presetId;
        this.onPresetChanged = onChanged;
        SquadPresets.Preset p = SquadPresets.findById(presetId);
        this.tab = p != null && p.mount() != null ? Tab.GEAR : Tab.INVENTORY;
    }

    static CrowdMountScreen forPreset(net.minecraft.client.gui.screens.Screen parent, String presetId, String scope, Runnable onChanged) {
        return new CrowdMountScreen(parent, presetId, scope, onChanged);
    }

    private boolean isPresetMode() { return presetId != null; }

    @Override protected net.minecraft.client.gui.screens.Screen parentScreen() { return parent; }
    @Override protected int nominalWidth() { return 384; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected boolean showReset() { return false; }
    @Override protected int accentColor() { return 0xcbb179; }
    @Override protected int titleIcon() { return UiIcons.APPEARANCE_SKIN; }
    @Override protected String backgroundMode() { return "edit"; }

    @Override protected void buildWidgets() {
        leftW = Compat1201.clamp(panelW * 42 / 100, 146, 174);
        sideX = UiMetrics.PAD + leftW + UiMetrics.GAP;
        sideW = panelW - sideX - UiMetrics.PAD;
        sideY = UiMetrics.HEADER_H + UiMetrics.PAD;
        presetX = UiMetrics.PAD + 2;
        int clearY = panelH - UiMetrics.PAD - UiMetrics.ROW_H_COMPACT;
        int offsetY = clearY - UiMetrics.ROW_H_COMPACT - UiMetrics.GAP_TIGHT;
        int presetMinY = sideY + 64 + 16; // 6px gap + 8px label + 2px margin below 64px preview card
        int availPresetH = Math.max(24, (offsetY - UiMetrics.GAP) - presetMinY);
        int presetRows = Math.max(1, (CrowdMounts.PRESETS.size() + PRESET_COLUMNS - 1) / PRESET_COLUMNS);
        presetStride = Compat1201.clamp(Math.min((leftW - 4) / PRESET_COLUMNS, availPresetH / presetRows), 14, 25);
        presetY = Math.max(presetMinY, (offsetY - UiMetrics.GAP) - presetRows * presetStride);

        int inventoryWidth = (sideW - UiMetrics.PAD_COMPACT * 2) / INVENTORY_COLUMNS;
        int inventoryHeight = (panelH - inventoryY() - 32) / 4;
        inventoryStride = Compat1201.clamp(Math.min(inventoryWidth, inventoryHeight), 10, 18);

        listX = sideX + UiMetrics.PAD_COMPACT;
        listY = sideY + 46;
        listW = sideW - UiMetrics.PAD_COMPACT * 2;
        listH = panelH - UiMetrics.PAD - UiMetrics.PAD_COMPACT - listY;

        gearSlotsY = sideY + 34;
        quickY = gearSlotsY + 21;
        gearInvY = quickY + 43;
        int gearHeight = (panelH - UiMetrics.PAD - UiMetrics.PAD_COMPACT - gearInvY - UiMetrics.GAP) / 4;
        gearInventoryStride = Compat1201.clamp(Math.min(inventoryWidth, gearHeight), 9, 17);

        searchBox = null;
        gearClearBtn = null;
        int tabW = (listW - UiMetrics.GAP_TIGHT * 2) / 3;
        int tabStep = tabW + UiMetrics.GAP_TIGHT;
        int tabY = py(sideY + UiMetrics.PAD_COMPACT);
        tabGear = addRenderableWidget(new UiButton(px(listX), tabY, tabW, UiMetrics.TAB_H,
                tr("mount.tab_gear"), UiIcons.EQUIPMENT, UiButton.Style.TAB, () -> switchTab(Tab.GEAR))
                .accent(accent));
        tabInventory = addRenderableWidget(new UiButton(px(listX + tabStep), tabY, tabW, UiMetrics.TAB_H,
                tr("mount.tab_inventory"), UiIcons.LAYERS, UiButton.Style.TAB, () -> switchTab(Tab.INVENTORY))
                .accent(accent));
        tabAll = addRenderableWidget(new UiButton(px(listX + tabStep * 2), tabY, listW - tabStep * 2, UiMetrics.TAB_H,
                tr("mount.tab_all"), UiIcons.ACT_PICK, UiButton.Style.TAB, () -> switchTab(Tab.ALL_MOBS))
                .accent(accent));

        // E2: Remove duplicate bottom-left Back button (top-left Back / ESC returns)
        clearBtn = addRenderableWidget(new UiButton(px(UiMetrics.PAD), py(clearY), leftW, UiMetrics.ROW_H_COMPACT,
                tr("mount.clear"), UiIcons.ACT_CLOSE, UiButton.Style.BUTTON, () -> applyMount(null))
                .accent(accent));
        offsetField = addRenderableWidget(new UiValue(px(UiMetrics.PAD + leftW - 57), py(offsetY), 57, UiMetrics.ROW_H_COMPACT,
                -2.0, 2.0, 0.05, this::currentOffset, this::setOffset, 2, true)
                .tip(tr("mount.offset_tip")));

        if (tab == Tab.GEAR) {
            int clearX = listX + GEAR_SLOT_COUNT * GEAR_SLOT_STRIDE + UiMetrics.GAP_TIGHT;
            gearClearBtn = addRenderableWidget(new UiButton(px(clearX), py(gearSlotsY),
                    Math.max(36, listX + listW - clearX), UiMetrics.ROW_H_COMPACT, tr("mount.gear_clear"), UiIcons.ACT_CLEAR,
                    UiButton.Style.BUTTON, this::clearGear).accent(accent).tip(tr("mount.gear_clear_tip")));
        } else if (tab == Tab.ALL_MOBS) {
            searchBox = addRenderableWidget(new EditBox(font, px(listX + 4), py(sideY + 29),
                    Math.max(20, listW - 8), 11, Component.literal(tr("mount.search"))));
            searchBox.setBordered(false);
            searchBox.setMaxLength(80);
            searchBox.setValue(search);
            searchBox.setResponder(text -> {
                search = text;
                scroll = 0;
                rebuildFiltered();
            });
            rebuildAllEntries();
            rebuildFiltered();
        }
        syncState();
    }

    private void switchTab(Tab next) {
        if (tab == next) return;
        setFocused(null);
        tab = next;
        clearWidgets();
        init();
    }

    private void refresh() {
        if (isPresetMode()) return;
        long current = WorldSystem.allocationRevision();
        if (revision == current) return;
        revision = current;
        layout = null;
        group = null;
        for (var row : CrowdData.EMITTERS) {
            if (row == null || !key.equals(CrowdEdits.key(row))) continue;
            layout = row;
            for (var team : CrowdTeams.of(row)) {
                if (EditScreen.sameGroup(target, team)) {
                    group = team;
                    break;
                }
            }
            break;
        }
    }

    private boolean ready() {
        if (isPresetMode()) return SquadPresets.findById(presetId) != null;
        refresh();
        return layout != null && group != null && ClientCrowdStore.planningReady();
    }

    private CrowdTeams.Mount currentMount() {
        if (isPresetMode()) {
            SquadPresets.Preset p = SquadPresets.findById(presetId);
            return p == null ? null : p.mount();
        }
        refresh();
        return group == null ? null : group.mount();
    }

    private Entity currentPreview() {
        var mount = currentMount();
        return mount == null ? null : CrowdMounts.entity(isPresetMode() ? null : layout, 0, mount);
    }

    private double currentOffset() {
        var mount = currentMount();
        return mount == null || mount.offset() == null ? 0.0 : mount.offset();
    }

    private void setOffset(double value) {
        var mount = currentMount();
        if (mount == null) return;
        applyMount(mount.withOffset(value));
    }

    private void clearGear() {
        var mount = currentMount();
        if (mount == null) return;
        CrowdTeams.Mount next = "minecraft:chest_boat".equals(mount.id())
                ? new CrowdTeams.Mount("minecraft:boat", mount.nbt(), mount.name(), mount.offset())
                : new CrowdTeams.Mount(mount.id(), mount.nbt(), mount.name(), mount.offset());
        applyMount(next);
    }

    private void applyChosenMount(CrowdTeams.Mount chosen) {
        if (chosen == null || !ready()) return;
        var current = currentMount();
        CrowdTeams.Mount combined = chosen.withGearFrom(current);
        Entity preview = CrowdMounts.entity(isPresetMode() ? null : layout, 0, combined);
        applyMount(CrowdMounts.sanitizeGear(combined, preview));
    }

    private void applyMount(CrowdTeams.Mount next) {
        if (!ready()) return;
        if (next != null && !next.valid()) return;
        if (isPresetMode()) {
            SquadPresets.Preset p = SquadPresets.findById(presetId);
            if (p == null || java.util.Objects.equals(p.mount(), next)) return;
            SquadPresets.saveEdited(new SquadPresets.Preset(p.id(), p.name(), p.mode(), p.copies(), p.size(), p.spacing(), p.mobs(), p.equipment(), next));
            if (onPresetChanged != null) onPresetChanged.run();
            syncState();
            return;
        }
        var current = group.mount();
        if (java.util.Objects.equals(current, next)) return;
        var teams = new ArrayList<>(CrowdTeams.of(layout));
        int index = teams.indexOf(group);
        if (index < 0) return;
        teams.set(index, group.withMount(next));
        layout.teams = List.copyOf(teams);
        CrowdData.save();
        CrowdPresence.markInteractiveEdit();
        refresh();
        syncState();
    }

    private void syncState() {
        boolean editable = ready();
        var mount = currentMount();
        tabGear.setSelected(tab == Tab.GEAR);
        tabInventory.setSelected(tab == Tab.INVENTORY);
        tabAll.setSelected(tab == Tab.ALL_MOBS);
        clearBtn.lock(!editable || mount == null, tr("mount.none"));
        offsetField.lock(!editable || mount == null, tr("mount.none"));
        if (gearClearBtn != null) {
            boolean hasGear = mount != null && (mount.hasCustomGear() || "minecraft:chest_boat".equals(mount.id()));
            gearClearBtn.visible = editable && mount != null;
            gearClearBtn.lock(!editable || mount == null || !hasGear, tr("mount.none"));
        }
    }

    private void rebuildAllEntries() {
        if (!allEntries.isEmpty()) return;
        var entries = new ArrayList<EntityEntry>();
        var level = minecraft == null ? null : minecraft.level;
        for (EntityType<?> type : MobLibrary.all()) {
            String id = MobLibrary.idOf(type);
            if (!CrowdLoadouts.validItemId(id)) continue;
            boolean livingOrVehicle = false;
            try {
                Entity proto = level != null ? MobLibrary.previewProto(id) : null;
                livingOrVehicle = proto instanceof LivingEntity
                        || "minecraft:boat".equals(id) || "minecraft:chest_boat".equals(id)
                        || id.endsWith("minecart");
            } catch (Throwable ignored) {}
            if (!livingOrVehicle && level != null) continue;
            var spec = new CrowdTeams.Mount(id);
            entries.add(new EntityEntry(id, MobLibrary.displayNameOf(id), null, CrowdMounts.icon(spec)));
        }
        allEntries = List.copyOf(entries);
    }

    private void rebuildFiltered() {
        String q = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            filtered = allEntries;
            return;
        }
        var out = new ArrayList<EntityEntry>();
        for (var entry : allEntries) {
            if (entry.label().toLowerCase(Locale.ROOT).contains(q)
                    || entry.id().toLowerCase(Locale.ROOT).contains(q)) {
                out.add(entry);
            }
        }
        filtered = List.copyOf(out);
    }

    private int inventoryX() { return sideX + (sideW - INVENTORY_COLUMNS * inventoryStride) / 2; }
    private int inventoryY() { return sideY + 34; }
    private int hotbarY() { return inventoryY() + 3 * inventoryStride + 8; }

    private int gearInvX() { return sideX + (sideW - INVENTORY_COLUMNS * gearInventoryStride) / 2; }
    private int gearHotbarY() { return gearInvY + 3 * gearInventoryStride + 6; }

    private List<ItemStack> quickGearChoices(CrowdTeams.Mount mount, Entity preview) {
        if (mount == null || preview == null) return List.of();
        var list = new ArrayList<ItemStack>();
        if (CrowdMounts.supportsSaddle(preview)) list.add(new ItemStack(Items.SADDLE));
        if (CrowdMounts.supportsChest(preview, mount)) list.add(new ItemStack(Items.CHEST));
        list.addAll(CrowdMounts.quickArmorChoices(preview));
        return list;
    }

    private int presetAt(double x, double y) {
        int dx = (int)Math.floor(x - px(presetX)), dy = (int)Math.floor(y - py(presetY));
        if (dx < 0 || dy < 0 || dx >= PRESET_COLUMNS * presetStride || dy >= 2 * presetStride
                || dx % presetStride >= presetStride - 2 || dy % presetStride >= presetStride - 2) return -1;
        int idx = dy / presetStride * PRESET_COLUMNS + dx / presetStride;
        return idx >= 0 && idx < CrowdMounts.PRESETS.size() ? idx : -1;
    }

    private int gearSlotAt(double x, double y) {
        if (tab != Tab.GEAR || currentMount() == null) return -1;
        int dx = (int)Math.floor(x - px(listX)), dy = (int)Math.floor(y - py(gearSlotsY));
        if (dx < 0 || dy < 0 || dy >= 16 || dx >= GEAR_SLOT_COUNT * GEAR_SLOT_STRIDE || dx % GEAR_SLOT_STRIDE >= 16) return -1;
        return dx / GEAR_SLOT_STRIDE;
    }

    private int quickAt(double x, double y, int count) {
        if (tab != Tab.GEAR || count <= 0) return -1;
        int cols = Math.max(1, listW / QUICK_STRIDE);
        int dx = (int)Math.floor(x - px(listX)), dy = (int)Math.floor(y - py(quickY));
        if (dx < 0 || dy < 0 || dx >= cols * QUICK_STRIDE || dx % QUICK_STRIDE >= QUICK_STRIDE - 2) return -1;
        int row = dy / QUICK_STRIDE;
        if (row < 0 || row > 1 || dy % QUICK_STRIDE >= QUICK_STRIDE - 2) return -1;
        int idx = row * cols + dx / QUICK_STRIDE;
        return idx < count ? idx : -1;
    }

    private int inventorySlotAt(double mouseX, double mouseY, int invX, int invY, int hotY, int stride) {
        int x = (int)Math.floor(mouseX - px(invX));
        int y = (int)Math.floor(mouseY - top);
        if (x < 0 || x >= INVENTORY_COLUMNS * stride || x % stride >= stride - 1) return -1;
        int col = x / stride;
        if (overInventoryRow(y, invY, 3, stride)) {
            return HOTBAR + (y - invY) / stride * INVENTORY_COLUMNS + col;
        }
        if (overInventoryRow(y, hotY, 1, stride)) return col;
        return -1;
    }

    private boolean overInventoryRow(int y, int start, int rows, int stride) {
        int offset = y - start;
        return offset >= 0 && offset < rows * stride && offset % stride < stride - 1;
    }

    private ItemStack inventoryStack(int index) {
        return minecraft.player == null || index < 0 || index >= Inventory.INVENTORY_SIZE
                ? ItemStack.EMPTY : minecraft.player.getInventory().getItem(index);
    }

    private int visibleListRows() { return Math.max(1, (listH - 2) / LIST_ROW_PITCH); }

    private int listRowAt(double x, double y) {
        if (tab != Tab.ALL_MOBS) return -1;
        int lx = px(listX), ly = py(listY);
        if (x < lx || x >= lx + listW - 5 || y < ly + 1 || y >= ly + listH - 1) return -1;
        int rel = (int)(y - (ly + 1));
        int visible = rel / LIST_ROW_PITCH;
        int index = scroll + visible;
        return visible < visibleListRows() && rel % LIST_ROW_PITCH < LIST_ROW_H && index < filtered.size() ? index : -1;
    }

    private void toggleSaddle(CrowdTeams.Mount mount, Entity preview) {
        if (!CrowdMounts.supportsSaddle(preview)) return;
        boolean has = CrowdMounts.hasSaddle(mount, preview);
        applyMount(mount.withSaddle(has ? Boolean.FALSE : Boolean.TRUE));
    }

    private void toggleChest(CrowdTeams.Mount mount, Entity preview) {
        if (!CrowdMounts.supportsChest(preview, mount)) return;
        if ("minecraft:boat".equals(mount.id())) {
            applyMount(new CrowdTeams.Mount("minecraft:chest_boat", mount.nbt(), mount.name(), mount.offset()));
        } else if ("minecraft:chest_boat".equals(mount.id())) {
            applyMount(new CrowdTeams.Mount("minecraft:boat", mount.nbt(), mount.name(), mount.offset()));
        } else {
            applyMount(mount.withChest(CrowdMounts.hasChest(mount, preview) ? null : Boolean.TRUE));
        }
    }

    private boolean applyGearItem(ItemStack stack, CrowdTeams.Mount mount, Entity preview) {
        if (stack == null || stack.isEmpty() || mount == null || preview == null) return false;
        if (stack.is(Items.SADDLE) && CrowdMounts.supportsSaddle(preview)) {
            applyMount(mount.withSaddle(Boolean.TRUE));
            return true;
        }
        if (stack.is(Items.CHEST) && CrowdMounts.supportsChest(preview, mount)) {
            if ("minecraft:boat".equals(mount.id())) {
                applyMount(new CrowdTeams.Mount("minecraft:chest_boat", mount.nbt(), mount.name(), mount.offset()));
            } else if (!"minecraft:chest_boat".equals(mount.id())) {
                applyMount(mount.withChest(Boolean.TRUE));
            }
            return true;
        }
        if (CrowdMounts.acceptsArmor(preview, stack)) {
            String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            Integer color = CrowdMounts.armorColor(stack);
            applyMount(mount.withArmor(itemId, color));
            return true;
        }
        return false;
    }

    private boolean canEquipGearItem(ItemStack stack, CrowdTeams.Mount mount, Entity preview) {
        if (stack == null || stack.isEmpty() || mount == null || preview == null) return false;
        return (stack.is(Items.SADDLE) && CrowdMounts.supportsSaddle(preview))
                || (stack.is(Items.CHEST) && CrowdMounts.supportsChest(preview, mount))
                || CrowdMounts.acceptsArmor(preview, stack);
    }

    private boolean isGearItemEquipped(ItemStack stack, CrowdTeams.Mount mount, Entity preview) {
        if (stack.is(Items.SADDLE)) return CrowdMounts.hasSaddle(mount, preview);
        if (stack.is(Items.CHEST)) return CrowdMounts.hasChest(mount, preview);
        if (mount.armor() == null) return false;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return id.equals(mount.armor()) && java.util.Objects.equals(mount.armorColor(), CrowdMounts.armorColor(stack));
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        if (tab == Tab.GEAR && ready()) {
            var mount = currentMount();
            var preview = currentPreview();
            int gearSlot = gearSlotAt(x, y);
            if (gearSlot >= 0 && mount != null && preview != null) {
                if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                    if (gearSlot == 0 && CrowdMounts.supportsSaddle(preview)) applyMount(mount.withSaddle(Boolean.FALSE));
                    else if (gearSlot == 1) applyMount(mount.withArmor(null, null));
                    else if (gearSlot == 2 && CrowdMounts.hasChest(mount, preview)) toggleChest(mount, preview);
                    return true;
                }
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    if (gearSlot == 0) toggleSaddle(mount, preview);
                    else if (gearSlot == 1 && mount.armor() != null) applyMount(mount.withArmor(null, null));
                    else if (gearSlot == 2) toggleChest(mount, preview);
                    return true;
                }
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && mount != null && preview != null) {
                var quick = quickGearChoices(mount, preview);
                int qIdx = quickAt(x, y, quick.size());
                if (qIdx >= 0) {
                    ItemStack picked = quick.get(qIdx);
                    if (picked.is(Items.SADDLE)) toggleSaddle(mount, preview);
                    else if (picked.is(Items.CHEST)) toggleChest(mount, preview);
                    else if (isGearItemEquipped(picked, mount, preview)) applyMount(mount.withArmor(null, null));
                    else applyGearItem(picked, mount, preview);
                    return true;
                }
                int slot = inventorySlotAt(x, y, gearInvX(), gearInvY, gearHotbarY(), gearInventoryStride);
                if (slot >= 0) {
                    applyGearItem(inventoryStack(slot), mount, preview);
                    return true;
                }
            }
        }
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
        int preset = presetAt(x, y);
        if (preset >= 0 && ready()) {
            applyChosenMount(CrowdMounts.PRESETS.get(preset).mount());
            return true;
        }
        if (tab == Tab.INVENTORY) {
            int slot = inventorySlotAt(x, y, inventoryX(), inventoryY(), hotbarY(), inventoryStride);
            if (slot >= 0) {
                applyChosenMount(CrowdMounts.fromStack(inventoryStack(slot)));
                return true;
            }
        } else if (tab == Tab.ALL_MOBS) {
            int row = listRowAt(x, y);
            if (row >= 0 && ready()) {
                var chosen = filtered.get(row);
                applyChosenMount(new CrowdTeams.Mount(chosen.id(), chosen.nbt(), null, null));
                return true;
            }
        }
        return false;
    }

    @Override public boolean mouseScrolled(double x, double y, double scrollY) {
        if (tab == Tab.ALL_MOBS) {
            int lx = px(listX), ly = py(listY);
            if (x >= lx && x <= lx + listW && y >= ly && y <= ly + listH) {
                int max = Math.max(0, filtered.size() - visibleListRows());
                scroll = Compat1201.clamp(scroll - (int)Math.signum(scrollY), 0, max);
                return true;
            }
        }
        return super.mouseScrolled(x, y, scrollY);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE && getFocused() instanceof EditBox box && box.isFocused()) {
            setFocused(null);
            return true;
        }
        if (key == GLFW.GLFW_KEY_DELETE
                && !(getFocused() instanceof EditBox box && box.isFocused())
                && !(getFocused() instanceof UiValue val && val.editing())) {
            if (currentMount() != null) {
                applyMount(null);
                ToolSounds.deleted();
                return true;
            }
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float tick) {
        syncState();
        boolean editable = ready();
        var mount = currentMount();

        UiKit.listBox(gg, px(UiMetrics.PAD), py(sideY), leftW, 64);
        int previewBoxW = 58, previewBoxX = px(UiMetrics.PAD + leftW - previewBoxW - 3), previewBoxY = py(sideY + 3);
        UiKit.field(gg, previewBoxX, previewBoxY, previewBoxW, 58, UiTheme.field);
        UiKit.text(gg, tr("mount.current"), px(UiMetrics.PAD + UiMetrics.PAD_COMPACT), py(sideY + UiMetrics.PAD_COMPACT), UiTheme.muted);
        String name = CrowdMounts.displayName(mount);
        int nameColor = mount == null ? UiTheme.dim : accent;
        int infoW = leftW - previewBoxW - 18;
        if (mount != null) {
            renderItemIcon(gg, CrowdMounts.icon(mount), px(UiMetrics.PAD + UiMetrics.PAD_COMPACT), py(sideY + 19), 16, accent);
            UiKit.text(gg, UiKit.ellipsis(font, name, infoW - 20), px(UiMetrics.PAD + UiMetrics.PAD_COMPACT + 19), py(sideY + 23), nameColor);
            UiKit.text(gg, UiKit.ellipsis(font, mount.id(), infoW), px(UiMetrics.PAD + UiMetrics.PAD_COMPACT), py(sideY + 43), UiTheme.dim);
            Entity preview = CrowdMounts.entity(isPresetMode() ? null : layout, 0, mount);
            if (preview != null) {
                long now = System.currentTimeMillis();
                float spin = (now % 5000L) * (360f / 5000f);
                try (var clip = UiScissor.push(gg, previewBoxX + 1, previewBoxY + 1, previewBoxW - 2, 56)) {
                    ModelPreview.entity(gg, preview, previewBoxX + previewBoxW / 2.0, previewBoxY + 51.0, 12.5f, spin, now);
                }
            }
        } else {
            UiKit.text(gg, UiKit.ellipsis(font, name, infoW), px(UiMetrics.PAD + UiMetrics.PAD_COMPACT), py(sideY + 23), nameColor);
            UiKit.textCenter(gg, "—", previewBoxX + previewBoxW / 2, previewBoxY + 25, UiTheme.dim);
        }

        UiKit.text(gg, tr("mount.presets"), px(presetX), py(presetY - 11), UiTheme.muted);
        int hoveredPreset = presetAt(mouseX, mouseY);
        for (int i = 0; i < CrowdMounts.PRESETS.size(); i++) {
            var preset = CrowdMounts.PRESETS.get(i);
            int cellX = px(presetX + (i % PRESET_COLUMNS) * presetStride);
            int cellY = py(presetY + (i / PRESET_COLUMNS) * presetStride);
            int size = presetStride - 2;
            boolean active = mount != null && (preset.mount().id().equals(mount.id())
                    || ("minecraft:boat".equals(preset.mount().id()) && "minecraft:chest_boat".equals(mount.id())));
            UiKit.field(gg, cellX, cellY, size, size, UiTheme.field);
            if (active) UiKit.fillA(gg, cellX + 1, cellY + 1, size - 2, size - 2, accent, 55);
            renderItemIcon(gg, new ItemStack(preset.icon()), cellX, cellY, size, accent);
            if (active || hoveredPreset == i) {
                gg.renderOutline(cellX, cellY, size, size, UiTheme.alpha(accent, active ? 245 : 175));
            }
        }

        int offsetLabelY = offsetField != null ? offsetField.getY() + 4 : py(panelH - 40);
        UiKit.text(gg, UiKit.ellipsis(font, tr("mount.offset"), Math.max(0, leftW - 64)), px(UiMetrics.PAD), offsetLabelY, UiTheme.muted);

        UiKit.listBox(gg, px(sideX), py(sideY), sideW, panelH - sideY - UiMetrics.PAD);
        if (!editable) {
            UiKit.text(gg, tr("equipment.unavailable"), px(sideX + 8), py(sideY + 34), UiTheme.muted);
            return;
        }
        if (tab == Tab.GEAR) drawGear(gg, mouseX, mouseY, mount);
        else if (tab == Tab.INVENTORY) drawInventory(gg, mouseX, mouseY);
        else drawAllMobs(gg, mouseX, mouseY);
    }

    private void drawGear(GuiGraphics gg, int mouseX, int mouseY, CrowdTeams.Mount mount) {
        if (mount == null) {
            UiKit.text(gg, tr("mount.gear_select_mount"), px(listX), py(sideY + 34), UiTheme.muted);
            return;
        }
        Entity preview = currentPreview();
        UiKit.text(gg, UiKit.ellipsis(font, tr("mount.gear_slots"), listW), px(listX), py(sideY + 24), UiTheme.dim);

        boolean canSaddle = CrowdMounts.supportsSaddle(preview);
        boolean canArmor = CrowdMounts.supportsArmor(preview);
        boolean canChest = CrowdMounts.supportsChest(preview, mount);
        ItemStack[] gearStacks = {
                canSaddle && CrowdMounts.hasSaddle(mount, preview) ? new ItemStack(Items.SADDLE) : ItemStack.EMPTY,
                canArmor ? CrowdMounts.armorStack(mount) : ItemStack.EMPTY,
                canChest && CrowdMounts.hasChest(mount, preview) ? new ItemStack(Items.CHEST) : ItemStack.EMPTY
        };
        boolean[] supported = { canSaddle, canArmor, canChest };
        String[] placeholders = { "S", "A", "C" };
        int hoveredSlot = gearSlotAt(mouseX, mouseY);
        for (int i = 0; i < GEAR_SLOT_COUNT; i++) {
            int sx = px(listX + i * GEAR_SLOT_STRIDE), sy = py(gearSlotsY);
            UiKit.field(gg, sx, sy, 16, 16, UiTheme.field);
            if (!supported[i]) {
                gg.fill(sx + 1, sy + 1, sx + 15, sy + 15, UiTheme.alpha(UiTheme.shade, 175));
                UiKit.textCenter(gg, "×", sx + 8, sy + 4, UiTheme.dim);
            } else if (!gearStacks[i].isEmpty()) {
                UiKit.fillA(gg, sx + 1, sy + 1, 14, 14, accent, 45);
                renderItemIcon(gg, gearStacks[i], sx, sy, 16, accent);
            } else {
                UiKit.textCenter(gg, placeholders[i], sx + 8, sy + 4, UiTheme.dim);
            }
            if (hoveredSlot == i && supported[i]) gg.renderOutline(sx, sy, 16, 16, UiTheme.alpha(accent, 235));
        }

        var quick = quickGearChoices(mount, preview);
        int cols = Math.max(1, listW / QUICK_STRIDE);
        int hoveredQuick = quickAt(mouseX, mouseY, quick.size());
        for (int i = 0; i < Math.min(quick.size(), cols * 2); i++) {
            int qx = px(listX + (i % cols) * QUICK_STRIDE);
            int qy = py(quickY + (i / cols) * QUICK_STRIDE);
            int sz = QUICK_STRIDE - 2;
            ItemStack qStack = quick.get(i);
            boolean active = isGearItemEquipped(qStack, mount, preview);
            UiKit.field(gg, qx, qy, sz, sz, UiTheme.field);
            if (active) UiKit.fillA(gg, qx + 1, qy + 1, sz - 2, sz - 2, accent, 60);
            renderItemIcon(gg, qStack, qx, qy, sz, accent);
            if (active || hoveredQuick == i) {
                gg.renderOutline(qx, qy, sz, sz, UiTheme.alpha(accent, active ? 245 : 175));
            }
        }

        UiKit.text(gg, UiKit.ellipsis(font, tr("mount.gear_inventory"), listW), px(gearInvX()), py(gearInvY - 9), UiTheme.dim);
        int hoveredInv = inventorySlotAt(mouseX, mouseY, gearInvX(), gearInvY, gearHotbarY(), gearInventoryStride);
        for (int i = HOTBAR; i < Inventory.INVENTORY_SIZE; i++) {
            int pos = i - HOTBAR;
            drawGearInventoryCell(gg, i, pos % INVENTORY_COLUMNS, gearInvY + pos / INVENTORY_COLUMNS * gearInventoryStride, hoveredInv, mount, preview);
        }
        for (int i = 0; i < HOTBAR; i++) {
            drawGearInventoryCell(gg, i, i, gearHotbarY(), hoveredInv, mount, preview);
        }
    }

    private void drawGearInventoryCell(GuiGraphics gg, int index, int col, int localY, int hovered,
                                       CrowdTeams.Mount mount, Entity preview) {
        int x = px(gearInvX() + col * gearInventoryStride), y = py(localY);
        int size = gearInventoryStride - 1;
        UiKit.field(gg, x, y, size, size, UiTheme.field);
        var stack = inventoryStack(index);
        if (stack.isEmpty()) return;
        renderItemIcon(gg, stack, x, y, size, accent);
        boolean valid = canEquipGearItem(stack, mount, preview);
        if (!valid) gg.fill(x + 1, y + 1, x + size - 1, y + size - 1, 200, UiTheme.alpha(UiTheme.shade, 165));
        if (hovered == index && valid) gg.renderOutline(x, y, size, size, UiTheme.alpha(accent, 235));
    }

    private void drawInventory(GuiGraphics gg, int mouseX, int mouseY) {
        int hovered = inventorySlotAt(mouseX, mouseY, inventoryX(), inventoryY(), hotbarY(), inventoryStride);
        UiKit.text(gg, tr("mount.inventory_hint"), px(inventoryX()), py(inventoryY() - 10), UiTheme.dim);
        for (int i = HOTBAR; i < Inventory.INVENTORY_SIZE; i++) {
            int pos = i - HOTBAR;
            drawInventoryCell(gg, i, pos % INVENTORY_COLUMNS, inventoryY() + pos / INVENTORY_COLUMNS * inventoryStride, hovered);
        }
        UiKit.text(gg, tr("mount.hotbar"), px(inventoryX()), py(hotbarY() - 9), UiTheme.dim);
        for (int i = 0; i < HOTBAR; i++) {
            drawInventoryCell(gg, i, i, hotbarY(), hovered);
        }
    }

    private void drawInventoryCell(GuiGraphics gg, int index, int col, int localY, int hovered) {
        int x = px(inventoryX() + col * inventoryStride), y = py(localY);
        int size = inventoryStride - 1;
        UiKit.field(gg, x, y, size, size, UiTheme.field);
        var stack = inventoryStack(index);
        if (stack.isEmpty()) return;
        renderItemIcon(gg, stack, x, y, size, accent);
        boolean valid = CrowdMounts.canChoose(stack);
        if (!valid) gg.fill(x + 1, y + 1, x + size - 1, y + size - 1, 200, UiTheme.alpha(UiTheme.shade, 160));
        if (hovered == index && valid) gg.renderOutline(x, y, size, size, UiTheme.alpha(accent, 235));
    }

    private void drawAllMobs(GuiGraphics gg, int mouseX, int mouseY) {
        UiKit.listBox(gg, px(listX), py(sideY + UiMetrics.PAD_COMPACT + UiMetrics.TAB_H + UiMetrics.GAP_TIGHT), listW, UiMetrics.ROW_H_COMPACT);
        if (searchBox != null && !searchBox.isFocused() && searchBox.getValue().isEmpty()) {
            UiKit.text(gg, UiKit.ellipsis(font, tr("mount.search"), Math.max(16, listW - 10)),
                    searchBox.getX(), searchBox.getY(), UiTheme.dim);
        }
        int lx = px(listX), ly = py(listY);
        UiKit.listBox(gg, lx, ly, listW, listH);
        int visible = visibleListRows();
        int maxScroll = Math.max(0, filtered.size() - visible);
        scroll = Math.min(scroll, maxScroll);
        var mount = currentMount();
        int hover = listRowAt(mouseX, mouseY);
        for (int i = 0; i < visible && i + scroll < filtered.size(); i++) {
            var entry = filtered.get(i + scroll);
            int rowY = ly + 1 + i * LIST_ROW_PITCH;
            boolean active = mount != null && entry.id().equals(mount.id());
            if (active) {
                UiKit.fillA(gg, lx + 1, rowY, listW - 7, LIST_ROW_H, accent, 55);
                UiKit.fillA(gg, lx + 1, rowY, 2, LIST_ROW_H, accent, 220);
            } else if (hover == i + scroll) {
                UiKit.fillA(gg, lx + 1, rowY, listW - 7, LIST_ROW_H, UiTheme.hover, 70);
            }
            renderItemIcon(gg, entry.icon(), lx + 4, rowY, LIST_ROW_H, accent);
            int idWidth = Math.min(font.width(entry.id()), listW / 2 - 12);
            UiKit.text(gg, UiKit.ellipsis(font, entry.label(), listW - 28 - idWidth), lx + 20, rowY + 3,
                    active ? accent : UiTheme.text);
            if (idWidth > 8) UiKit.textRight(gg, UiKit.ellipsis(font, entry.id(), idWidth), lx + listW - 8, rowY + 3, UiTheme.dim);
        }
        if (filtered.isEmpty()) UiKit.text(gg, tr("mount.no_matches"), lx + 8, ly + 8, UiTheme.dim);
        if (filtered.size() > visible) {
            int trackH = listH - 4;
            int thumbH = Math.max(10, trackH * visible / filtered.size());
            int thumbY = ly + 2 + (trackH - thumbH) * scroll / Math.max(1, maxScroll);
            UiKit.fill(gg, lx + listW - 5, ly + 2, 3, trackH, UiTheme.alpha(UiTheme.field, 200));
            UiKit.fill(gg, lx + listW - 5, thumbY, 3, thumbH, UiTheme.alpha(accent, 220));
        }
    }

    private static void renderItemIcon(GuiGraphics gg, ItemStack stack, int x, int y, int size, int tint) {
        if (stack == null || stack.isEmpty()) {
            UiKit.textCenter(gg, "?", x + size / 2, y + (size - 8) / 2, tint);
            return;
        }
        int available = Compat1201.clamp(size - 2, 8, 16);
        gg.pose().pushPose();
        gg.pose().translate(x + (size - available) / 2f, y + (size - available) / 2f, 0);
        gg.pose().scale(available / 16f, available / 16f, 1);
        gg.renderItem(stack, 0, 0);
        gg.pose().popPose();
    }

    @Override protected void drawOverlay(GuiGraphics gg, int mouseX, int mouseY) {
        int preset = presetAt(mouseX, mouseY);
        if (preset >= 0) {
            var p = CrowdMounts.PRESETS.get(preset);
            gg.renderComponentTooltip(font, List.of(
                    Component.literal(tr(p.key())),
                    Component.literal(p.mount().id()).withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
            return;
        }
        if (tab == Tab.GEAR) {
            var mount = currentMount();
            var preview = currentPreview();
            if (mount != null && preview != null) {
                int gearSlot = gearSlotAt(mouseX, mouseY);
                if (gearSlot >= 0) {
                    String[] titles = { "mount.slot.saddle", "mount.slot.armor", "mount.slot.chest" };
                    boolean[] supported = {
                            CrowdMounts.supportsSaddle(preview),
                            CrowdMounts.supportsArmor(preview),
                            CrowdMounts.supportsChest(preview, mount)
                    };
                    ItemStack[] stacks = {
                            supported[0] && CrowdMounts.hasSaddle(mount, preview) ? new ItemStack(Items.SADDLE) : ItemStack.EMPTY,
                            supported[1] ? CrowdMounts.armorStack(mount) : ItemStack.EMPTY,
                            supported[2] && CrowdMounts.hasChest(mount, preview) ? new ItemStack(Items.CHEST) : ItemStack.EMPTY
                    };
                    if (!stacks[gearSlot].isEmpty()) {
                        gg.renderTooltip(font, stacks[gearSlot], mouseX, mouseY);
                    } else {
                        gg.renderComponentTooltip(font, List.of(
                                Component.literal(tr(titles[gearSlot])),
                                Component.literal(tr(supported[gearSlot] ? "mount.gear_slots" : "mount.slot_unsupported"))
                                        .withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
                    }
                    return;
                }
                var quick = quickGearChoices(mount, preview);
                int qIdx = quickAt(mouseX, mouseY, quick.size());
                if (qIdx >= 0) {
                    gg.renderTooltip(font, quick.get(qIdx), mouseX, mouseY);
                    return;
                }
                int slot = inventorySlotAt(mouseX, mouseY, gearInvX(), gearInvY, gearHotbarY(), gearInventoryStride);
                if (slot >= 0) {
                    var stack = inventoryStack(slot);
                    if (!stack.isEmpty()) {
                        if (canEquipGearItem(stack, mount, preview)) {
                            gg.renderTooltip(font, stack, mouseX, mouseY);
                        } else {
                            gg.renderComponentTooltip(font, List.of(stack.getHoverName(),
                                    Component.literal(tr("mount.gear_incompatible")).withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
                        }
                    }
                    return;
                }
            }
        }
        if (tab == Tab.INVENTORY) {
            int slot = inventorySlotAt(mouseX, mouseY, inventoryX(), inventoryY(), hotbarY(), inventoryStride);
            if (slot >= 0) {
                var stack = inventoryStack(slot);
                if (!stack.isEmpty()) {
                    if (CrowdMounts.canChoose(stack)) {
                        gg.renderTooltip(font, stack, mouseX, mouseY);
                    } else {
                        gg.renderComponentTooltip(font, List.of(stack.getHoverName(),
                                Component.literal(tr("mount.incompatible")).withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
                    }
                }
            }
        }
    }
}
