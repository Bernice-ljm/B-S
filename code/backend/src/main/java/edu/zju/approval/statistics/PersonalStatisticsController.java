package edu.zju.approval.statistics;

import edu.zju.approval.auth.CurrentUser;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/statistics/me")
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class PersonalStatisticsController {
    private final PersonalStatisticsService service;

    public PersonalStatisticsController(PersonalStatisticsService service) {
        this.service = service;
    }

    @GetMapping
    PersonalStatisticsModels.PersonalStatisticsResponse statistics() {
        return service.statistics(CurrentUser.get().orElseThrow().userId());
    }
}
