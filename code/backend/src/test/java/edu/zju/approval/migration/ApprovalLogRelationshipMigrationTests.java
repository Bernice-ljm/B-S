package edu.zju.approval.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
class ApprovalLogRelationshipMigrationTests {
    private final String baseUrl = required("STAGE2A_TEST_DB_URL");
    private final String username = required("STAGE2A_TEST_DB_USERNAME");
    private final String password = required("STAGE2A_TEST_DB_PASSWORD");

    @Test
    void v6ClassifiesHistoryAndRejectsCrossWorkflowLogRelationships() throws Exception {
        String schema = "v6_approval_log_" + UUID.randomUUID().toString().replace("-", "");
        createSchema(schema);
        try {
            flyway(schema, "5").migrate();
            try (Connection connection = connect(schema)) {
                insertWorkflow(connection, 9101, 9201, 9301, 9401, "V6-9101");
                insertWorkflow(connection, 9102, 9202, 9302, 9402, "V6-9102");
                insertIdempotency(connection, 9501, 1, 9101, "v6-ready");
                insertIdempotency(connection, 9502, 1, 9101, "v6-unverified");
                execute(connection, "INSERT INTO approval_logs (id,application_id,node_id,task_id,idempotency_record_id,actor_id,action,result_status,request_key) VALUES (9601,9101,9301,9401,9501,1,'SUBMIT','IN_APPROVAL','v6-ready')");
                execute(connection, "INSERT INTO approval_logs (id,application_id,node_id,task_id,idempotency_record_id,actor_id,action,result_status,request_key) VALUES (9602,9101,9302,9402,9502,1,'SUBMIT','IN_APPROVAL','v6-unverified')");
            }

            flyway(schema, null).migrate();
            try (Connection connection = connect(schema)) {
                assertThat(scalar(connection, "SELECT COUNT(*) FROM approval_logs WHERE id=9601 AND instance_id=9201 AND relationship_state='READY'"))
                        .isEqualTo(1);
                assertThat(scalar(connection, "SELECT COUNT(*) FROM approval_logs WHERE id=9602 AND instance_id IS NULL AND relationship_state='LEGACY_UNVERIFIED'"))
                        .isEqualTo(1);

                insertIdempotency(connection, 9503, 1, 9101, "v6-new-ready");
                execute(connection, "INSERT INTO approval_logs (application_id,instance_id,relationship_state,node_id,task_id,idempotency_record_id,actor_id,action,result_status,request_key) VALUES (9101,9201,'READY',9301,9401,9503,1,'APPROVE','APPROVED','v6-new-ready')");

                insertIdempotency(connection, 9504, 1, 9101, "v6-bad-instance");
                assertFails(connection, "INSERT INTO approval_logs (application_id,instance_id,relationship_state,node_id,task_id,idempotency_record_id,actor_id,action,result_status,request_key) VALUES (9101,9202,'READY',9302,9402,9504,1,'APPROVE','APPROVED','v6-bad-instance')");
                insertIdempotency(connection, 9505, 1, 9101, "v6-bad-node");
                assertFails(connection, "INSERT INTO approval_logs (application_id,instance_id,relationship_state,node_id,task_id,idempotency_record_id,actor_id,action,result_status,request_key) VALUES (9101,9201,'READY',9302,9402,9505,1,'APPROVE','APPROVED','v6-bad-node')");
                insertIdempotency(connection, 9506, 1, 9101, "v6-bad-task");
                assertFails(connection, "INSERT INTO approval_logs (application_id,instance_id,relationship_state,node_id,task_id,idempotency_record_id,actor_id,action,result_status,request_key) VALUES (9101,9201,'READY',9301,9402,9506,1,'APPROVE','APPROVED','v6-bad-task')");
                insertIdempotency(connection, 9507, 1, 9101, "v6-legacy-insert");
                assertFails(connection, "INSERT INTO approval_logs (application_id,instance_id,relationship_state,node_id,task_id,idempotency_record_id,actor_id,action,result_status,request_key) VALUES (9101,NULL,'LEGACY_UNVERIFIED',9301,9401,9507,1,'APPROVE','APPROVED','v6-legacy-insert')");
            }
        } finally {
            dropSchema(schema);
        }
    }

    private void insertWorkflow(Connection c, long application, long instance, long node, long task, String no) throws SQLException {
        execute(c, "INSERT INTO applications (id,application_no,application_type,applicant_id,department_id,title,status,submitted_at) VALUES (" + application + ",'" + no + "','PROCUREMENT',1,1,'V6 fixture','IN_APPROVAL',CURRENT_TIMESTAMP(3))");
        execute(c, "INSERT INTO workflow_instances (id,application_id,fixed_workflow_version_key,definition_snapshot,definition_snapshot_hash,definition_snapshot_state,status) VALUES (" + instance + "," + application + ",'V6',JSON_OBJECT('schemaVersion',1),CONCAT('sha256:',REPEAT('a',64)),'READY','PENDING')");
        execute(c, "INSERT INTO workflow_instance_nodes (id,instance_id,sequence_no,node_name,approval_mode,condition_result_snapshot,rule_snapshot,node_definition_hash,rule_snapshot_state,status) VALUES (" + node + "," + instance + ",1,'V6 node','SINGLE',TRUE,JSON_OBJECT('schemaVersion',1,'nodeDefinitionHash',CONCAT('sha256:',REPEAT('b',64))),CONCAT('sha256:',REPEAT('b',64)),'READY','PENDING')");
        execute(c, "INSERT INTO workflow_node_assignees (id,node_id,assignee_id,assignee_sequence_no,resolution_type) VALUES (" + (node + 10000) + "," + node + ",1,1,'DIRECT_USER')");
        execute(c, "INSERT INTO workflow_node_tasks (id,node_id,assignee_snapshot_id,initial_assignee_id,assignee_id,status) VALUES (" + task + "," + node + "," + (node + 10000) + ",1,1,'PENDING')");
    }

    private void insertIdempotency(Connection c, long id, long actor, long resource, String key) throws SQLException {
        execute(c, "INSERT INTO idempotency_records (id,actor_id,operation,idempotency_key,resource_id,request_hash,status) VALUES (" + id + "," + actor + ",'SUBMIT','" + key + "'," + resource + ",REPEAT('a',64),'PROCESSING')");
    }

    private Flyway flyway(String schema, String target) {
        var config = Flyway.configure().dataSource(databaseUrl(schema), username, password)
                .locations("classpath:db/migration").validateMigrationNaming(true);
        config.target(target == null ? "8" : target);
        return config.load();
    }
    private Connection connect(String schema) throws SQLException { return DriverManager.getConnection(databaseUrl(schema), username, password); }
    private void createSchema(String schema) throws SQLException { try (Connection c = connect("")) { execute(c, "CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci"); } }
    private void dropSchema(String schema) throws SQLException { try (Connection c = connect("")) { execute(c, "DROP DATABASE " + schema); } }
    private String databaseUrl(String schema) { int q=baseUrl.indexOf('?'); int end=q<0?baseUrl.length():q; int slash=baseUrl.lastIndexOf('/',end-1); return baseUrl.substring(0,slash+1)+schema+(q<0?"":baseUrl.substring(q)); }
    private static void execute(Connection c,String sql) throws SQLException { try(var s=c.createStatement()){s.execute(sql);} }
    private static long scalar(Connection c,String sql) throws SQLException { try(var s=c.createStatement();var r=s.executeQuery(sql)){r.next();return r.getLong(1);} }
    private static void assertFails(Connection c,String sql){assertThatThrownBy(()->execute(c,sql)).isInstanceOf(SQLException.class);}
    private static String required(String name){String v=System.getenv(name);if(v==null||v.isBlank())throw new IllegalStateException(name);return v;}
}
