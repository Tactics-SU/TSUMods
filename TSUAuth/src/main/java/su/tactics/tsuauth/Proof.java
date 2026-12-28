package su.tactics.tsuauth;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;

/** Wire v1: fixed length RFC 8410 public key and Ed25519 signature. No passwords. */
public final class Proof {
    private Proof() {}
    public static final int PUBLIC = 44, NONCE = 32, RESPONSE = PUBLIC + 64;
    private static final SecureRandom RNG = new SecureRandom();
    public static byte[] nonce() { byte[] b=new byte[NONCE]; RNG.nextBytes(b); return b; }
    public static boolean validName(String s) { return s != null && s.matches("[A-Za-z0-9_]{1,16}"); }
    private static byte[] message(String name,byte[] nonce) {
        if (!validName(name) || nonce.length != NONCE) throw new IllegalArgumentException("invalid challenge");
        byte[] prefix=("Craftoria/TSUAuth/login/v1\0"+name+"\0").getBytes(StandardCharsets.US_ASCII);
        byte[] b=Arrays.copyOf(prefix,prefix.length+NONCE);System.arraycopy(nonce,0,b,prefix.length,NONCE);return b;
    }
    public static PublicKey decode(byte[] bytes) throws GeneralSecurityException {
        if(bytes.length!=PUBLIC) throw new InvalidKeyException("invalid key size");
        PublicKey k=KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(bytes));
        if(!Arrays.equals(k.getEncoded(),bytes)) throw new InvalidKeyException("noncanonical key");return k;
    }
    public static byte[] sign(KeyPair pair,String name,byte[] nonce) throws GeneralSecurityException {
        Signature s=Signature.getInstance("Ed25519");s.initSign(pair.getPrivate());s.update(message(name,nonce));byte[] sig=s.sign();
        byte[] b=Arrays.copyOf(pair.getPublic().getEncoded(),RESPONSE);System.arraycopy(sig,0,b,PUBLIC,sig.length);return b;
    }
    public static byte[] verify(String name,byte[] nonce,byte[] response) throws GeneralSecurityException {
        if(response==null || response.length!=RESPONSE) throw new SignatureException("wrong proof size");
        byte[] pk=Arrays.copyOf(response,PUBLIC);Signature s=Signature.getInstance("Ed25519");s.initVerify(decode(pk));s.update(message(name,nonce));
        if(!s.verify(response,PUBLIC,64)) throw new SignatureException("invalid proof");return pk;
    }
}
