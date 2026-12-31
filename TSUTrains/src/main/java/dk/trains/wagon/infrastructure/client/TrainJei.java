package dk.trains.wagon.infrastructure.client;

import dk.trains.readout.presentation.internal.client.WorksScreen;
import dk.trains.wagon.infrastructure.Assembly;
import dk.trains.wagon.infrastructure.CargoEngine;
import dk.trains.wagon.infrastructure.Livery;
import dk.trains.wagon.infrastructure.Stock;
import dk.trains.wagon.infrastructure.Works;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.crafting.SizedIngredient;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

@JeiPlugin
public final class TrainJei implements IModPlugin {
    static final RecipeType<Assembly> TYPE =
            RecipeType.create("tsutrains", "assembly", Assembly.class);

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("tsutrains", "workshop");
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        var icon =
                registration
                        .getJeiHelpers()
                        .getGuiHelper()
                        .createDrawableItemStack(Works.ITEM.get().getDefaultInstance());
        registration.addRecipeCategories(new Category(icon));
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addRecipeCatalyst(Works.ITEM.get(), TYPE);
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addRecipeClickArea(WorksScreen.class, 180, 149, 128, 13, TYPE);
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        var level = Objects.requireNonNull(Minecraft.getInstance().level);
        var manager = level.getRecipeManager();
        var recipes = new java.util.ArrayList<Assembly>();
        for (Stock stock : Stock.values()) {
            if (!stock.available()) {
                continue;
            }
            for (String prefix :
                    stock.cargo() ? java.util.List.of("", "straight/") : java.util.List.of("")) {
                var id = ResourceLocation.fromNamespaceAndPath("tsutrains", prefix + stock.id);
                var holder = manager.byKey(id).orElse(null);
                if (holder != null
                        && holder.value() instanceof Assembly recipe
                        && Works.stock(recipe.result()) == stock
                        && recipe.areas().size() == Livery.channels(stock)) {
                    recipes.add(recipe);
                }
            }
        }
        registration.addRecipes(TYPE, recipes);
    }

    private record Category(IDrawable icon) implements IRecipeCategory<Assembly> {
        @Override
        public RecipeType<Assembly> getRecipeType() {
            return TYPE;
        }

        @Override
        public Component getTitle() {
            return text("title");
        }

        @Override
        public IDrawable getIcon() {
            return icon;
        }

        @Override
        public int getWidth() {
            return 168;
        }

        @Override
        public int getHeight() {
            return 121;
        }

        @Override
        public ResourceLocation getRegistryName(Assembly recipe) {
            return ResourceLocation.fromNamespaceAndPath(
                    "tsutrains",
                    (CargoEngine.straight(recipe.result()) ? "straight/" : "")
                            + Works.stock(recipe.result()).id);
        }

        private static Component text(String key) {
            return Component.translatable("tsutrains.jei." + key);
        }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, Assembly recipe, IFocusGroup focuses) {
            addRow(builder, recipe.parts(), 65, false);
            addRow(builder, recipe.dyes(null, Livery.FACTORY), 102, true);
            builder.addOutputSlot(143, 17)
                    .setOutputSlotBackground()
                    .addItemStack(recipe.result().copy());
        }

        private static void addRow(
                IRecipeLayoutBuilder builder, List<SizedIngredient> row, int y, boolean paint) {
            for (int i = 0; i < row.size(); i++) {
                var part = row.get(i);
                var options =
                        Arrays.stream(part.ingredient().getItems())
                                .map(s -> s.copyWithCount(part.count()))
                                .toList();
                builder.addInputSlot(4 + i * (paint ? 23 : 18), y)
                        .setStandardSlotBackground()
                        .addItemStacks(options)
                        .addRichTooltipCallback(
                                (slot, tip) -> {
                                    tip.add(
                                            Component.translatable(
                                                    "tsutrains.jei.count", part.count()));
                                    if (paint) {
                                        tip.add(text("hint"));
                                    }
                                });
            }
        }

        @Override
        public void draw(
                Assembly recipe, IRecipeSlotsView slots, GuiGraphics g, double mx, double my) {
            var font = Minecraft.getInstance().font;
            g.fill(0, 0, 168, 50, 0xff24343c);
            g.fill(2, 13, 130, 48, 0xffb7c8ce);
            String name = recipe.result().getHoverName().getString();
            float scale = Math.min(1f, 161f / Math.max(1, font.width(name)));
            g.pose().pushPose();
            g.pose().translate(4, 3, 0);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, name, 0, 0, 0xffffc366, false);
            g.pose().popPose();
            WorksScreen.preview(
                    g,
                    Works.stock(recipe.result()),
                    Livery.FACTORY,
                    false,
                    CargoEngine.straight(recipe.result()),
                    14,
                    13,
                    104,
                    35);
            g.drawString(font, text("parts"), 3, 53, 0xff343b40, false);
            g.drawString(font, text("factory"), 3, 89, 0xff343b40, false);
        }
    }
}
