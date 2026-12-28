package dk.blueprint;

import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.SignText;

import java.util.function.Consumer;

/** Только цвет и свечение, без произвольного NBT и событий текста. */
record SignFinish(DyeColor color, boolean glowing) {
    static final SignFinish PLAIN = new SignFinish(DyeColor.BLACK, false);

    static SignFinish of(SignText text) {
        return new SignFinish(text.getColor(), text.hasGlowingText());
    }

    int encode() {
        return color.getId() | (glowing ? 16 : 0);
    }

    static SignFinish decode(int flags) throws java.io.IOException {
        if (flags < 0 || flags > 31) throw new java.io.IOException("Invalid sign finish");
        return new SignFinish(DyeColor.byId(flags & 15), (flags & 16) != 0);
    }

    void items(Consumer<Item> add) {
        if (color != DyeColor.BLACK) add.accept(DyeItem.byColor(color));
        if (glowing) add.accept(Items.GLOW_INK_SAC);
    }

    SignText apply(SignText text) {
        return text.setColor(color).setHasGlowingText(glowing);
    }
}
