package dk.trains;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("tsutrains")
@PrefixGameTestTemplate(false)
public class RecipeTests {
    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath("tsutrains",key);
    }

    private static void craft(GameTestHelper h, CraftingInput input, String path, Item expected) {
        var level = h.getLevel();
        var result = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,level);
        if (expected==null) {
            h.assertTrue(result.isEmpty(), "Unexpected recipe " + result);
            return;
        }
        var recipe = result.orElseThrow(() -> new IllegalStateException("Missing craft "+path));
        var output = recipe.value().assemble(input,level.registryAccess());
        h.assertTrue(recipe.id().equals(id(path)) && output.is(expected) && output.getCount()==1,
                "Wrong result for "+path+" from "+recipe.id());
        h.assertTrue(level.getServer().getAdvancements().get(id("recipes/"+path))!=null,"Missing unlock "+path);
    }

    @GameTest(template="empty")
    public static void workbench(GameTestHelper h) {
        var manager=h.getLevel().getRecipeManager();
        int base=0,painted=0;
        for(var holder:manager.getAllRecipesFor(RecipeType.CRAFTING)) {
            var key=holder.id();
            if(!key.getNamespace().equals("tsutrains") || key.getPath().startsWith("paint/"))continue;
            var input=new ArrayList<ItemStack>();
            for(var ingredient:holder.value().getIngredients()) {
                var options=ingredient.getItems();
                h.assertTrue(options.length>0,"Empty ingredient "+key);
                input.add(options[0].copy());
            }
            while(input.size()<9)input.add(ItemStack.EMPTY);
            var expected=BuiltInRegistries.ITEM.get(key);
            h.assertTrue(expected!=Items.AIR,"Invalid result "+key);
            craft(h,CraftingInput.of(3,3,input),key.getPath(),expected);
            base++;
        }
        var colors=Layout.SPEC.paintOrder();
        for(var stock:Stock.values()) {
            if(!stock.lowRoofSeries())continue;
            for(int i=0;i<colors.size();i++) {
                Item source=stock.paints.get(i).get();
                for(int j=0;j<colors.size();j++) {
                    var color=colors.get(j);
                    var dye=DyeItem.byColor(DyeColor.byName(color,DyeColor.CYAN));
                    var input=CraftingInput.of(2,1,List.of(dye.getDefaultInstance(),source.getDefaultInstance()));
                    craft(h,input,"paint/"+stock.id+"/"+color,i==j?null:stock.paints.get(j).get());
                    if(i!=j)painted++;
                }
                if(stock==Stock.COACH){
                    var recipe=manager.byKey(id(i==0?"tram":"tram_"+colors.get(i))).orElseThrow();
                    h.assertTrue(recipe.value().getIngredients().getFirst().test(source.getDefaultInstance()),"Coach colour "+i);
                }
            }
        }
        h.assertTrue(base==30 && painted==960,"Recipe coverage");
        System.out.println("WORKBENCH base="+base+" paint="+painted+" sameColour=64");
        h.succeed();
    }
}
