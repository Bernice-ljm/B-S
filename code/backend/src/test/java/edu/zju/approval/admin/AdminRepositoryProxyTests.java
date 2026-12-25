package edu.zju.approval.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.dao.PersistenceExceptionTranslationAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

class AdminRepositoryProxyTests {

    @Test
    void defaultExceptionTranslationProxiesAdminRepositories() {
        new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PersistenceExceptionTranslationAutoConfiguration.class))
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
            .withBean(ObjectMapper.class, () -> new ObjectMapper())
            .withUserConfiguration(
                AdminDepartmentRepository.class,
                IdentityReviewRepository.class,
                WorkflowTemplateCommandJournal.class,
                WorkflowTemplateDefinitionRepository.class
            )
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(AopUtils.isCglibProxy(context.getBean(AdminDepartmentRepository.class))).isTrue();
                assertThat(AopUtils.isCglibProxy(context.getBean(IdentityReviewRepository.class))).isTrue();
                assertThat(AopUtils.isCglibProxy(context.getBean(WorkflowTemplateCommandJournal.class))).isTrue();
                assertThat(AopUtils.isCglibProxy(context.getBean(WorkflowTemplateDefinitionRepository.class))).isTrue();
            });
    }
}
