package su.tactics.tsuauth.mixin;
import com.mojang.authlib.GameProfile;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.cookie.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsuauth.*;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicReference;

@Mixin(ServerLoginPacketListenerImpl.class)
public abstract class LoginGate {
    @Shadow @Final private MinecraftServer server;
    @Shadow @Final private Connection connection;
    @Shadow public abstract void disconnect(Component reason);
    @Unique private volatile ResourceLocation tsu$query;
    @Unique private byte[] tsu$challenge;
    @Unique private static final byte[] tsu$missing = new byte[0]; // vanilla replied without this cookie
    @Unique private final AtomicReference<byte[]> tsu$answer=new AtomicReference<>();
    @Unique private long tsu$gen;
    @Unique private byte[] tsu$nonce;
    @Unique private boolean tsu$closed;
    // On the server thread, before vanilla asks any incumbent connection to leave.
    @Inject(method="verifyLoginAndFinishConnectionSetup",at=@At("HEAD"),cancellable=true)
    private void tsu$verify(GameProfile profile,CallbackInfo ci){
        if(!Auth.required(server))return;
        if(tsu$closed || !connection.isConnected()){ci.cancel();return;}
        try {
            if(tsu$query==null){
                var pl=server.getPlayerList();var why=pl.canPlayerLogin(connection.getRemoteAddress(),profile);
                if(why!=null || !Proof.validName(profile.getName()) || !Auth.whitelisted(server,profile)){tsu$closed=true;ci.cancel();disconnect(why!=null?why:tsu$rejected());return;}
                tsu$nonce=Proof.nonce();tsu$gen=Auth.db().generation(profile.getName());tsu$query=ResourceLocation.fromNamespaceAndPath("tsuauth","v2/hello/"+HexFormat.of().formatHex(tsu$nonce));connection.send(new ClientboundCookieRequestPacket(tsu$query));ci.cancel();return;
            }
            var answer=tsu$answer.get();if(answer==null){ci.cancel();return;}
            tsu$closed=true;
            var why=server.getPlayerList().canPlayerLogin(connection.getRemoteAddress(),profile);
            if(why!=null || !Auth.whitelisted(server,profile)){ci.cancel();disconnect(why!=null?why:tsu$rejected());return;}
            if(answer==tsu$missing){ci.cancel();disconnect(Component.translatableWithFallback("tsuauth.disconnect.missing_mod","TSUAuth is required. Install TSUAuth 0.3.0 on both sides and reconnect."));return;}
            String name=profile.getName();
            if(tsu$challenge==null){
                if(answer.length!=Proof.NONCE){ci.cancel();disconnect(tsu$rejected());return;}
                byte[] proof=Auth.prove(name,tsu$nonce,answer);
                tsu$challenge=Exchange.challenge(name,tsu$nonce,answer,Auth.identity());
                tsu$query=ResourceLocation.fromNamespaceAndPath("tsuauth","v2/host/"+HexFormat.of().formatHex(proof));
                tsu$answer.set(null);
                tsu$closed=false;
                connection.send(new ClientboundCookieRequestPacket(tsu$query));
                ci.cancel();return;
            }
            var result=Auth.db().checkV2(name,tsu$challenge,answer,tsu$gen);
            if(result.decision()==Registry.Decision.ADMITTED){Auth.admitted(connection,profile.getName());return;}
            ci.cancel();
            if(result.decision()==Registry.Decision.PENDING)disconnect(Component.translatableWithFallback("tsuauth.disconnect.pending","TSUAuth: awaiting approval for %s. Confirm request ID %s with your admin through a trusted separate channel within 10 minutes of the first request, then reconnect.",profile.getName(),result.requestId()));
            else disconnect(tsu$rejected());
        }catch(Exception ex){ci.cancel();tsu$closed=true;disconnect(tsu$rejected());}
    }
    @Unique private static Component tsu$rejected(){return Component.translatableWithFallback("tsuauth.disconnect.rejected","TSUAuth: login rejected. Check your profile and client mod; if you changed devices, contact your admin.");}
    @Inject(method="handleCookieResponse",at=@At("HEAD"),cancellable=true)
    private void tsu$receive(ServerboundCookieResponsePacket p,CallbackInfo ci){
        if(tsu$query==null || !tsu$query.equals(p.key()))return;ci.cancel();byte[] b=p.payload();tsu$answer.compareAndSet(null,b==null?tsu$missing:(b.length==Proof.RESPONSE||b.length==Proof.NONCE?b.clone():new byte[0]));
    }
}
