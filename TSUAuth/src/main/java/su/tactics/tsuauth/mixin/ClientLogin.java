package su.tactics.tsuauth.mixin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.*;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket;
import net.minecraft.network.protocol.cookie.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsuauth.*;
import java.util.*;

@Mixin(ClientHandshakePacketListenerImpl.class)
public abstract class ClientLogin {
    @Shadow @Final private Connection connection;
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private ServerData serverData;
    @Unique private boolean tsu$answered;
    // Connection.disconnect closes the channel before storing its reason. The render thread
    // can open the generic disconnect screen in between. Keep only this login’s local reason or pending ID.
    @Unique private volatile Component tsu$pendingReason;
    @Inject(method="handleDisconnect",at=@At("HEAD"))
    private void tsu$rememberPending(ClientboundLoginDisconnectPacket packet,CallbackInfo ci){
        Component reason=packet.getReason();
        if(tsu$answered && reason.getContents() instanceof TranslatableContents text
                && text.getKey().equals("tsuauth.disconnect.pending")) tsu$pendingReason=reason;
    }
    @ModifyVariable(method="onDisconnect",at=@At("HEAD"),argsOnly=true,ordinal=0)
    private DisconnectionDetails tsu$restorePending(DisconnectionDetails details){
        Component pending=tsu$pendingReason;
        if(pending!=null && details.reason().getContents() instanceof TranslatableContents text
                && text.getKey().equals("multiplayer.disconnect.generic"))
            return new DisconnectionDetails(pending,details.report(),details.bugReportLink());
        return details;
    }
    @Unique private ClientExchange tsu$exchange;
    @Unique private volatile KnownHosts.Change tsu$change;

    @Inject(method="onDisconnect",at=@At("TAIL"))
    private void tsu$warn(DisconnectionDetails details,CallbackInfo ci){
        var change=tsu$change;
        if(change!=null)su.tactics.tsuauth.client.HostPrompt.show(minecraft,change);
    }

    @Unique private void tsu$fail(String code) {
        tsu$pendingReason=Component.translatable("tsuauth.host."+code);
        connection.disconnect(tsu$pendingReason);
    }

    @Inject(method="handleGameProfile",at=@At("HEAD"),cancellable=true)
    private void tsu$requireProof(net.minecraft.network.protocol.login.ClientboundGameProfilePacket packet,CallbackInfo ci){
        if(serverData==null || tsu$answered)return;
        try {
            var profile=minecraft.gameDirectory.toPath();
            if(tsu$exchange==null && !KnownHosts.requiresProof(profile,serverData.ip))return;
        }catch(Exception invalid){ci.cancel();tsu$fail("error");return;}
        ci.cancel();tsu$fail("missing");
    }

    @Inject(method="handleRequestCookie",at=@At("HEAD"),cancellable=true)
    private void tsu$prove(ClientboundCookieRequestPacket p,CallbackInfo ci){
        if(!p.key().getNamespace().equals("tsuauth"))return;
        ci.cancel();
        try {
            String path=p.key().getPath();
            if(tsu$answered || serverData==null)throw new IllegalArgumentException();
            if(tsu$exchange==null){
                if(!path.startsWith("v2/hello/")){tsu$fail("version");return;}
                tsu$exchange=new ClientExchange(minecraft.gameDirectory.toPath(),serverData.ip,minecraft.getUser().getName());
                connection.send(new ServerboundCookieResponsePacket(p.key(),tsu$exchange.hello(path)));
                return;
            }
            byte[] answer=tsu$exchange.answer(path);
            if(answer==null){tsu$change=tsu$exchange.change();tsu$fail("title");return;}
            tsu$answered=true;
            connection.send(new ServerboundCookieResponsePacket(p.key(),answer));
        }catch(Exception invalid){tsu$fail("error");}
    }
}
