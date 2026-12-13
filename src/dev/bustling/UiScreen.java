package dev.bustling;

import static dev.bustling.Texts.tr;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * 所有柔和像素面板的基类：背景、边框、标题 banner、关闭按钮、安全框与悬浮提示。
 *
 * <p>子类只关心内容布局（{@link #buildWidgets()} + {@link #drawContent}）。
 * 提供标准 {@link #panelRect} / {@link #headerRect} / {@link #bodyRect} 安全框几何区域，
 * 同时兼容历史相对坐标 {@link #px(int)} / {@link #py(int)}。</p>
 */
public abstract class UiScreen extends Screen {
    protected int left;
    protected int top;
    protected int panelW;
    protected int panelH;
    protected int accent;
    protected UiRect panelRect = UiRect.EMPTY;
    protected UiRect headerRect = UiRect.EMPTY;
    protected UiRect bodyRect = UiRect.EMPTY;
    public static final int FRAME_W = 336, FRAME_H = 216;
    protected UiButton headerReset;
    protected static final int HEADER_GAP = UiMetrics.HEADER_BTN_GAP;
    protected static final int HEADER_BUTTON_W = UiMetrics.HEADER_BTN_W;
    protected static final int HEADER_BUTTON_H = UiMetrics.HEADER_BTN_H;

    protected UiScreen(String title) {
        super(Component.literal(title));
    }

    // —— 子类定义 ——

    protected int nominalWidth() { return FRAME_W; }

    protected int nominalHeight() { return FRAME_H; }

    protected abstract int accentColor();

    /** 建立控件（已确定 left/top/panelW/panelH 与 panelRect/headerRect/bodyRect）。 */
    protected abstract void buildWidgets();

    /** 绘制面板内容（在控件之前）。 */
    protected abstract void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick);

    /** 标题栏图标，返回 -1 表示不画。 */
    protected int titleIcon() {
        return -1;
    }

    /** 标题文字（默认取屏幕标题）。 */
    protected String titleText() {
        return this.getTitle().getString();
    }

    /** 标题 banner 相对面板边缘的内缩。 */
    protected int bannerInset() {
        return UiMetrics.BANNER_INSET;
    }

    /** 面板外侧相对屏幕边缘的安全留白（支持左右外挂机械件时按需覆写）。 */
    protected int outerMarginLeft() { return UiMetrics.OUTER_MARGIN; }
    protected int outerMarginTop() { return UiMetrics.OUTER_MARGIN; }
    protected int outerMarginRight() { return UiMetrics.OUTER_MARGIN; }
    protected int outerMarginBottom() { return UiMetrics.OUTER_MARGIN; }

    /** 内容区（bodyRect）内边距。 */
    protected int bodyPad() { return UiMetrics.PAD; }

    /** 是否绘制模式背景贴图与右下角水印（轻量模态弹窗可关闭）。 */
    protected boolean drawBackdrop() { return true; }

    /** 是否在标题栏显示返回父页面按钮。 */
    protected boolean showHeaderBack() { return parentScreen() != null; }

    /** 标题栏关闭按钮提示文本。 */
    protected String headerCloseTip() { return tr("common.close_panels"); }

    /** 点击标题栏关闭按钮的动作。 */
    protected void onHeaderClose() { closePanels(); }

    /** 画在控件之上的一层（悬浮预览等）。 */
    protected void drawOverlay(GuiGraphics gg, int mouseX, int mouseY) {
    }

    protected void resetDefaults() {}
    protected String resetTip() { return tr("common.reset"); }
    protected boolean showReset() { return true; }
    protected boolean canReset() { return true; }
    protected String resetLockReason() { return tr("common.mode_locked"); }
    protected Screen parentScreen() { return null; }
    protected int backgroundIcon() { return titleIcon(); }
    protected String backgroundMode() { return "world"; }
    protected int addHeaderTools(int nextX) { return nextX; }
    private int headerContentRight, headerContentLeft;
    private static final java.util.Map<String, ResourceLocation> BACKDROPS = new java.util.HashMap<>();

    /** 屏幕浮层安全区（用于下拉菜单、右键菜单、悬浮预览的边界夹紧）。 */
    protected UiRect safeViewport() {
        return UiRect.of(UiMetrics.OVERLAY_MARGIN, UiMetrics.OVERLAY_MARGIN,
                Math.max(0, this.width - 2 * UiMetrics.OVERLAY_MARGIN),
                Math.max(0, this.height - 2 * UiMetrics.OVERLAY_MARGIN));
    }

    /** Repeat at native resolution so short and wide dialogs have the same line weight. */
    protected void drawModeBackground(GuiGraphics gg) {
        if (!drawBackdrop()) return;
        if (UiStyle.orbit()) {
            UiStyle.grid(gg,left+4,top+23,panelW-8,panelH-27);
            return;
        }
        ResourceLocation backdrop = BACKDROPS.computeIfAbsent(backgroundMode(),
                key -> ResourceLocation.fromNamespaceAndPath("bustling", "textures/gui/background_" + key + ".png"));
        gg.setColor(1, 1, 1, 1);
        int w = panelW - 8, h = panelH - 27;
        for (int y = 0; y < h; y += FRAME_H) {
            for (int x = 0; x < w; x += FRAME_W) {
                gg.blit(backdrop, left + 4 + x, top + 23 + y, 0f, 0f,
                        Math.min(FRAME_W, w - x), Math.min(FRAME_H, h - y), FRAME_W, FRAME_H);
            }
        }
    }

    // —— 生命周期 ——

    @Override
    protected void init() {
        UiTheme.reloadIfChanged();
        this.accent = accentColor();
        UiStyle.load();
        this.panelRect = UiRect.fitCentered(nominalWidth(), nominalHeight(), this.width, this.height,
                outerMarginLeft(), outerMarginTop(), outerMarginRight(), outerMarginBottom());
        this.left = panelRect.x();
        this.top = panelRect.y();
        this.panelW = panelRect.w();
        this.panelH = panelRect.h();

        int inset = bannerInset();
        this.headerRect = UiRect.of(left + inset, top + inset,
                Math.max(0, panelW - 2 * inset), UiMetrics.BANNER_H);
        int bodyTopOffset = inset + UiMetrics.BANNER_H + 1;
        UiRect innerBody = UiRect.of(left, top + bodyTopOffset, panelW, Math.max(0, panelH - bodyTopOffset));
        int pad = bodyPad();
        this.bodyRect = innerBody.inset(pad, Math.min(pad, 6), pad, pad);

        this.buildWidgets();

        int closeX = left + panelW - 6 - HEADER_BUTTON_W;
        int headerStep = HEADER_BUTTON_W + HEADER_GAP;
        addHeaderButton(closeX, UiIcons.ACT_CLOSE, headerCloseTip(), this::onHeaderClose);
        int nextX = closeX - headerStep;
        headerReset = null;
        if (showReset()) {
            headerReset = addHeaderButton(nextX, UiIcons.ACT_RESET, resetTip(), this::requestReset);
            headerReset.lock(!canReset(), resetLockReason());
            nextX -= headerStep;
        }
        if (hasSettingsShortcut()) {
            addHeaderButton(nextX, UiIcons.WORLD_PANEL, tr("common.settings"), () -> {
                cancelFocusedValue();
                WorldScreen.open();
            });
            nextX -= headerStep;
        }
        nextX = addHeaderTools(nextX);
        if (showHeaderBack()) {
            addHeaderButton(nextX, UiIcons.NAV_LEFT, tr("common.back"), this::returnToParent);
            nextX -= headerStep;
        }
        headerContentRight = nextX + HEADER_BUTTON_W - 2;
        headerContentLeft = left + inset + 3;
        String light = tr("style.light"), dark = tr("style.dark");
        int segment = UiMetrics.styleWidth(headerContentRight-headerContentLeft,
                Math.max(font.width(light),font.width(dark)));
        if (segment > 0) {
            addRenderableWidget(new UiButton(headerContentLeft,top+5,segment,14,light,-1,
                    UiButton.Style.LIGHT,() -> UiStyle.select(true)).tip(tr("style.light_tip")));
            addRenderableWidget(new UiButton(headerContentLeft+segment+1,top+5,segment,14,dark,-1,
                    UiButton.Style.DARK,() -> UiStyle.select(false)).tip(tr("style.dark_tip")));
            headerContentLeft += segment*2+6;
        }
    }

    protected boolean hasSettingsShortcut() {
        return !(this instanceof WorldScreen);
    }

    protected final UiButton addHeaderButton(int x, int icon, String tip, UiButton.Press action) {
        return addRenderableWidget(new UiButton(x, top + 5, HEADER_BUTTON_W, HEADER_BUTTON_H, "", icon,
                UiButton.Style.BUTTON, true, false, action).accent(accent).tip(tip));
    }

    private void requestReset() {
        if (!canReset()) return;
        confirmAction(resetTip(), () -> {
            if (canReset()) resetDefaults();
        });
    }

    protected final void confirmAction(String action, Runnable confirmed) {
        cancelFocusedValue();
        Minecraft.getInstance().setScreen(new ResetConfirmationScreen(this, action, confirmed));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        UiTheme.reloadIfChanged();
        UiStyle.begin();
        try {
            renderPanel(gg,mouseX,mouseY,partialTick);
        } finally {
            UiStyle.end();
        }
    }

    private void renderPanel(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        this.accent = UiStyle.accent(accentColor());
        for (Renderable renderable : this.renderables) {
            if (renderable instanceof UiButton button) {
                button.accent(this.accent);
            }
        }
        if (headerReset != null) headerReset.lock(!canReset(), resetLockReason());
        // 背景（模糊）只做一次：不能调用 super.render()，否则它会再次执行
        // renderBackground 的模糊 pass，把我们刚画好的面板糊掉。
        this.renderBackground(gg, mouseX, mouseY, partialTick);
        UiKit.panel(gg, left, top, panelW, panelH);
        drawModeBackground(gg);
        int inset = bannerInset();
        UiKit.banner(gg, left + inset, top + inset, panelW - 2 * inset, accent);
        drawTitleBar(gg);
        drawContent(gg, mouseX, mouseY, partialTick);
        for (Renderable renderable : this.renderables) {
            renderable.render(gg, mouseX, mouseY, partialTick);
        }
        drawOverlay(gg, mouseX, mouseY);
        drawTooltips(gg, mouseX, mouseY);
    }

    protected void drawTitleBar(GuiGraphics gg) {
        int inset = bannerInset();
        int icon = titleIcon();
        int room = Math.max(0,headerContentRight-headerContentLeft);
        int iconWidth = icon >= 0 && room >= 60 ? 16 : 0;
        String title = UiKit.ellipsis(font,titleText(),room-iconWidth);
        int span = font.width(title) + iconWidth;
        int x = Math.max(headerContentLeft,Math.min(left+(panelW-span)/2,headerContentRight-span));
        if (iconWidth != 0) UiKit.icon(gg,icon,x,top+inset+3,accent);
        UiKit.text(gg,title,x+iconWidth,top+inset+(UiMetrics.BANNER_H-UiKit.FONT_H)/2,UiTheme.text);
    }

    protected void drawTooltips(GuiGraphics gg, int mouseX, int mouseY) {
        for (Renderable renderable : this.renderables) {
            if (!(renderable instanceof AbstractWidget widget)) {
                continue;
            }
            if (!widget.visible || mouseX < widget.getX() || mouseX >= widget.getX() + widget.getWidth()
                    || mouseY < widget.getY() || mouseY >= widget.getY() + widget.getHeight()) {
                continue;
            }
            String tip = null;
            if (widget instanceof UiButton button) {
                tip = button.tip();
            } else if (widget instanceof UiValue value) {
                tip = value.tip();
            }
            if (tip != null && !tip.isEmpty()) {
                // GUI 顶点缓冲按 RenderType 排序 flush：不先 flush 的话，
                // 提示框背景会排在此前文字之后被覆盖（被下层文字"穿透"）。
                gg.flush();
                UiKit.tooltip(gg, tip, mouseX, mouseY);
                return;
            }
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        // 点击空白处取消数值输入焦点
        if (button == 0) setFocused(null);
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this instanceof ToolScreen && ToolConfig.mode == ToolConfig.Mode.PATH && PathContinuation.shortcut(keyCode, modifiers)
                && !(getFocused() instanceof UiValue value && value.editing())) {
            PathContinuation.step(keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_Y);
            return true;
        }
        // Vanilla Screen handles Escape before dispatching to its focused child.
        if (keyCode == 256 && getFocused() instanceof UiValue value
                && value.keyPressed(keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    protected final void cancelFocusedValue() {
        if (getFocused() instanceof UiValue value) {
            value.cancelEdit();
            setFocused(null);
        }
    }

    @Override
    protected void removeWidget(GuiEventListener widget) {
        if (widget == getFocused()) cancelFocusedValue();
        super.removeWidget(widget);
    }

    @Override
    public void removed() {
        cancelFocusedValue();
        super.removed();
    }

    @Override
    public void onClose() {
        if (parentScreen() == null) closePanels();
        else returnToParent();
    }

    private void returnToParent() {
        cancelFocusedValue();
        Minecraft.getInstance().setScreen(parentScreen());
    }

    protected final void closePanels() {
        cancelFocusedValue();
        setFocused(null);
        super.onClose();
    }

    /** 面板内的相对坐标。 */
    protected int px(int x) {
        return left + x;
    }

    protected int py(int y) {
        return top + y;
    }
}
