package io.github.pritamghosh.azuredashboard.controller;

import java.util.List;

import io.github.pritamghosh.azuredashboard.model.IdentityDto;
import io.github.pritamghosh.azuredashboard.service.IdentityService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/identities")
@CrossOrigin(origins = {"http://localhost:5173", "http://localhost:3000"})
@RequiredArgsConstructor
public class IdentityController {

    private final IdentityService identityService;

    @GetMapping("/{id}")
    public Mono<IdentityDto> getIdentityById(@PathVariable String id) {
        return identityService.getIdentityById(id)
                .switchIfEmpty(Mono.error(
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Identity was not found")));
    }

    @GetMapping("/search")
    public Mono<List<IdentityDto>> searchIdentities(@RequestParam(defaultValue = "") String query) {
        return identityService.searchIdentities(query);
    }
}
