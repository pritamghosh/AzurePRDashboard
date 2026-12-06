package io.github.pritamghosh.azuredashboard.controller;

import java.util.List;

import io.github.pritamghosh.azuredashboard.context.IdentityMapContext;
import io.github.pritamghosh.azuredashboard.model.IdentityDto;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/identities")
@CrossOrigin(origins = {"http://localhost:5173", "http://localhost:3000"})
@RequiredArgsConstructor
public class IdentityController {

    private final IdentityMapContext identityMapContext;

    @GetMapping("/{id}")
    public IdentityDto getIdentityById(@PathVariable String id) {
        IdentityDto identity = identityMapContext.getIdentityById(id);
        if (identity == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Identity was not found");
        }
        return identity;
    }

    @GetMapping("/search")
    public List<IdentityDto> searchIdentities(@RequestParam String query) {
        return identityMapContext.searchByDisplayName(query);
    }
}
