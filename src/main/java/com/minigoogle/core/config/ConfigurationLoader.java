package com.minigoogle.core.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public final class ConfigurationLoader {

    private static final Logger logger = LoggerFactory.getLogger(ConfigurationLoader.class);

    private ConfigurationLoader() {}

    public static Configuration load(String filePath) {
        return load(filePath, System.getenv());
    }

    static Configuration load(String filePath, Map<String, String> env) {
        // Precedence: environment > file > defaults. The environment counts even without a file:
        // it carries the API key.
        Configuration envOverDefaults = merge(fromEnvironment(env), withDefaults());
        Path path = Path.of(filePath);
        if (!Files.exists(path)) {
            logger.warn("Configuration file not found: {}, using environment and defaults", filePath);
            return envOverDefaults;
        }
        try {
            Map<String, String> fileProps = parseSimpleYaml(Files.readString(path));
            Configuration fileConfig = new Configuration(fileProps);
            return merge(fromEnvironment(env), merge(fileConfig, withDefaults()));
        } catch (IOException e) {
            logger.error("Failed to load configuration from {}: {}", filePath, e.getMessage());
            return envOverDefaults;
        }
    }

    public static Configuration fromEnvironmentVariables() {
        return fromEnvironment(System.getenv());
    }

    private static Configuration fromEnvironment(Map<String, String> env) {
        Map<String, String> props = new HashMap<>();
        putIfEnv(env, props, "MINIGOGLE_NODE_TYPE", "node.type");
        putIfEnv(env, props, "MINIGOGLE_NODE_PORT", "server.port");
        putIfEnv(env, props, "MINIGOGLE_NODE_HOST", "server.host");
        putIfEnv(env, props, "MINIGOGLE_NODE_ID", "cluster.nodeId");
        putIfEnv(env, props, "MINIGOGLE_INDEX_DIR", "indexing.indexDir");
        putIfEnv(env, props, "MINIGOGLE_CLUSTER_PEERS", "cluster.peers");
        putIfEnv(env, props, "MINIGOGLE_CLUSTER_PORT", "cluster.port");
        putIfEnv(env, props, "MINIGOGLE_CLUSTER_COORDINATOR_URL", "cluster.coordinatorUrl");
        putIfEnv(env, props, "MINIGOGLE_REPLICATION_FACTOR", "cluster.replicationFactor");
        putIfEnv(env, props, "MINIGOGLE_GOSSIP_DEAD_TIMEOUT_MS", "cluster.gossipDeadTimeoutMs");
        putIfEnv(env, props, "MINIGOGLE_LOG_LEVEL", "logging.level");
        putIfEnv(env, props, "MINIGOGLE_CLUSTER_SECRET", "cluster.secret");
        putIfEnv(env, props, "MINIGOGLE_API_KEY", "security.apiKey");
        putIfEnv(env, props, "MINIGOGLE_ADVERTISED_HOST", "cluster.advertisedHost");
        putIfEnv(env, props, "MINIGOGLE_MAX_THREADS", "server.maxThreads");
        putIfEnv(env, props, "MINIGOGLE_MAX_BODY_BYTES", "server.maxBodyBytes");
        putIfEnv(env, props, "MINIGOGLE_REQUEST_TIMEOUT_MS", "server.requestTimeoutMs");
        putIfEnv(env, props, "MINIGOGLE_SHUTDOWN_GRACE_MS", "server.shutdownGraceMs");
        putIfEnv(env, props, "MINIGOGLE_RATE_LIMIT_PER_SECOND", "server.rateLimit.perSecond");
        putIfEnv(env, props, "MINIGOGLE_RATE_LIMIT_BURST", "server.rateLimit.burst");
        putIfEnv(env, props, "MINIGOGLE_CORS_ORIGINS", "server.cors.origins");
        // Unprefixed aliases. Container orchestrators set plain names, and
        // docker-compose already did so for CLUSTER_PEERS while only the
        // MINIGOGLE_-prefixed key was read - so the peer list was silently
        // ignored and every container started as an isolated single node.
        putIfEnv(env, props, "NODE_TYPE", "node.type");
        putIfEnv(env, props, "NODE_PORT", "server.port");
        putIfEnv(env, props, "NODE_ID", "cluster.nodeId");
        putIfEnv(env, props, "CLUSTER_PEERS", "cluster.peers");
        putIfEnv(env, props, "CLUSTER_PORT", "cluster.port");
        putIfEnv(env, props, "CLUSTER_SECRET", "cluster.secret");
        putIfEnv(env, props, "ADVERTISED_HOST", "cluster.advertisedHost");
        putIfEnv(env, props, "INDEX_DIR", "indexing.indexDir");
        return new Configuration(props);
    }

    public static Configuration withDefaults() {
        Map<String, String> defaults = new HashMap<>();
        defaults.put("node.type", "STANDALONE");
        defaults.put("server.port", "8080");
        defaults.put("server.host", "0.0.0.0");
        defaults.put("cluster.replicationFactor", "3");
        defaults.put("cluster.nodeTimeout", "30000");
        defaults.put("cluster.gossipInterval", "1000");
        defaults.put("cluster.gossipDeadTimeoutMs", "90000");
        defaults.put("cluster.port", "8081");
        defaults.put("cluster.advertisedHost", "localhost");
        defaults.put("crawler.workers", "32");
        defaults.put("crawler.maxDepth", "5");
        defaults.put("crawler.politenessDelay", "1000");
        defaults.put("search.topK", "20");
        defaults.put("search.maxResults", "100");
        defaults.put("search.timeoutMs", "5000");
        defaults.put("indexing.segmentSize", "10000");
        defaults.put("indexing.compactionThreshold", "5");
        defaults.put("ml.ltr.enabled", "true");
        defaults.put("ml.ltr.epochs", "3");
        defaults.put("ml.ltr.learningRate", "0.05");
        defaults.put("ml.click.enabled", "true");
        defaults.put("ml.click.trainAfterClicks", "25");
        defaults.put("logging.level", "INFO");
        defaults.put("logging.format", "json");
        return new Configuration(defaults);
    }

    private static void putIfEnv(Map<String, String> env, Map<String, String> props, String envKey, String propKey) {
        String val = env.get(envKey);
        if (val != null && !val.isBlank()) {
            props.put(propKey, val);
        }
    }

    private static Configuration merge(Configuration primary, Configuration fallback) {
        Map<String, String> merged = new HashMap<>(fallback.toMap());
        merged.putAll(primary.toMap());
        return new Configuration(merged);
    }

    static Map<String, String> parseSimpleYaml(String yaml) {
        Map<String, String> result = new HashMap<>();
        String currentSection = null;
        for (String line : yaml.split("\n")) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;

            int indent = line.length() - line.stripLeading().length();
            String stripped = trimmed;

            if (indent == 0 && stripped.endsWith(":")) {
                currentSection = stripped.substring(0, stripped.length() - 1).strip();
            } else if (indent > 0 && stripped.contains(":")) {
                int colonIdx = stripped.indexOf(':');
                String key = stripped.substring(0, colonIdx).strip();
                String value = stripped.substring(colonIdx + 1).strip();
                if (currentSection != null) {
                    key = currentSection + "." + key;
                }
                if (!value.isEmpty()) {
                    if ((value.startsWith("\"") && value.endsWith("\"")) ||
                        (value.startsWith("'") && value.endsWith("'"))) {
                        value = value.substring(1, value.length() - 1);
                    }
                    result.put(key, value);
                }
            }
        }
        return result;
    }
}
