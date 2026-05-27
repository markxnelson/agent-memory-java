package dev.redstack.demo.memory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

final class MemoryDatabase {

    private final DataSource dataSource;

    MemoryDatabase(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    void ensureSchema() throws SQLException {
        createTableIfMissing("""
                CREATE TABLE IF NOT EXISTS agent_working_memory (
                  tenant_id        VARCHAR2(128) NOT NULL,
                  user_id          VARCHAR2(128) NOT NULL,
                  session_id       VARCHAR2(128) NOT NULL,
                  state_json       JSON NOT NULL,
                  updated_at       TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,
                  CONSTRAINT agent_working_memory_pk
                    PRIMARY KEY (tenant_id, user_id, session_id)
                )
                """);
        createTableIfMissing("""
                CREATE TABLE IF NOT EXISTS agent_episodes (
                  episode_id       VARCHAR2(128) PRIMARY KEY,
                  tenant_id        VARCHAR2(128) NOT NULL,
                  user_id          VARCHAR2(128) NOT NULL,
                  session_id       VARCHAR2(128) NOT NULL,
                  event_type       VARCHAR2(64) NOT NULL,
                  summary          VARCHAR2(4000) NOT NULL,
                  outcome          VARCHAR2(64),
                  event_json       JSON,
                  created_at       TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL
                )
                """);
        createTableIfMissing("""
                CREATE TABLE IF NOT EXISTS agent_procedures (
                  procedure_id     VARCHAR2(128) PRIMARY KEY,
                  tenant_id        VARCHAR2(128) NOT NULL,
                  task_key         VARCHAR2(128) NOT NULL,
                  title            VARCHAR2(500) NOT NULL,
                  procedure_text   CLOB NOT NULL,
                  version_no       NUMBER DEFAULT 1 NOT NULL,
                  success_count    NUMBER DEFAULT 0 NOT NULL,
                  failure_count    NUMBER DEFAULT 0 NOT NULL,
                  updated_at       TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,
                  CONSTRAINT agent_procedures_uk UNIQUE (tenant_id, task_key, version_no)
                )
                """);
        createTableIfMissing("""
                CREATE TABLE IF NOT EXISTS agent_memory_edges (
                  edge_id          VARCHAR2(128) PRIMARY KEY,
                  tenant_id        VARCHAR2(128) NOT NULL,
                  source_type      VARCHAR2(64) NOT NULL,
                  source_id        VARCHAR2(128) NOT NULL,
                  edge_type        VARCHAR2(64) NOT NULL,
                  target_type      VARCHAR2(64) NOT NULL,
                  target_id        VARCHAR2(128) NOT NULL,
                  weight           NUMBER,
                  created_at       TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL
                )
                """);
        createTableIfMissing("""
                CREATE TABLE IF NOT EXISTS agent_entities (
                  entity_id       VARCHAR2(128) PRIMARY KEY,
                  tenant_id       VARCHAR2(128) NOT NULL,
                  entity_type     VARCHAR2(64) NOT NULL,
                  name            VARCHAR2(500) NOT NULL,
                  attributes_json JSON,
                  updated_at      TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL
                )
                """);
        createTableIfMissing("""
                CREATE TABLE IF NOT EXISTS agent_entity_links (
                  link_id             VARCHAR2(128) PRIMARY KEY,
                  tenant_id           VARCHAR2(128) NOT NULL,
                  source_entity_id    VARCHAR2(128) NOT NULL,
                  relationship_type   VARCHAR2(64) NOT NULL,
                  target_entity_id    VARCHAR2(128) NOT NULL,
                  weight              NUMBER,
                  created_at          TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,
                  CONSTRAINT agent_entity_links_src_fk
                    FOREIGN KEY (source_entity_id) REFERENCES agent_entities(entity_id),
                  CONSTRAINT agent_entity_links_dst_fk
                    FOREIGN KEY (target_entity_id) REFERENCES agent_entities(entity_id)
                )
                """);
        createOrReplaceEntityGraph();
    }

    void putWorkingMemory(AppConfig config, String stateJson) throws SQLException {
        String sql = """
                MERGE INTO agent_working_memory target
                USING (
                  SELECT ? tenant_id, ? user_id, ? session_id, JSON(?) state_json
                  FROM dual
                ) source
                ON (
                  target.tenant_id = source.tenant_id
                  AND target.user_id = source.user_id
                  AND target.session_id = source.session_id
                )
                WHEN MATCHED THEN UPDATE SET
                  target.state_json = source.state_json,
                  target.updated_at = SYSTIMESTAMP
                WHEN NOT MATCHED THEN INSERT (
                  tenant_id, user_id, session_id, state_json
                ) VALUES (
                  source.tenant_id, source.user_id, source.session_id, source.state_json
                )
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, config.tenantId());
            statement.setString(2, config.userId());
            statement.setString(3, config.sessionId());
            statement.setString(4, stateJson);
            statement.executeUpdate();
        }
    }

    Optional<String> findWorkingMemory(AppConfig config) throws SQLException {
        String sql = """
                SELECT JSON_SERIALIZE(state_json RETURNING VARCHAR2(4000) PRETTY)
                FROM agent_working_memory
                WHERE tenant_id = ?
                  AND user_id = ?
                  AND session_id = ?
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, config.tenantId());
            statement.setString(2, config.userId());
            statement.setString(3, config.sessionId());
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next()
                        ? Optional.ofNullable(resultSet.getString(1))
                        : Optional.empty();
            }
        }
    }

    void putEpisode(Episode episode) throws SQLException {
        String sql = """
                MERGE INTO agent_episodes target
                USING (
                  SELECT ? episode_id, ? tenant_id, ? user_id, ? session_id,
                         ? event_type, ? summary, ? outcome, JSON(?) event_json
                  FROM dual
                ) source
                ON (target.episode_id = source.episode_id)
                WHEN MATCHED THEN UPDATE SET
                  target.summary = source.summary,
                  target.outcome = source.outcome,
                  target.event_json = source.event_json
                WHEN NOT MATCHED THEN INSERT (
                  episode_id, tenant_id, user_id, session_id, event_type, summary, outcome, event_json
                ) VALUES (
                  source.episode_id, source.tenant_id, source.user_id, source.session_id,
                  source.event_type, source.summary, source.outcome, source.event_json
                )
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, episode.id());
            statement.setString(2, episode.tenantId());
            statement.setString(3, episode.userId());
            statement.setString(4, episode.sessionId());
            statement.setString(5, episode.eventType());
            statement.setString(6, episode.summary());
            statement.setString(7, episode.outcome());
            statement.setString(8, episode.eventJson());
            statement.executeUpdate();
        }
    }

    List<Episode> findRecentEpisodes(AppConfig config, int limit) throws SQLException {
        String sql = """
                SELECT episode_id, tenant_id, user_id, session_id, event_type, summary, outcome,
                       JSON_SERIALIZE(event_json RETURNING VARCHAR2(4000) PRETTY)
                FROM agent_episodes
                WHERE tenant_id = ?
                  AND user_id = ?
                ORDER BY created_at DESC
                FETCH FIRST ? ROWS ONLY
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, config.tenantId());
            statement.setString(2, config.userId());
            statement.setInt(3, limit);
            try (ResultSet resultSet = statement.executeQuery()) {
                List<Episode> episodes = new ArrayList<>();
                while (resultSet.next()) {
                    episodes.add(new Episode(
                            resultSet.getString(1),
                            resultSet.getString(2),
                            resultSet.getString(3),
                            resultSet.getString(4),
                            resultSet.getString(5),
                            resultSet.getString(6),
                            resultSet.getString(7),
                            resultSet.getString(8)
                    ));
                }
                return episodes;
            }
        }
    }

    void putProcedure(ProcedureMemory procedure) throws SQLException {
        String sql = """
                MERGE INTO agent_procedures target
                USING (
                  SELECT ? procedure_id, ? tenant_id, ? task_key, ? title,
                         ? procedure_text, ? version_no
                  FROM dual
                ) source
                ON (target.procedure_id = source.procedure_id)
                WHEN MATCHED THEN UPDATE SET
                  target.title = source.title,
                  target.procedure_text = source.procedure_text,
                  target.updated_at = SYSTIMESTAMP
                WHEN NOT MATCHED THEN INSERT (
                  procedure_id, tenant_id, task_key, title, procedure_text, version_no
                ) VALUES (
                  source.procedure_id, source.tenant_id, source.task_key, source.title,
                  source.procedure_text, source.version_no
                )
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, procedure.id());
            statement.setString(2, procedure.tenantId());
            statement.setString(3, procedure.taskKey());
            statement.setString(4, procedure.title());
            statement.setString(5, procedure.text());
            statement.setInt(6, procedure.version());
            statement.executeUpdate();
        }
    }

    Optional<ProcedureMemory> findLatestProcedure(AppConfig config, String taskKey) throws SQLException {
        String sql = """
                SELECT procedure_id, tenant_id, task_key, title, procedure_text, version_no
                FROM agent_procedures
                WHERE tenant_id = ?
                  AND task_key = ?
                ORDER BY version_no DESC, updated_at DESC
                FETCH FIRST 1 ROW ONLY
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, config.tenantId());
            statement.setString(2, taskKey);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next()
                        ? Optional.of(new ProcedureMemory(
                                resultSet.getString(1),
                                resultSet.getString(2),
                                resultSet.getString(3),
                                resultSet.getString(4),
                                resultSet.getString(5),
                                resultSet.getInt(6)
                        ))
                        : Optional.empty();
            }
        }
    }

    void putEdge(MemoryEdge edge) throws SQLException {
        String sql = """
                MERGE INTO agent_memory_edges target
                USING (
                  SELECT ? edge_id, ? tenant_id, ? source_type, ? source_id,
                         ? edge_type, ? target_type, ? target_id, ? weight
                  FROM dual
                ) source
                ON (target.edge_id = source.edge_id)
                WHEN MATCHED THEN UPDATE SET
                  target.tenant_id = source.tenant_id,
                  target.source_type = source.source_type,
                  target.source_id = source.source_id,
                  target.edge_type = source.edge_type,
                  target.target_type = source.target_type,
                  target.target_id = source.target_id,
                  target.weight = source.weight
                WHEN NOT MATCHED THEN INSERT (
                  edge_id, tenant_id, source_type, source_id, edge_type, target_type, target_id, weight
                ) VALUES (
                  source.edge_id, source.tenant_id, source.source_type, source.source_id,
                  source.edge_type, source.target_type, source.target_id, source.weight
                )
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, edge.id());
            statement.setString(2, edge.tenantId());
            statement.setString(3, edge.sourceType());
            statement.setString(4, edge.sourceId());
            statement.setString(5, edge.edgeType());
            statement.setString(6, edge.targetType());
            statement.setString(7, edge.targetId());
            statement.setDouble(8, edge.weight());
            statement.executeUpdate();
        }
    }

    List<MemoryEdge> findEdges(AppConfig config, String sourceId) throws SQLException {
        String sql = """
                SELECT edge_id, tenant_id, source_type, source_id, edge_type, target_type, target_id, weight
                FROM agent_memory_edges
                WHERE tenant_id = ?
                  AND source_id = ?
                ORDER BY edge_type, target_type, target_id
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, config.tenantId());
            statement.setString(2, sourceId);
            try (ResultSet resultSet = statement.executeQuery()) {
                List<MemoryEdge> edges = new ArrayList<>();
                while (resultSet.next()) {
                    edges.add(new MemoryEdge(
                            resultSet.getString(1),
                            resultSet.getString(2),
                            resultSet.getString(3),
                            resultSet.getString(4),
                            resultSet.getString(5),
                            resultSet.getString(6),
                            resultSet.getString(7),
                            resultSet.getDouble(8)
                    ));
                }
                return edges;
            }
        }
    }

    void putEntity(AgentEntity entity) throws SQLException {
        String sql = """
                MERGE INTO agent_entities target
                USING (
                  SELECT ? entity_id, ? tenant_id, ? entity_type, ? name, JSON(?) attributes_json
                  FROM dual
                ) source
                ON (target.entity_id = source.entity_id)
                WHEN MATCHED THEN UPDATE SET
                  target.tenant_id = source.tenant_id,
                  target.entity_type = source.entity_type,
                  target.name = source.name,
                  target.attributes_json = source.attributes_json,
                  target.updated_at = SYSTIMESTAMP
                WHEN NOT MATCHED THEN INSERT (
                  entity_id, tenant_id, entity_type, name, attributes_json
                ) VALUES (
                  source.entity_id, source.tenant_id, source.entity_type, source.name, source.attributes_json
                )
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, entity.id());
            statement.setString(2, entity.tenantId());
            statement.setString(3, entity.type());
            statement.setString(4, entity.name());
            statement.setString(5, entity.attributesJson());
            statement.executeUpdate();
        }
    }

    void putEntityLink(EntityLink link) throws SQLException {
        String sql = """
                MERGE INTO agent_entity_links target
                USING (
                  SELECT ? link_id, ? tenant_id, ? source_entity_id,
                         ? relationship_type, ? target_entity_id, ? weight
                  FROM dual
                ) source
                ON (target.link_id = source.link_id)
                WHEN MATCHED THEN UPDATE SET
                  target.tenant_id = source.tenant_id,
                  target.source_entity_id = source.source_entity_id,
                  target.relationship_type = source.relationship_type,
                  target.target_entity_id = source.target_entity_id,
                  target.weight = source.weight
                WHEN NOT MATCHED THEN INSERT (
                  link_id, tenant_id, source_entity_id, relationship_type, target_entity_id, weight
                ) VALUES (
                  source.link_id, source.tenant_id, source.source_entity_id,
                  source.relationship_type, source.target_entity_id, source.weight
                )
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, link.id());
            statement.setString(2, link.tenantId());
            statement.setString(3, link.sourceEntityId());
            statement.setString(4, link.relationshipType());
            statement.setString(5, link.targetEntityId());
            statement.setDouble(6, link.weight());
            statement.executeUpdate();
        }
    }

    List<EntityGraphPath> findEntityGraphPaths(AppConfig config, int limit) throws SQLException {
        String sql = """
                SELECT source_name, source_type, relationship_type, target_name, target_type, weight
                FROM GRAPH_TABLE (
                  agent_entity_graph
                  MATCH (source IS entity) -[link IS related_to]-> (target IS entity)
                  WHERE link.tenant_id = ?
                    AND source.tenant_id = ?
                    AND target.tenant_id = ?
                  COLUMNS (
                    source.name AS source_name,
                    source.entity_type AS source_type,
                    link.relationship_type AS relationship_type,
                    target.name AS target_name,
                    target.entity_type AS target_type,
                    link.weight AS weight
                  )
                )
                ORDER BY weight DESC NULLS LAST, source_name, relationship_type, target_name
                FETCH FIRST ? ROWS ONLY
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, config.tenantId());
            statement.setString(2, config.tenantId());
            statement.setString(3, config.tenantId());
            statement.setInt(4, limit);
            try (ResultSet resultSet = statement.executeQuery()) {
                List<EntityGraphPath> paths = new ArrayList<>();
                while (resultSet.next()) {
                    paths.add(new EntityGraphPath(
                            resultSet.getString(1),
                            resultSet.getString(2),
                            resultSet.getString(3),
                            resultSet.getString(4),
                            resultSet.getString(5),
                            resultSet.getDouble(6)
                    ));
                }
                return paths;
            }
        }
    }

    private void createTableIfMissing(String ddl) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.execute(ddl);
        }
    }

    private void createOrReplaceEntityGraph() throws SQLException {
        String ddl = """
                CREATE OR REPLACE PROPERTY GRAPH agent_entity_graph
                  VERTEX TABLES (
                    agent_entities
                      KEY (entity_id)
                      LABEL entity
                        PROPERTIES (tenant_id, entity_type, name)
                  )
                  EDGE TABLES (
                    agent_entity_links
                      KEY (link_id)
                      SOURCE KEY (source_entity_id) REFERENCES agent_entities(entity_id)
                      DESTINATION KEY (target_entity_id) REFERENCES agent_entities(entity_id)
                      LABEL related_to
                        PROPERTIES (tenant_id, relationship_type, weight)
                  )
                  OPTIONS (ENFORCED MODE)
                """;
        try (Connection connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.execute(ddl);
        }
    }
}

record Episode(
        String id,
        String tenantId,
        String userId,
        String sessionId,
        String eventType,
        String summary,
        String outcome,
        String eventJson
) {
}

record ProcedureMemory(
        String id,
        String tenantId,
        String taskKey,
        String title,
        String text,
        int version
) {
}

record MemoryEdge(
        String id,
        String tenantId,
        String sourceType,
        String sourceId,
        String edgeType,
        String targetType,
        String targetId,
        double weight
) {
}

record AgentEntity(
        String id,
        String tenantId,
        String type,
        String name,
        String attributesJson
) {
}

record EntityLink(
        String id,
        String tenantId,
        String sourceEntityId,
        String relationshipType,
        String targetEntityId,
        double weight
) {
}

record EntityGraphPath(
        String sourceName,
        String sourceType,
        String relationshipType,
        String targetName,
        String targetType,
        double weight
) {
}
