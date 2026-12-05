package edu.zju.approval.workflow.approver;

import edu.zju.approval.workflow.definition.DirectUserRule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;

class DirectUserCandidateQueryTests {
    private ApproverCandidateRepository repository;
    private DirectUserCandidateQuery query;

    @BeforeEach
    void setUp() {
        repository = mock(ApproverCandidateRepository.class);
        query = new DirectUserCandidateQuery(repository);
    }

    @Test
    void passesRuleUserIdAndPreservesIdentityAndStatusWithoutEligibilityDecision() {
        var user = user(41, ApproverUserStatus.ACTIVE);
        when(repository.findUserById(41)).thenReturn(Optional.of(user));

        var result = query.findSpecifiedUser(new DirectUserRule(41));

        assertThat(result).containsSame(user);
        assertThat(result.orElseThrow().userStatus()).isEqualTo(ApproverUserStatus.ACTIVE);
        verify(repository).findUserById(41);
        verify(repository, never()).findEffectiveAssignments(anyLong(), anyString(), any());
    }

    @Test
    void representsMissingUserAsEmpty() {
        when(repository.findUserById(404)).thenReturn(Optional.empty());

        assertThat(query.findSpecifiedUser(new DirectUserRule(404))).isEmpty();
    }

    @Test
    void preservesDisabledUserInsteadOfFilteringIt() {
        var disabled = user(42, ApproverUserStatus.DISABLED);
        when(repository.findUserById(42)).thenReturn(Optional.of(disabled));

        assertThat(query.findSpecifiedUser(new DirectUserRule(42)))
                .contains(disabled);
    }

    @Test
    void doesNotApplyApplicantSelfApprovalPolicy() {
        var samePerson = user(43, ApproverUserStatus.ACTIVE);
        when(repository.findUserById(43)).thenReturn(Optional.of(samePerson));

        assertThat(query.findSpecifiedUser(new DirectUserRule(43)))
                .contains(samePerson);
    }

    @Test
    void propagatesRepositoryFailureInsteadOfReportingMissingUser() {
        var failure = new IllegalStateException("database unavailable");
        when(repository.findUserById(44)).thenThrow(failure);

        assertThatThrownBy(() -> query.findSpecifiedUser(new DirectUserRule(44)))
                .isSameAs(failure);
    }

    private static ApproverUserRecord user(long id, ApproverUserStatus status) {
        return new ApproverUserRecord(id, 1L, "direct." + id, "Direct User " + id,
                "direct." + id + "@example.test", status);
    }
}
