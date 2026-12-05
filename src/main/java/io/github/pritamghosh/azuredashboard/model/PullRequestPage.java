package io.github.pritamghosh.azuredashboard.model;

import java.util.List;

public record PullRequestPage(
        List<PullRequestDto> items,
        int page,
        int pageSize,
        boolean hasNext) {

    public PullRequestPage {
        items = List.copyOf(items);
    }
}
