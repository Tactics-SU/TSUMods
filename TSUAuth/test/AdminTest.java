import su.tactics.tsuauth.*;
import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.util.Comparator;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import static su.tactics.tsuauth.Registry.Decision.*;

/** Standalone, no Minecraft dependencies; creates only disposable fixtures. */
public class AdminTest {
    private static void ok(boolean b, String what) { if (!b) throw new AssertionError(what); }
    private static Registry.Result login(Registry r, String name, KeyPair key) throws Exception {
        byte[] nonce = Proof.nonce(); return r.check(name, nonce, Proof.sign(key,name,nonce), r.generation(name));
    }
    public static void main(String[] args) throws Exception {
        var root = args.length == 0 ? Files.createTempDirectory("tsuauth-admin-") : Files.createTempDirectory(Path.of(args[0]), "tsuauth-admin-");
        try { test(root); } finally {
            try (var paths = Files.walk(root)) { for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path); }
        }
        System.out.println("PASS: policy config, exact approval, whitelist, expiry/caps, reset/restart and v1 bindings");
    }
    private static void test(Path root) throws Exception {
        var dir = root.resolve("config"); var file = dir.resolve("tsuauth-server.properties");
        ok(ServerMode.load(dir) == ServerMode.AUTOMATIC && Files.exists(file), "default config");
        for (var bad : new String[]{"", "# empty", "mode=", "mode=aproval", "other=approval", "mode=approval\nmode=automatic"}) {
            Files.writeString(file,bad);
            try { ServerMode.load(dir); throw new AssertionError("accepted: " + bad); } catch (IOException expected) {}
            ok(Files.readString(file).equals(bad), "existing config overwritten");
        }
        Files.writeString(file,"# operator policy\nmode = approval\n");
        var mode = ServerMode.load(dir); ok(mode == ServerMode.APPROVAL,"read policy");
        var world = Files.createDirectory(root.resolve("world")); var clock = new AtomicLong();
        var r = new Registry(world, mode, clock::get); var keys = KeyPairGenerator.getInstance("Ed25519");
        var a = keys.generateKeyPair(); var b = keys.generateKeyPair(); String n = "Nick";
        try { r.check(n,Proof.nonce(),Proof.sign(a,n,Proof.nonce()),0); throw new AssertionError("bad signature"); }
        catch (SignatureException expected) {}
        ok(r.pendingCount(null)==0,"invalid proof created request");
        var p = login(r,n,a); var q = login(r,n,b);
        ok(p.decision()==PENDING && q.decision()==PENDING && !p.requestId().equals(q.requestId()),"requests per key");
        ok(p.equals(login(r,n,a)) && r.pendingCount(n)==2 && !r.bound(n),"retry stable and not bound");
        ok(!r.approve("nick",p.requestId(),s->true) && !r.approve(n,"missing",s->true) && !r.approve(n,p.requestId(),s->false),"wrong case/ID/whitelist");
        ok(r.approve(n,q.requestId(),n::equals) && !r.approve(n,p.requestId(),s->true),"only selected key approved");
        ok(r.pendingCount(n)==0 && login(r,n,a).decision()==REJECTED && login(r,n,b).decision()==ADMITTED,"competing request cannot bind");
        var transientId = login(r,"Other",a).requestId();
        r = new Registry(world, mode, clock::get);
        ok(!r.approve("Other",transientId,s->true) && login(r,n,b).decision()==ADMITTED,"reload bound but not pending");
        byte[] old = Proof.nonce(); long gen = r.generation(n); long otherGen = r.generation("Other");
        ok(r.reset(n) && r.check(n,old,Proof.sign(a,n,old),gen).decision()==REJECTED,"in-flight invalidated");
        ok(r.check("Other",old,Proof.sign(a,"Other",old),otherGen).decision()==PENDING,"unrelated in-flight login remains valid");
        r.reset("Other");
        p = login(r,n,a); ok(r.reset(n) && !r.approve(n,p.requestId(),s->true),"pending-only reset");
        p = login(r,n,a); clock.set(TimeUnit.MINUTES.toNanos(10)-1); ok(p.equals(login(r,n,a)),"live before deadline");
        clock.incrementAndGet(); ok(!r.approve(n,p.requestId(),s->true) && r.pendingCount(n)==0,"expiry not extended by retry");
        p = login(r,n,a); for (int i=1;i<4;i++) ok(login(r,n,keys.generateKeyPair()).decision()==PENDING,"per-name room");
        ok(login(r,n,keys.generateKeyPair()).decision()==REJECTED && p.equals(login(r,n,a)),"per-name cap no eviction");
        for (int i=4;i<128;i++) ok(login(r,"Other"+i,a).decision()==PENDING,"global room");
        ok(login(r,"Full",a).decision()==REJECTED && r.pendingCount(null)==128,"global cap");
        clock.addAndGet(TimeUnit.MINUTES.toNanos(10)); ok(login(r,"Full",a).decision()==PENDING && r.pendingCount(null)==1,"expired capacity reclaimed");
        r = new Registry(world, ServerMode.AUTOMATIC); ok(login(r,n,b).decision()==ADMITTED && login(r,n,a).decision()==REJECTED,"automatic first proof");
        r = new Registry(world, mode); ok(login(r,n,b).decision()==ADMITTED && r.bindingCount()==1,"v1 binding unchanged across modes");
    }
}
