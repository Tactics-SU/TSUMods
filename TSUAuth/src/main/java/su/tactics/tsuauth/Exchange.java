package su.tactics.tsuauth;

import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/** v2: two independent fresh nonces. Separate signature domains for the two roles. */
public final class Exchange {
    private Exchange() {}

    public static String fingerprint(PublicKey key) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getEncoded()));
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private static byte[] message(String role, String name, byte[] server, byte[] client, byte[] host)
            throws GeneralSecurityException {
        if (!Proof.validName(name) || server.length != Proof.NONCE || client.length != Proof.NONCE ||
                host.length != Proof.PUBLIC) throw new SignatureException("invalid exchange");
        var hash = MessageDigest.getInstance("SHA-256");
        hash.update(("TSUAuth/login/v2/" + role + "\0" + name + "\0").getBytes(StandardCharsets.US_ASCII));
        hash.update(server);
        hash.update(client);
        return hash.digest(host);
    }

    public static byte[] serverProof(KeyPair key, String name, byte[] server, byte[] client)
            throws GeneralSecurityException {
        return Proof.signV2(key, message("server", name, server, client, key.getPublic().getEncoded()));
    }

    public static PublicKey verifyServer(String name, byte[] server, byte[] client, byte[] proof)
            throws GeneralSecurityException {
        if (proof.length != Proof.RESPONSE) throw new SignatureException("invalid server proof");
        byte[] host = java.util.Arrays.copyOf(proof, Proof.PUBLIC);
        return Proof.decode(Proof.verifyV2(message("server", name, server, client, host), proof));
    }

    public static byte[] challenge(String name, byte[] server, byte[] client, PublicKey host)
            throws GeneralSecurityException {
        return message("player", name, server, client, host.getEncoded());
    }
}
