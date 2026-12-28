import su.tactics.tsuauth.*;
import java.nio.file.*;
import java.util.Arrays;
import java.security.*;
public class AuthTest {
    static void ok(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]), world=Files.createDirectory(root.resolve("world")); String n="TsuAuthQA";
        var a=LocalKeys.get(root.resolve("A"),"qa",n);var b=LocalKeys.get(root.resolve("B"),"qa",n);
        ok(Arrays.equals(a.getPublic().getEncoded(),LocalKeys.get(root.resolve("A"),"qa",n).getPublic().getEncoded()));
        ok(Arrays.equals(a.getPublic().getEncoded(),LocalKeys.get(root.resolve("A"),"other",n).getPublic().getEncoded()));
        ok(!Arrays.equals(a.getPublic().getEncoded(),LocalKeys.get(root.resolve("A"),"new",n,true).getPublic().getEncoded()));
        var r=new Registry(world);byte[] c=Proof.nonce();ok(r.accept(n,c,Proof.sign(a,n,c),0));r=new Registry(world);
        c=Proof.nonce();ok(!r.accept(n,c,Proof.sign(b,n,c),0));ok(r.accept(n,c,Proof.sign(a,n,c),0));
        try{r.accept(n,Proof.nonce(),Proof.sign(a,n,c),0);throw new AssertionError();}catch(SignatureException expected){}
        ok(r.reset(n));ok(!r.accept(n,c,Proof.sign(b,n,c),0));c=Proof.nonce();ok(r.accept(n,c,Proof.sign(b,n,c),1));ok(!r.accept(n,c,Proof.sign(a,n,c),1));
        Files.writeString(world.resolve("tsuauth/bindings-v1.tsv"),"corrupted");try{new Registry(world);throw new AssertionError();}catch(java.io.IOException expected){}
        System.out.println("PASS: scoped persistent keys, TOFU, reload, mismatch, nonce, reset, corrupt registry");
    }
}
