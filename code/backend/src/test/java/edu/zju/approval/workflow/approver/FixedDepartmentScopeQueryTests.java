package edu.zju.approval.workflow.approver;

import edu.zju.approval.organization.DepartmentMapper;
import edu.zju.approval.organization.DepartmentRecord;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FixedDepartmentScopeQueryTests {
    @Test
    void looksUpAStableDepartmentCodeAndPreservesItsStatus() {
        var mapper = mock(DepartmentMapper.class);
        var finance = new DepartmentRecord(3L, "FINANCE", "Finance", null, "DISABLED",
                LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 1, 0, 0));
        when(mapper.findByCode("FINANCE")).thenReturn(Optional.of(finance));
        var query = new FixedDepartmentScopeQuery(mapper);

        assertThat(query.findByCode("FINANCE")).contains(finance);
        verify(mapper).findByCode("FINANCE");
    }

    @Test
    void returnsEmptyForAnUnknownCodeAndRejectsInvalidCodes() {
        var mapper = mock(DepartmentMapper.class);
        when(mapper.findByCode("MISSING")).thenReturn(Optional.empty());
        var query = new FixedDepartmentScopeQuery(mapper);

        assertThat(query.findByCode("MISSING")).isEmpty();
        assertThatThrownBy(() -> query.findByCode(" "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
