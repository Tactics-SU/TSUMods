package su.tactics.tsupollution.observe;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import su.tactics.tsupollution.Emission;
import static su.tactics.tsupollution.observe.Meter.Source.*;

/** Explicit process families; never infer consumption from an arbitrary energy capability. */
public final class Sources {
    private static final Emission SMELT_RATE=new Emission(Emission.Channel.PROCESS,1,1200);
    // Per 50 J/t for Mekanism and 8 EU/t for MI/EI. Ratios cancel any common FE conversion.
    private static final Emission MEK_RATE=new Emission(Emission.Channel.PROCESS,6,50*1200);
    private static final Emission EU_RATE=new Emission(Emission.Channel.PROCESS,6,8*1200);
    private Sources() {}
    public static void smelt(ServerLevel level,BlockPos pos,String recipe) {
        double factor=switch(recipe) {
            case "minecraft:iron_ingot_from_smelting_raw_iron", "minecraft:copper_ingot_from_smelting_raw_copper",
                 "minecraft:gold_ingot_from_smelting_raw_gold" -> 2;
            case "minecraft:baked_potato", "minecraft:cooked_beef" -> 0;
            default -> 1;
        };
        Observe.emit(level,pos,SMELT,SMELT_RATE.dose(1,factor),1,"minecraft:furnace",recipe);
    }
    public static void joules(BlockEntity owner,long amount) {
        if(amount<=0 || !(owner.getLevel() instanceof ServerLevel level))return;
        var id=BuiltInRegistries.BLOCK.getKey(owner.getBlockState().getBlock());
        if(!id.getNamespace().equals("mekanism"))return;
        double factor=switch(id.getPath()) {
            case "chemical_dissolution_chamber", "chemical_injection_chamber", "chemical_infuser", "chemical_oxidizer",
                 "chemical_washer", "chemical_crystallizer", "pressurized_reaction_chamber" -> 1.5;
            case "crusher", "enrichment_chamber", "energized_smelter", "metallurgic_infuser", "purification_chamber",
                 "precision_sawmill", "osmium_compressor", "combiner" -> 1;
            default -> id.getPath().endsWith("_factory") ? 1 : 0;
        };
        if(factor!=0)Observe.emit(level,owner.getBlockPos(),MEK,MEK_RATE.dose(amount,factor),amount,id,null);
    }
    public static void eu(BlockEntity owner,long amount,Object activeRecipe) {
        if(amount<=0 || !(owner.getLevel() instanceof ServerLevel level))return;
        var id=BuiltInRegistries.BLOCK.getKey(owner.getBlockState().getBlock());
        var recipe=activeRecipe instanceof net.minecraft.world.item.crafting.RecipeHolder<?> holder ? holder.id() : null;
        switch(id.getNamespace()) {
            case "modern_industrialization" -> {
                double factor=switch(id.getPath()) {
                    case "chemical_reactor", "distillery", "distillation_tower", "electrolyzer" -> 1.5;
                    case "electric_furnace", "electric_macerator", "electric_compressor", "electric_cutting_machine",
                         "electric_mixer", "electric_packer", "electric_unpacker", "electric_wiremill", "centrifuge",
                         "assembler", "electric_blast_furnace", "polarizer", "vacuum_freezer" -> 1;
                    default -> 0;
                };
                if(factor!=0)Observe.emit(level,owner.getBlockPos(),MI,EU_RATE.dose(amount,factor),amount,id,recipe);
            }
            case "extended_industrialization" -> {
                switch(id.getPath()) {
                    case "electric_alloy_smelter", "electric_bending_machine", "electric_canning_machine", "electric_brewery",
                         "processing_array", "large_electric_furnace", "large_electric_macerator" ->
                        Observe.emit(level,owner.getBlockPos(),EI,EU_RATE.dose(amount,1),amount,id,recipe);
                }
            }
        }
    }
}
