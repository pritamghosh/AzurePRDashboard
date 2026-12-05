package io.github.pritamghosh.azuredashboard.controller;

import io.github.pritamghosh.azuredashboard.config.DashboardUiProperties;
import io.github.pritamghosh.azuredashboard.model.UiConfigDto;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = {"http://localhost:5173", "http://localhost:3000"})
@RequiredArgsConstructor
public class UiConfigController {

    private final DashboardUiProperties properties;

    @GetMapping("/ui-config")
    public Mono<UiConfigDto> getUiConfig() {
        return Mono.just(new UiConfigDto(
                properties.isRepositoryGroupsEnabled(),
                properties.isCompletedPullRequestsEnabled()));
    }
}
