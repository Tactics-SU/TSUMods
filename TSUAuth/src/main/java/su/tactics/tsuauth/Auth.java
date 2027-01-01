package su.tactics.tsuauth;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.rcon.RconConsoleSource;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.*;
import su.tactics.tsuauth.mixin.SourceAccessor;
import java.io.IOException;
import java.util.*;

@Mod("tsuauth")
public final class Auth {
    private static Registry registry;
    private static java.security.KeyPair host;
    public static java.security.PublicKey identity(){return host.getPublic();}
    public static byte[] prove(String name,byte[] server,byte[] client) throws java.security.GeneralSecurityException {
        return Exchange.serverProof(host,name,server,client);
    }
    private static final Map<Connection,String> admitted=new WeakHashMap<>();
    public static boolean required(MinecraftServer server){return server.isDedicatedServer() && !server.usesAuthentication();}
    public static Registry db(){return Objects.requireNonNull(registry,"TSUAuth unavailable");}
    public static void admitted(Connection con,String name){admitted.put(con,name);}
    public static boolean allowed(Connection con,String name){return name.equals(admitted.get(con));}
    public static boolean whitelisted(MinecraftServer server, GameProfile profile) {
        var pl = server.getPlayerList(); return pl.isUsingWhitelist() && pl.getWhiteList().isWhiteListed(profile);
    }
    public Auth(){NeoForge.EVENT_BUS.addListener(Auth::start);NeoForge.EVENT_BUS.addListener(Auth::stop);NeoForge.EVENT_BUS.addListener(Auth::commands);}
    private static void start(ServerStartingEvent e){
        registry=null;admitted.clear();
        if(required(e.getServer()))try{
            host=HostKey.load(FMLPaths.GAMEDIR.get());
            var mode = ServerMode.load(FMLPaths.CONFIGDIR.get());
            registry=new Registry(e.getServer().getWorldPath(LevelResource.ROOT),mode);
        }catch(Exception ex){throw new IllegalStateException("TSUAuth: cannot load host key, policy or bindings; refusing unsafe startup",ex);}
    }
    private static void stop(ServerStoppedEvent e){host=null;registry=null;admitted.clear();}
    private static boolean localConsole(CommandSourceStack s){return s.getEntity()==null && ((SourceAccessor)(Object)s).tsu$source()==s.getServer();}
    private static boolean console(CommandSourceStack s){return localConsole(s) || (s.getEntity()==null && ((SourceAccessor)(Object)s).tsu$source() instanceof RconConsoleSource);}
    private static int fail(CommandSourceStack s,String text){s.sendFailure(Component.literal("TSUAuth: "+text));return 0;}
    private static int say(CommandSourceStack s,String text){s.sendSuccess(()->Component.literal("TSUAuth: "+text),false);return 1;}
    private static void commands(RegisterCommandsEvent e){
        var root=Commands.literal("tsuauth").requires(Auth::console);
        root.then(Commands.literal("info").executes(c->info(c.getSource())));
        root.then(Commands.literal("status").then(Commands.argument("name",StringArgumentType.word()).executes(c->status(c.getSource(),StringArgumentType.getString(c,"name")))));
        root.then(Commands.literal("approve").requires(Auth::console).then(Commands.argument("name",StringArgumentType.word()).then(Commands.argument("requestId",StringArgumentType.word()).executes(c->approve(c.getSource(),StringArgumentType.getString(c,"name"),StringArgumentType.getString(c,"requestId"))))));
        root.then(Commands.literal("reset").then(Commands.argument("name",StringArgumentType.word()).executes(c->reset(c.getSource(),StringArgumentType.getString(c,"name")))));
        e.getDispatcher().register(root);
    }
    private static int info(CommandSourceStack src){
        if(!console(src))return fail(src,"console/RCON only");
        if(registry==null)return say(src,"inactive (only dedicated offline servers are protected)");
        return say(src,"protocol=v2, host="+Exchange.fingerprint(identity())+", signature=Ed25519, mode="+db().mode.name().toLowerCase(Locale.ROOT)+", whitelist="+src.getServer().getPlayerList().isUsingWhitelist()+", bindings="+db().bindingCount()+", pending="+db().pendingCount(null));
    }
    private static int status(CommandSourceStack src,String n){
        if(!console(src))return fail(src,"console/RCON only");
        if(!Proof.validName(n)||registry==null)return fail(src,"invalid name or inactive");
        return say(src,n+": whitelisted="+whitelisted(src.getServer(),UUIDUtil.createOfflineProfile(n))+", bound="+db().bound(n)+", pending="+db().pendingCount(n));
    }
    private static int approve(CommandSourceStack src,String n,String id){
        if(!console(src))return fail(src,"approval requires the server console or RCON");
        if(!Proof.validName(n)||registry==null)return fail(src,"invalid name or inactive");
        try{
            if(!db().approve(n,id,name->whitelisted(src.getServer(),UUIDUtil.createOfflineProfile(name))))
                return fail(src,"not approved; check mode, exact name, active whitelist, and the unexpired request ID confirmed with the player out of band");
        }catch(IOException ex){return fail(src,"could not persist approval");}
        return say(src,n+" approved; the player must reconnect with the same key");
    }
    private static int reset(CommandSourceStack src,String n){
        if(!console(src))return fail(src,"console/RCON only");
        if(!Proof.validName(n)||registry==null)return fail(src,"invalid name or inactive");
        boolean found;try{found=db().reset(n);}catch(IOException ex){return fail(src,"could not persist reset");}
        var reason=Component.translatableWithFallback("tsuauth.disconnect.reset","TSUAuth: your administrator reset this name’s binding. Reconnect to enroll again.");
        var peers=new ArrayList<Connection>();admitted.forEach((con,name)->{if(n.equals(name))peers.add(con);});for(var con:peers){admitted.remove(con);con.disconnect(reason);}
        var player=src.getServer().getPlayerList().getPlayerByName(n);if(player!=null && player.getGameProfile().getName().equals(n))player.connection.disconnect(reason);
        if(!found)return fail(src,n+" had no binding or pending request (case-sensitive); in-flight proofs invalidated");
        return say(src,n+" reset; binding and pending requests cleared");
    }
}
