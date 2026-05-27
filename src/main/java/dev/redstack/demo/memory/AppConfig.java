package dev.redstack.demo.memory;

import java.util.Map;

record AppConfig(
        String openAiApiKey,
        String chatModel,
        String embeddingModel,
        String jdbcUrl,
        String oracleUser,
        String oraclePassword,
        String tenantId,
        String userId,
        String sessionId,
        String question
) {

    static AppConfig fromEnvironment() {
        Map<String, String> env = System.getenv();
        return new AppConfig(
                required(env, "OPENAI_API_KEY"),
                optional(env, "OPENAI_CHAT_MODEL", "gpt-4o-mini"),
                optional(env, "OPENAI_EMBEDDING_MODEL", "text-embedding-3-small"),
                optional(env, "ORACLE_JDBC_URL", "jdbc:oracle:thin:@localhost:1521/FREEPDB1"),
                optional(env, "ORACLE_USER", "MEMORY_APP"),
                optional(env, "ORACLE_PASSWORD", "Memory_App_4U"),
                optional(env, "MEMORY_TENANT_ID", "redstack-demo"),
                optional(env, "MEMORY_USER_ID", "traveler-001"),
                optional(env, "MEMORY_SESSION_ID", "paris-weekend"),
                optional(env, "MEMORY_QUESTION", "What should I do on my first weekend in Paris?")
        );
    }

    private static String required(Map<String, String> env, String key) {
        String value = env.get(key);
        if (value == null || value.isBlank() || value.equals("sk-...")) {
            throw new IllegalStateException("Set " + key + " before running the demo.");
        }
        return value;
    }

    private static String optional(Map<String, String> env, String key, String fallback) {
        String value = env.get(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
