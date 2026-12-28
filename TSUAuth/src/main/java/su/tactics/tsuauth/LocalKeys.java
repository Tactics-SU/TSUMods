package su.tactics.tsuauth;

import java.io.IOException;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.*;

/** Keys never leave the profile. Small reference files pin existing choices across scope changes. */
public final class LocalKeys {
    private LocalKeys() {}
    private static String hash(String value) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }
    private static String ref(Path path) throws IOException {
        if (Files.notExists(path)) return null;
        if (Files.size(path)!=64) throw new IOException("invalid key reference");
        String id=Files.readString(path,StandardCharsets.US_ASCII);
        if (!id.matches("[0-9a-f]{64}")) throw new IOException("invalid key reference");
        return id;
    }
    private static void point(Path path,String id) throws IOException {
        FilesSafe.put(path,id.getBytes(StandardCharsets.US_ASCII));
    }
    private static KeyPair read(Path file) throws IOException,GeneralSecurityException {
        if(Files.size(file)>512) throw new IOException("invalid key file");
        var lines=Files.readAllLines(file,StandardCharsets.US_ASCII); if(lines.size()!=2) throw new IOException("invalid key file");
        var dec=Base64.getDecoder();
        return new KeyPair(Proof.decode(dec.decode(lines.get(0))),KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(dec.decode(lines.get(1)))));
    }
    private static void create(Path file) throws IOException,GeneralSecurityException {
        var pair=KeyPairGenerator.getInstance("Ed25519").generateKeyPair();var enc=Base64.getEncoder();
        FilesSafe.put(file,(enc.encodeToString(pair.getPublic().getEncoded())+"\n"+enc.encodeToString(pair.getPrivate().getEncoded())+"\n").getBytes(StandardCharsets.US_ASCII));
    }
    public static KeyPair get(Path profile,String realm,String name) throws IOException,GeneralSecurityException {return get(profile,realm,name,false);}
    public static KeyPair get(Path profile,String realm,String name,boolean perServer) throws IOException,GeneralSecurityException {return get(profile,realm,realm,name,perServer);}
    public static synchronized KeyPair get(Path profile,String actual,String realm,String name,boolean perServer) throws IOException,GeneralSecurityException {
        if(!Proof.validName(name)) throw new IOException("invalid player name");
        Path dir=profile.resolve(".tsuauth"); Files.createDirectories(dir);
        String raw=hash(actual+"\0"+name), canonical=hash(realm+"\0"+name);
        Path used=dir.resolve(raw+".use"), aliasUsed=dir.resolve(canonical+".use");
        Path scope=dir.resolve(perServer?"realm-"+hash(realm)+".ref":"profile.ref");
        // One process-wide lock and one file lock for the whole key-selection transaction.
        try(var channel=FileChannel.open(dir.resolve("selection.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);var lock=channel.lock()) {
            String previous=ref(used), aliasPrevious=used.equals(aliasUsed)?previous:ref(aliasUsed);
            String id=previous;
            if(id==null && Files.exists(dir.resolve(raw+".key"))) id=raw; // v0.1 per-name key
            if(id==null) id=aliasPrevious;
            if(id==null && Files.exists(dir.resolve(canonical+".key"))) id=canonical;
            String shared=ref(scope);
            if(id==null) id=shared;
            if(id==null) {
                id=hash("v2/"+UUID.randomUUID());create(dir.resolve(id+".key"));
            }
            KeyPair pair=read(dir.resolve(id+".key")); // missing or corrupt referenced key: do not silently replace it
            // Only a first selection may seed a scope. A pinned legacy key belongs to
            // this login, not to every new login after switching the scope setting.
            if(shared==null && previous==null && aliasPrevious==null) point(scope,id);
            if(previous==null) point(used,id);
            if(!used.equals(aliasUsed) && aliasPrevious==null && !Files.exists(dir.resolve(canonical+".key"))) point(aliasUsed,id);
            return pair;
        }
    }
}
