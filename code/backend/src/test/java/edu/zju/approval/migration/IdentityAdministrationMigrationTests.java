package edu.zju.approval.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named="STAGE2A_TEST_DB_URL",matches=".+")
class IdentityAdministrationMigrationTests {
    private final String base=required("STAGE2A_TEST_DB_URL"), user=required("STAGE2A_TEST_DB_USERNAME"), password=required("STAGE2A_TEST_DB_PASSWORD");

    @Test void emptySchemaMigratesThroughV8WithMinimalAdministrationStructure() throws Exception {
        String schema="it_v8_empty_"+UUID.randomUUID().toString().replace("-","");create(schema);
        try{var flyway=flyway(schema,"8");assertThat(flyway.migrate().migrationsExecuted).isEqualTo(8);assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("8");
            try(var c=connect(schema)){
                assertThat(scalar(c,"SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='users' AND column_name='authorization_version' AND is_nullable='NO' AND column_type='bigint'")).isEqualTo(1);
                assertThat(scalar(c,"SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='admin_audit_logs' AND column_name='actor_id' AND is_nullable='YES'")).isEqualTo(1);
                assertThat(scalar(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='bootstrap_completion_records'")).isEqualTo(1);
                c.createStatement().executeUpdate("INSERT INTO admin_audit_logs(actor_id,actor_kind,actor_label,operation_id,action,target_type,target_id,before_summary,after_summary,idempotency_record_id) VALUES(NULL,'BOOTSTRAP','OS:test','00000000-0000-0000-0000-000000000001','BOOTSTRAP_ADMIN','USER',2,JSON_OBJECT(),JSON_OBJECT(),NULL)");
            }}finally{drop(schema);}
    }

    @Test void v7UpgradePreservesHistoryAndAllowsNullableBootstrapIdempotency() throws Exception {
        String schema="it_v8_upgrade_"+UUID.randomUUID().toString().replace("-","");create(schema);
        try{flyway(schema,"7").migrate();try(var c=connect(schema)){c.createStatement().executeUpdate("INSERT INTO admin_audit_logs(actor_id,action,target_type,target_id,before_summary,after_summary) VALUES(1,'LEGACY','USER',1,JSON_OBJECT(),JSON_OBJECT())");}
            assertThat(flyway(schema,"8").migrate().migrationsExecuted).isEqualTo(1);try(var c=connect(schema)){assertThat(scalar(c,"SELECT COUNT(*) FROM admin_audit_logs WHERE action='LEGACY' AND actor_kind='USER' AND operation_id IS NULL")).isEqualTo(1);assertThat(scalar(c,"SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND constraint_name='fk_admin_audit_idempotency'")).isEqualTo(1);}}
        finally{drop(schema);}
    }

    private Flyway flyway(String schema,String target){var b=Flyway.configure().dataSource(url(schema),user,password).locations("classpath:db/migration").cleanDisabled(true);b.target(target==null?"8":target);return b.load();}
    private void create(String s)throws Exception{try(var c=DriverManager.getConnection(base,user,password)){c.createStatement().execute("CREATE DATABASE `"+s+"` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");}}
    private void drop(String s)throws Exception{try(var c=DriverManager.getConnection(base,user,password)){c.createStatement().execute("DROP DATABASE IF EXISTS `"+s+"`");}}
    private Connection connect(String s)throws Exception{return DriverManager.getConnection(url(s),user,password);}
    private String url(String s){int q=base.indexOf('?');String a=q<0?base:base.substring(0,q),b=q<0?"":base.substring(q);return a.substring(0,a.lastIndexOf('/')+1)+s+b;}
    private long scalar(Connection c,String sql)throws Exception{try(var r=c.createStatement().executeQuery(sql)){r.next();return r.getLong(1);}}
    private static String required(String n){String v=System.getenv(n);if(v==null||v.isBlank())throw new IllegalStateException(n+" is required");return v;}
}
