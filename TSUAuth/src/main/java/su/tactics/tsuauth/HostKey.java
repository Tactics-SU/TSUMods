package su.tactics.tsuauth;

import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/** Dedicated instance secret, outside worlds and distributed configuration. */
public final class HostKey {
    private HostKey() {}

    public static KeyPair load(Path server) throws Exception {
        Path dir = server.resolve(".tsuauth-server");
        Path file = dir.resolve("host.key");
        if (Files.notExists(dir)) {
            Files.createDirectory(dir);
            var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
            var b64 = Base64.getEncoder();
            FilesSafe.put(file, (b64.encodeToString(pair.getPublic().getEncoded()) + "\n" +
                    b64.encodeToString(pair.getPrivate().getEncoded()) + "\n")
                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        }
        if (Files.size(file) > 512) throw new IOException("invalid host key");
        var lines = Files.readAllLines(file);
        if (lines.size() != 2) throw new IOException("invalid host key");
        var b64 = Base64.getDecoder();
        var pair = new KeyPair(Proof.decode(b64.decode(lines.get(0))),
                KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(b64.decode(lines.get(1)))));
        byte[] probe = Proof.nonce();
        Proof.verify("SelfTest", probe, Proof.sign(pair, "SelfTest", probe));
        return pair;
    }
}
