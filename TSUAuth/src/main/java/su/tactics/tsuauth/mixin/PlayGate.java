package su.tactics.tsuauth.mixin;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.network.CommonListenerCookie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsuauth.Auth;
@Mixin(PlayerList.class)
public class PlayGate {
    @Inject(method="placeNewPlayer",at=@At("HEAD"),cancellable=true)
    private void tsu$check(Connection c,ServerPlayer p,CommonListenerCookie cookie,CallbackInfo ci){if(Auth.required(p.server) && !Auth.allowed(c,p.getGameProfile().getName())){ci.cancel();c.disconnect(Component.translatableWithFallback("tsuauth.disconnect.session","TSUAuth: this session is no longer valid."));}}
}
