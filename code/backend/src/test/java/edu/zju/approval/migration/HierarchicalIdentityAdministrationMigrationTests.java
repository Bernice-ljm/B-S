package edu.zju.approval.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "BONUS_MIGRATION_DB_URL", matches = ".+")
class HierarchicalIdentityAdministrationMigrationTests {
    private final String baseUrl=required("BONUS_MIGRATION_DB_URL");
    private final String username=required("BONUS_MIGRATION_DB_USERNAME");
    private final String password=required("BONUS_MIGRATION_DB_PASSWORD");

    @Test void v10UpgradesToV11WithProtectedRootAndDepartmentRolesWithoutV9() throws Exception {
        String schema="it_admin_v11_"+UUID.randomUUID().toString().replace("-","");
        create(schema);
        try {
            assertThat(flyway(schema,"10").migrate().migrationsExecuted).isEqualTo(9);
            assertThat(flyway(schema,"11").migrate().migrationsExecuted).isEqualTo(1);
            try(Connection connection=connect(schema)){
                assertThat(scalar(connection,"SELECT COUNT(*) FROM roles WHERE role_key IN ('ROOT_ADMIN','DEPARTMENT_ADMIN') AND status='ACTIVE'")).isEqualTo(2);
                assertThat(scalar(connection,"SELECT COUNT(*) FROM users u JOIN user_roles ur ON ur.user_id=u.id JOIN roles r ON r.id=ur.role_id WHERE u.username='root.approver' AND r.role_key='ROOT_ADMIN'")).isEqualTo(1);
                assertThat(scalar(connection,"SELECT COUNT(*) FROM flyway_schema_history WHERE version='9'")).isZero();
                assertThat(scalar(connection,"SELECT COUNT(*) FROM flyway_schema_history WHERE version='11' AND success=1")).isEqualTo(1);
            }
        } finally { drop(schema); }
    }

    private Flyway flyway(String schema,String target){return Flyway.configure().dataSource(databaseUrl(schema),username,password).locations("classpath:db/migration").target(target).cleanDisabled(true).validateMigrationNaming(true).load();}
    private void create(String schema)throws Exception{try(Connection c=DriverManager.getConnection(baseUrl,username,password)){c.createStatement().execute("CREATE DATABASE `"+schema+"` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");}}
    private void drop(String schema)throws Exception{try(Connection c=DriverManager.getConnection(baseUrl,username,password)){c.createStatement().execute("DROP DATABASE IF EXISTS `"+schema+"`");}}
    private Connection connect(String schema)throws Exception{return DriverManager.getConnection(databaseUrl(schema),username,password);}
    private String databaseUrl(String schema){int q=baseUrl.indexOf('?');String path=q<0?baseUrl:baseUrl.substring(0,q),suffix=q<0?"":baseUrl.substring(q);return path.substring(0,path.lastIndexOf('/')+1)+schema+suffix;}
    private long scalar(Connection c,String sql)throws Exception{try(var rs=c.createStatement().executeQuery(sql)){rs.next();return rs.getLong(1);}}
    private static String required(String name){String value=System.getenv(name);if(value==null||value.isBlank())throw new IllegalStateException(name+" is required");return value;}
}
