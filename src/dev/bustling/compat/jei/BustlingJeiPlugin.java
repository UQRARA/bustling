package dev.bustling.compat.jei;

import dev.bustling.ToolItems.Kind;
import java.util.List;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.registration.IModIngredientRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

@JeiPlugin
public final class BustlingJeiPlugin implements IModPlugin {
    private static final IIngredientType<Kind> TOOLS = () -> Kind.class;
    private static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath("bustling", "tools");

    @Override public ResourceLocation getPluginUid() { return UID; }

    @Override public void registerIngredients(IModIngredientRegistration registration) {
        registration.register(TOOLS, List.of(Kind.values()), new ToolHelper(), new ToolRenderer(),
                StringRepresentable.fromEnum(Kind::values));
    }

    @Override public void registerRecipes(IRecipeRegistration registration) {
        for (Kind tool : Kind.values()) {
            String text = Component.translatable("tooltip.bustling." + tool.id + ".summary").getString();
            registration.addIngredientInfo(tool, TOOLS, Component.literal(text.replace("_", "")));
        }
    }

    private static final class ToolHelper implements IIngredientHelper<Kind> {
        @Override public IIngredientType<Kind> getIngredientType() { return TOOLS; }
        @Override public String getDisplayName(Kind tool) { return tool.stack().getHoverName().getString(); }
        @Override public String getUniqueId(Kind tool, UidContext context) { return getResourceLocation(tool).toString(); }
        @Override public ResourceLocation getResourceLocation(Kind tool) {
            return ResourceLocation.fromNamespaceAndPath("bustling", tool.id);
        }
        @Override public ItemStack getCheatItemStack(Kind tool) { return tool.stack(); }
        @Override public Kind copyIngredient(Kind tool) { return tool; }
        @Override public String getErrorInfo(Kind tool) { return String.valueOf(tool); }
    }

    private static final class ToolRenderer implements IIngredientRenderer<Kind> {
        @Override public void render(GuiGraphics graphics, Kind tool) {
            graphics.renderItem(tool.stack(), 0, 0);
        }

        @Override public List<Component> getTooltip(Kind tool, TooltipFlag flags) {
            Minecraft mc = Minecraft.getInstance();
            var context = mc.level == null ? Item.TooltipContext.EMPTY : Item.TooltipContext.of(mc.level);
            return tool.stack().getTooltipLines(context, mc.player, TooltipFlag.NORMAL);
        }
    }
}
