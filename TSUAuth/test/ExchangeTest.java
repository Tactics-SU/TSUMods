import su.tactics.tsuauth.*;
import java.nio.file.*;
import java.security.*;

public class ExchangeTest {
    interface Attempt { void run() throws Exception; }
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    static void reject(Attempt attempt) throws Exception {
        try { attempt.run(); throw new AssertionError("expected rejection"); }
        catch (GeneralSecurityException | java.io.IOException expected) {}
    }
    public static void main(String[] args) throws Exception {
        var root = Files.createTempDirectory("exchange");
        var profile = Files.createDirectory(root.resolve("client"));
        var host = HostKey.load(root);
        check(host.getPublic().equals(HostKey.load(root).getPublic()));
        var other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var s = Proof.nonce();
        var c = Proof.nonce();
        String name = "Player";
        byte[] proof = Exchange.serverProof(host,name,s,c);
        var pub = Exchange.verifyServer(name,s,c,proof);
        check(host.getPublic().equals(pub));
        reject(() -> Exchange.verifyServer(name,s,Proof.nonce(),proof));
        reject(() -> Exchange.verifyServer(name,Proof.nonce(),c,proof));
        reject(() -> Exchange.verifyServer("player",s,c,proof));
        var player = LocalKeys.get(profile,"demo:main",name);
        var db = new Registry(root);
        check(db.accept(name,s,Proof.sign(player,name,s),0));
        var registry = new Registry(root);
        var challenge = Exchange.challenge(name,s,c,pub);
        var answer = Proof.signV2(player,challenge);
        check(registry.checkV2(name,challenge,answer,0).decision()==Registry.Decision.ADMITTED);
        check(registry.checkV2(name,challenge,Proof.signV2(other,challenge),0).decision()==Registry.Decision.REJECTED);
        reject(() -> registry.checkV2(name,challenge,proof,0));
        reject(() -> registry.checkV2(name,challenge,Proof.sign(player,name,challenge),0));
        reject(() -> registry.checkV2(name,Exchange.challenge(name,s,c,other.getPublic()),answer,0));
        reject(() -> registry.checkV2(name,Exchange.challenge(name,s,Proof.nonce(),pub),answer,0));
        check(registry.reset(name));
        check(registry.checkV2(name,challenge,answer,0).decision()==Registry.Decision.REJECTED);
        String addr="Play.Example", a=Exchange.fingerprint(pub), b=Exchange.fingerprint(other.getPublic());
        check(ClientSettings.load(profile).checkHost());
        ClientSettings.load(profile).withHostCheck(false).withPerServer(true).withAliases("lan.example = play.example").save(profile);
        check(!ClientSettings.load(profile).checkHost());
        check(KnownHosts.check(profile,addr,a,false)==null && !KnownHosts.requiresProof(profile,addr));
        ClientSettings.load(profile).withHostCheck(true).save(profile);
        check(KnownHosts.check(profile,addr,a,true)==null && KnownHosts.requiresProof(profile,addr));
        check(!KnownHosts.requiresProof(profile,"play.example:25566"));
        check(KnownHosts.check(profile,"play.example:25565",a,true)==null);
        var game = new ClientExchange(profile,addr,name);
        String hello = "v2/hello/" + java.util.HexFormat.of().formatHex(s);
        try { game.hello("v1/" + java.util.HexFormat.of().formatHex(s)); throw new AssertionError(); }
        catch (IllegalArgumentException expected) {}
        ClientSettings.load(profile).withHostCheck(true).save(profile);
        byte[] nonce = game.hello(hello);
        byte[] rotated = Exchange.serverProof(other,name,s,nonce);
        check(game.answer("v2/host/" + java.util.HexFormat.of().formatHex(rotated)) == null);
        check(game.change().offered().equals(b));
        ClientSettings.load(profile).withHostCheck(false).save(profile);
        check(!KnownHosts.requiresProof(profile,addr));
        var bad = new ClientExchange(profile,addr,name);
        bad.hello(hello);
        reject(() -> bad.answer("v2/host/" + java.util.HexFormat.of().formatHex(rotated)));
        var unchecked = new ClientExchange(profile,addr,name);
        byte[] nc = unchecked.hello(hello);
        var reply = unchecked.answer("v2/host/" + java.util.HexFormat.of().formatHex(Exchange.serverProof(other,name,s,nc)));
        check(registry.checkV2(name,Exchange.challenge(name,s,nc,other.getPublic()),reply,registry.generation(name))
                .decision()==Registry.Decision.ADMITTED);
        var file=profile.resolve(".tsuauth/known_hosts");
        var before=Files.readString(file);
        var change=KnownHosts.check(profile,addr,b,true);
        check(change.previous().equals(a) && change.offered().equals(b));
        check(KnownHosts.check(profile,addr,b,false)==null && before.equals(Files.readString(file)));
        var stale = KnownHosts.check(profile,addr,"0".repeat(64),true);
        KnownHosts.accept(change);
        reject(() -> KnownHosts.accept(stale));
        check(KnownHosts.check(profile,addr,b,true)==null);
        check(KnownHosts.check(profile,addr,a,true)!=null);
        Files.writeString(file,"bad");
        reject(() -> KnownHosts.check(profile,addr,a,true));
        Files.writeString(root.resolve(".tsuauth-server/host.key"),"bad");
        reject(() -> HostKey.load(root));
        System.out.println("PASS: v2, migration, reset, host persistence, rotation, disabled checks, damaged files");
    }
}
