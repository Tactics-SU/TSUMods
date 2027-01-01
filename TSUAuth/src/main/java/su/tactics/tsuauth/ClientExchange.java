package su.tactics.tsuauth;

import java.nio.file.Path;
import java.util.HexFormat;

/** Single login attempt. Never select a player key until the host proof and local trust policy pass. */
public final class ClientExchange {
    private final Path profile;
    private final String address, name;
    private byte[] server, client;
    private boolean finished;
    private KnownHosts.Change change;

    public ClientExchange(Path profile, String address, String name) {
        this.profile = profile;
        this.address = address;
        this.name = name;
    }

    public KnownHosts.Change change() { return change; }

    public byte[] hello(String path) {
        if (finished || server != null || !path.matches("v2/hello/[0-9a-f]{64}"))
            throw new IllegalArgumentException("expected v2 hello");
        server = HexFormat.of().parseHex(path.substring("v2/hello/".length()));
        client = Proof.nonce();
        return client.clone();
    }

    /** Null means the caller must disconnect and offer a local confirmation, not send a proof. */
    public byte[] answer(String path) throws Exception {
        if (finished || server == null) throw new IllegalStateException();
        finished = true;
        if (!path.matches("v2/host/[0-9a-f]{" + (2 * Proof.RESPONSE) + "}")) throw new IllegalArgumentException();
        byte[] proof = HexFormat.of().parseHex(path.substring("v2/host/".length()));
        var host = Exchange.verifyServer(name, server, client, proof);
        var settings = ClientSettings.load(profile);
        change = KnownHosts.check(profile, address, Exchange.fingerprint(host), settings.checkHost());
        if (change != null) return null;
        var player = LocalKeys.get(profile, settings.actualRealmFor(address), settings.realmFor(address),
                name, settings.perServer());
        return Proof.signV2(player, Exchange.challenge(name, server, client, host));
    }
}
