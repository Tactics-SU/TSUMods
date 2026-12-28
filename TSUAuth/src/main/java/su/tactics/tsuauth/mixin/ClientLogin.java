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
    // can open the generic disconnect screen in between. Keep only this login's pending ID.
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
    @Inject(method="handleRequestCookie",at=@At("HEAD"),cancellable=true)
    private void tsu$prove(ClientboundCookieRequestPacket p,CallbackInfo ci){
        if(!p.key().getNamespace().equals("tsuauth"))return;ci.cancel();byte[] answer=null;
        try{String path=p.key().getPath();if(tsu$answered||serverData==null||!path.matches("v1/[0-9a-f]{64}"))throw new IllegalArgumentException();tsu$answered=true;
            var profile=minecraft.gameDirectory.toPath();var settings=ClientSettings.load(profile);
            String realm=settings.realmFor(serverData.ip); // locally selected address, never a packet-supplied alias
            String name=minecraft.getUser().getName();var kp=LocalKeys.get(profile,settings.actualRealmFor(serverData.ip),realm,name,settings.perServer());answer=Proof.sign(kp,name,HexFormat.of().parseHex(path.substring(3)));
        }catch(Exception ex){/* No key material, paths or proof bytes in logs. */}
        connection.send(new ServerboundCookieResponsePacket(p.key(),answer));
    }
}
