package su.tactics.tsuunifiedfluids.network;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** Local, immutable effective aliases. Resource ids cannot contain spaces, so row fields are unambiguous. */
public final class AliasSnapshot {
    static final int MAX_DETAIL = 240;
    private final List<String> rows;
    private final List<String> prefixHashes;

    public AliasSnapshot(List<String> verifiedRows) {
        rows = verifiedRows.stream().sorted().toList();
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        // H(0) = H(domain); H(i+1) = H(32-byte H(i) || UTF-8 row i).
        // Precompute once so even a late difference takes only logarithmic, constant-size probes.
        byte[] hash = sha.digest("tsuunifiedfluids:effective_aliases/v1".getBytes(StandardCharsets.UTF_8));
        prefixHashes = new ArrayList<>(rows.size() + 1);
        prefixHashes.add(HexFormat.of().formatHex(hash));
        for (String row : rows) {
            sha.update(hash);
            hash = sha.digest(row.getBytes(StandardCharsets.UTF_8));
            prefixHashes.add(HexFormat.of().formatHex(hash));
        }
    }

    public int size() {
        return rows.size();
    }

    public String fingerprint() {
        return prefixHash(size());
    }

    String prefixHash(int count) {
        return prefixHashes.get(count);
    }

    String describe(int index) {
        if (index == rows.size()) return "<end>";
        String row = rows.get(index);
        return row.length() <= MAX_DETAIL ? row : row.substring(0, MAX_DETAIL - 3) + "...";
    }
}
