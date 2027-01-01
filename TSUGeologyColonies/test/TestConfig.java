package net.neoforged.fml.config;

import com.electronwill.nightconfig.core.CommentedConfig;

// Use the actual package-private FML record in offline tests only.
public final class TestConfig {
    public static IConfigSpec.ILoadedConfig wrap(CommentedConfig config) {
        return new LoadedConfig(config,null,null);
    }
}
