package edu.zju.approval.statistics;

import edu.zju.approval.auth.CurrentUser;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Set;

@RestController
@RequestMapping("/api/statistics/department")
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class DepartmentStatisticsController {
    private static final Set<String> ALLOWED_PARAMETERS = Set.of("from", "to");
    private final DepartmentStatisticsService service;

    public DepartmentStatisticsController(DepartmentStatisticsService service) {
        this.service = service;
    }

    @GetMapping
    DepartmentStatisticsModels.DepartmentStatisticsResponse statistics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam MultiValueMap<String, String> parameters) {
        if (!ALLOWED_PARAMETERS.containsAll(parameters.keySet())) {
            throw new DepartmentStatisticsException(DepartmentStatisticsException.Reason.INVALID_QUERY,
                    "Department statistics accepts only from and to filters");
        }
        return service.statistics(CurrentUser.get().orElseThrow().userId(), from, to);
    }
}
