package edu.zju.approval.config;

import edu.zju.approval.admin.AdminManagementException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SystemConfigurationServiceTests {
    @Test void defaultsAreConservativeAndInternallyConsistent() {
        var value = SystemConfigurationService.Settings.defaults();
        SystemConfigurationService.validate(value);
        assertThat(value.registrationEnabled()).isTrue();
        assertThat(value.maxAttachmentsPerExpense()).isLessThanOrEqualTo(value.maxAttachmentsPerApplication());
        assertThat(value.maxAttachmentTotalBytes()).isEqualTo(50L * 1024 * 1024);
    }

    @Test void rejectsUnsafeOrInconsistentLimits() {
        assertThatThrownBy(() -> SystemConfigurationService.validate(
                new SystemConfigurationService.Settings("Enterprise", true, 4, 5, 50L * 1024 * 1024)))
                .isInstanceOf(AdminManagementException.class);
        assertThatThrownBy(() -> SystemConfigurationService.validate(
                new SystemConfigurationService.Settings("Enterprise", true, 20, 5, 9L * 1024 * 1024)))
                .isInstanceOf(AdminManagementException.class);
    }
}
