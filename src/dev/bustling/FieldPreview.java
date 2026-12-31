package dev.bustling;

import com.mojang.blaze3d.platform.Lighting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

final class FieldPreview {
    private static final SkinLibrary.Skin STEVE = new SkinLibrary.Skin("steve", ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png"), false);
    private static final SkinLibrary.Skin ALEX = new SkinLibrary.Skin("alex", ResourceLocation.withDefaultNamespace("textures/entity/player/slim/alex.png"), true);
    private static final ResourceLocation NIGHT = PanelSkin.tex("foundry_outpost");
    private static final ResourceLocation MORNING = PanelSkin.tex("orbit_outpost");
    private static boolean warned;

    FieldPreview() {
    }

    private static ResourceLocation terrain() {
        return PanelSkin.day ? MORNING : NIGHT;
    }

    private static void warning(Throwable t) {
        if (!warned) {
            warned = true;
            System.getLogger("Bustling").log(System.Logger.Level.WARNING, "Player preview unavailable", t);
        }
    }

    static String label(CrowdData.Emitter.MobWeight mob, String raw) {
        if (mob != null && "bustling:steve".equals(mob.id) && ("Guard".equals(raw) || raw == null || raw.isBlank())) {
            return "Steve";
        }
        return raw;
    }

    static void appearance(UiButton btn, CrowdData.Emitter emitter) {
        btn.setIcon(AppearanceModes.isWhite(emitter) ? 4 : 5);
    }

    static CrowdData.Emitter.MobWeight idle(CrowdData.Emitter.MobWeight hovered, CrowdData.Emitter emitter, CrowdTeams.Team team) {
        if (hovered != null || team != null || AppearanceModes.isWhite(emitter)) {
            return hovered;
        }
        if (emitter.mobs != null) {
            for (CrowdData.Emitter.MobWeight row : emitter.mobs) {
                if (row != null && !AppearanceModes.isDefault(row)) {
                    return null;
                }
            }
        }
        var rows = AppearanceModes.rows(emitter);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    static void editor(GuiGraphics gg, CrowdData.Emitter.MobWeight mob, CrowdSizes.Tier tier, int x, int y, int w, int h) {
        int footer = h >= 64 ? 14 : 0;
        int viewH = h - 17 - footer;
        if (viewH > 12) {
            show(gg, mob, "edit", "editor", 0, null, x + 2, y + 15, w - 4, viewH, -1, -1, System.currentTimeMillis(), true, Math.min(1.0F, 0.84F * tier.scaleFactor()));
        }
        if (footer > 0) {
            PanelSkin.textCenter(gg, Desk.cut(Texts.tr(tier.key), w - 6), x + w / 2, y + h - 12, Desk.ink());
        }
    }

    static void ground(GuiGraphics gg, int x, int y, int w, int h) {
        if (w < 4 || h < 4) {
            return;
        }
        boolean tall = h * 5 > w * 6;
        int sw = tall ? 72 : 88;
        int sh = tall ? 108 : 80;
        int cw = Math.min(sw, Math.max(1, Math.round((float)(sh * w) / (float)h)));
        int ch = Math.min(sh, Math.max(1, Math.round((float)(sw * h) / (float)w)));
        int u = (tall ? 88 : 0) + (sw - cw) / 2;
        int v = sh - ch;
        gg.blit(terrain(), x, y, w, h, (float)u, (float)v, cw, ch, 256, 256);
    }

    static void field(GuiGraphics gg, int x, int y, int w, int h) {
        if (w < 2 || h < 2) {
            return;
        }
        // Strict aspect-preserving 1:1 / cover crop (ZERO horizontal or vertical stretching!)
        int cw;
        int ch;
        if (w <= 100 && h <= 100) {
            cw = w;
            ch = h;
        } else {
            float cover = Math.max((float)w / 100.0F, (float)h / 100.0F);
            cw = Math.min(100, Math.max(1, Math.round((float)w / cover)));
            ch = Math.min(100, Math.max(1, Math.round((float)h / cover)));
        }
        gg.blit(terrain(), x, y, w, h, (float)((100 - cw) / 2), (float)(112 + (100 - ch) / 2), cw, ch, 256, 256);

        int step = 10;
        int gridCol = PanelSkin.day ? 0x5B7052 : 0xABDBC0;
        int gridAlpha = PanelSkin.day ? 55 : 34;
        for (int gx = (w / 2) % step; gx < w; gx += step) {
            UiKit.fillA(gg, x + gx, y, 1, h, gridCol, gridAlpha);
        }
        for (int gy = (h / 2) % step; gy < h; gy += step) {
            UiKit.fillA(gg, x, y + gy, w, 1, gridCol, gridAlpha);
        }
        int cornerCol = PanelSkin.day ? 0x54684D : 0xC89644;
        for (int cx : new int[]{0, 1}) {
            for (int cy : new int[]{0, 1}) {
                PanelSkin.fill(gg, x + (w - 5) * cx, y + (h - 1) * cy, 5, 1, cornerCol);
                PanelSkin.fill(gg, x + (w - 1) * cx, y + (h - 5) * cy, 1, 5, cornerCol);
            }
        }
    }

    static void pawn(GuiGraphics gg, int cx, int cy, int r, boolean leader, boolean arrow) {
        int s = r + 2;
        gg.blit(terrain(), cx - s / 2, cy - s / 2, s, s, leader ? 164.0F : 176.0F, arrow ? 12.0F : 0.0F, 12, 12, 256, 256);
    }

    static void contact(GuiGraphics gg, int cx, int cy, int w) {
        int h = Math.max(2, w / 7);
        UiKit.fillA(gg, cx - w / 2, cy - h / 3, w, h, 0x172327, 83);
        UiKit.fillA(gg, cx - w / 3, cy - h / 2, w * 2 / 3, h, 0x172327, 97);
    }

    private static void sprite(GuiGraphics gg, ResourceLocation tex, int x, int y, int scale, int u, int v, int w, int h) {
        gg.blit(tex, x, y, scale * w, scale * h, (float)u, (float)v, w, h, 64, 64);
    }

    private static void flat(GuiGraphics gg, SkinLibrary.Skin skin, int cx, int footY, int w, int h) {
        int s = Math.max(1, Math.min(w / 18, h / 32));
        int x0 = cx - 4 * s;
        int y0 = footY - 32 * s;
        ResourceLocation tex = ResourceLocation.fromNamespaceAndPath("bustling", "textures/skins/" + (skin.slim() ? "alex" : "steve") + ".png");
        int armW = skin.slim() ? 3 : 4;
        sprite(gg, tex, x0, y0, s, 8, 8, 8, 8);
        sprite(gg, tex, x0, y0, s, 40, 8, 8, 8);
        sprite(gg, tex, x0, y0 + 8 * s, s, 20, 20, 8, 12);
        sprite(gg, tex, x0 - armW * s, y0 + 8 * s, s, 44, 20, armW, 12);
        sprite(gg, tex, x0 + 8 * s, y0 + 8 * s, s, 36, 52, armW, 12);
        sprite(gg, tex, x0, y0 + 20 * s, s, 4, 20, 4, 12);
        sprite(gg, tex, cx, y0 + 20 * s, s, 20, 52, 4, 12);
    }

    private static boolean player(GuiGraphics gg, SkinLibrary.Skin skin, CrowdLoadouts.Profile profile, int cx, int footY, int w, int h, float yaw, float scaleMul) {
        boolean armed = profile != null && CrowdLoadouts.hasAnyItem(profile);
        float scale = scaleMul * Math.min((float)(h - 3) * (armed ? 0.433F : 0.457F), (float)w * (armed ? 0.54F : 0.76F));
        if (scale < 3.0F) {
            return false;
        }
        try {
            Lighting.setupForEntityInInventory();
            ModelPreview.skin(gg, skin, profile, (double)cx, (double)footY, scale, yaw);
            return true;
        } catch (RuntimeException | LinkageError err) {
            warning(err);
            flat(gg, skin, cx, footY, w, h);
            return false;
        } finally {
            Lighting.setupFor3DItems();
        }
    }

    private static boolean entity(GuiGraphics gg, CrowdData.Emitter.MobWeight mob, String key, int idx, CrowdLoadouts.Profile profile, int cx, int footY, int w, int h, float yaw, long nowMs) {
        float relYaw = yaw - 180.0F;
        if (YsmClientModels.isModelRow(mob.id)) {
            return UnitEquipmentScreen.renderUnitModel(gg, mob, "squad", key, idx, profile, (double)cx, (double)footY, w, h, relYaw, nowMs);
        }
        Entity ent = AppearanceModes.preview(mob);
        if (ent == null) {
            return false;
        }
        float bh = Math.max(0.72F, ent.getBbHeight());
        float bw = Math.max(0.57F, ent.getBbWidth());
        float scale = Math.min((float)(h - 3) * 0.804F / bh, (float)(w - 4) * 0.6F / bw);
        if (!Float.isFinite(scale) || scale <= 0.0F) {
            return false;
        }
        try {
            Lighting.setupForEntityInInventory();
            ModelPreview.entity(gg, ent, profile, (double)cx, (double)footY, scale, relYaw, nowMs);
        } finally {
            Lighting.setupFor3DItems();
        }
        return true;
    }

    static boolean show(GuiGraphics gg, CrowdData.Emitter.MobWeight mob, String seed, String key, int idx, CrowdLoadouts.Profile profile,
                        int x, int y, int w, int h, int mx, int my, long nowMs, boolean allowEntity, float scaleMul) {
        if (w < 10 || h < 12) {
            return true;
        }
        ground(gg, x, y, w, h);
        int cx = x + w / 2;
        int footY = y + h - Math.max(3, h / 12);
        boolean hovered = Desk.hit((double)mx, (double)my, x, y, w, h);
        float yaw = hovered
                ? 180.0F - 42.0F * (float)(mx - cx) / (float)w
                : 162.0F + (float)Math.sin((double)nowMs * 0.001D + (double)idx * 0.75D) * 3.5F;
        int shadowW = Math.min(w * 2 / 3, Math.max(7, h / 3));
        contact(gg, cx, footY, shadowW);
        gg.flush();
        boolean ok = false;
        try (UiScissor.Scope scope = UiScissor.push(gg, x, y, w, h)) {
            if (mob == null || AppearanceModes.isDefault(mob)) {
                SkinLibrary.Skin defSkin = mob != null && "bustling:alex".equals(mob.id) ? ALEX : STEVE;
                ok = player(gg, defSkin, profile, cx, footY, w, h, yaw, scaleMul);
            } else {
                if (allowEntity) {
                    try {
                        if (SkinPackFiles.isPackRow(mob.id)) {
                            SkinLibrary.Skin picked = ClientSkinPacks.pickSkin(mob, seed == null ? "squad" : seed, 0);
                            if (picked != null) {
                                ok = player(gg, picked, profile, cx, footY, w, h, yaw, scaleMul);
                            }
                        } else {
                            ok = entity(gg, mob, key, idx, profile, cx, footY, w, h, yaw, nowMs);
                        }
                    } catch (RuntimeException | LinkageError err) {
                        warning(err);
                    }
                }
                if (!ok) {
                    player(gg, STEVE, profile, cx, footY, w, Math.max(10, h - 15), yaw, scaleMul);
                }
            }
            if (!ok) {
                gg.pose().pushPose();
                try {
                    gg.pose().translate(0.0F, 0.0F, 360.0F);
                    String badge = Desk.tr("insignia");
                    if (Desk.fw(badge) > w - 40) {
                        badge = "?";
                    }
                    int bh = 12;
                    int bw = Desk.fw(badge) + 6;
                    int bx = x + (w - bw) / 2;
                    int by = y + 1;
                    UiKit.fillA(gg, bx, by, bw, bh, 0x182A36, 225);
                    PanelSkin.textCenter(gg, badge, cx, by + 2, 0xFFF4CD);
                } finally {
                    gg.pose().popPose();
                }
            }
            gg.flush();
        }
        return ok;
    }
}
