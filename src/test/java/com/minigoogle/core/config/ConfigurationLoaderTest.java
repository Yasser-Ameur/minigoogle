package com.minigoogle.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigurationLoaderTest {

    private static final Map<String, String> ENV =
            Map.of("MINIGOGLE_API_KEY", "a-key-of-sixteen-plus", "MINIGOGLE_NODE_PORT", "9191");

    @TempDir
    Path dir;

    @Test
    void environmentAppliesWithoutAConfigFile() {
        Configuration config = ConfigurationLoader.load(dir.resolve("missing.yaml").toString(), ENV);

        assertEquals("a-key-of-sixteen-plus", config.get("security.apiKey", ""));
        assertEquals(9191, config.getInt("server.port", 0));
        assertEquals("STANDALONE", config.get("node.type", ""));
    }

    @Test
    void environmentWinsOverTheFileAndTheFileOverDefaults() throws IOException {
        Path file = dir.resolve("application.yaml");
        Files.writeString(file, "server:\n  port: 7070\nsearch:\n  topK: 7\n");

        Configuration config = ConfigurationLoader.load(file.toString(), ENV);

        assertEquals(9191, config.getInt("server.port", 0));
        assertEquals(7, config.getInt("search.topK", 0));
        assertEquals("100", config.get("search.maxResults", ""));
    }
}
