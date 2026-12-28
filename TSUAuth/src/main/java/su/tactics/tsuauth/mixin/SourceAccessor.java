package su.tactics.tsuauth.mixin;
import net.minecraft.commands.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(CommandSourceStack.class)
public interface SourceAccessor {@Accessor("source") CommandSource tsu$source();}
