package edu.zju.approval.admin;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminDepartmentManagementContractTests {
    @Test
    void normalizesAndValidatesDepartmentCodes() {
        assertThat(AdminManagementService.departmentCode(" rnd_platform ")).isEqualTo("RND_PLATFORM");
        assertThatThrownBy(() -> AdminManagementService.departmentCode("A"))
                .isInstanceOf(AdminManagementException.class);
        assertThatThrownBy(() -> AdminManagementService.departmentCode("研发部"))
                .isInstanceOf(AdminManagementException.class);
    }

    @Test
    void trimsAndValidatesDepartmentNames() {
        assertThat(AdminManagementService.departmentName(" 研发平台部 ")).isEqualTo("研发平台部");
        assertThatThrownBy(() -> AdminManagementService.departmentName("   "))
                .isInstanceOf(AdminManagementException.class);
    }

    @Test
    void departmentListUsesCorrelatedCountsInsteadOfOneToManyJoins() {
        assertThat(AdminManagementService.DEPARTMENT_SELECT)
                .contains("SELECT COUNT(*) FROM users u WHERE u.department_id=d.id")
                .contains("SELECT COUNT(*) FROM departments c WHERE c.parent_id=d.id")
                .doesNotContain("JOIN users")
                .doesNotContain("JOIN departments c");
    }

    @Test
    void departmentWriteEndpointsNeverAcceptAnActorIdFromTheClient() throws Exception {
        var create = AdminController.class.getDeclaredMethod(
                "createDepartment", AdminController.DepartmentCommand.class);
        var update = AdminController.class.getDeclaredMethod(
                "updateDepartment", long.class, AdminController.DepartmentCommand.class);
        var disable = AdminController.class.getDeclaredMethod(
                "disableDepartment", long.class, AdminController.RequiredCommand.class);

        assertThat(create.getAnnotation(PostMapping.class).value()).containsExactly("/departments");
        assertThat(update.getAnnotation(PutMapping.class).value()).containsExactly("/departments/{departmentId}");
        assertThat(disable.getAnnotation(PostMapping.class).value()).containsExactly("/departments/{departmentId}/disable");
        assertThat(create.getParameterTypes()).containsExactly(AdminController.DepartmentCommand.class);
    }

    @Test
    void departmentListEndpointIsAnAdminGetEndpoint() throws Exception {
        var method = AdminController.class.getDeclaredMethod(
                "departments", String.class, String.class, int.class, int.class);
        assertThat(method.getAnnotation(GetMapping.class).value()).containsExactly("/departments");
    }
}
