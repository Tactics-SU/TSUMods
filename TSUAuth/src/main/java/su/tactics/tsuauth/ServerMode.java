package su.tactics.tsuauth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

public enum ServerMode {
    AUTOMATIC, APPROVAL;

    /** Missing on first startup is the only implicit default. Never overwrite an existing policy. */
    public static ServerMode load(Path configDir) throws IOException {
        Files.createDirectories(configDir);
        Path file = configDir.resolve("tsuauth-server.properties");
        try {
            Files.writeString(file, "# First binding only: automatic or approval. Restart after editing.\nmode=automatic\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (FileAlreadyExistsException existing) { /* read it below */ }
        ServerMode mode = null;
        for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) continue;
            String[] kv = line.split("=", 2);
            if (mode != null || kv.length != 2 || !kv[0].strip().equals("mode"))
                throw new IOException("Expected a single mode=automatic or mode=approval in " + file);
            mode = switch (kv[1].strip()) {
                case "automatic" -> AUTOMATIC;
                case "approval" -> APPROVAL;
                default -> throw new IOException("Invalid TSUAuth mode in " + file);
            };
        }
        if (mode == null) throw new IOException("Missing TSUAuth mode in " + file);
        return mode;
    }
}
