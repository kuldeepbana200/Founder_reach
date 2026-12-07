package com.proofr.founderreach.discovery;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/discovery")
public class UnifiedDiscoveryController {
    private final DiscoverySearchService searchService;

    public UnifiedDiscoveryController(DiscoverySearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/unified")
    public DiscoverySearchTypes.SearchResponse unified(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "ALL") String type,
            @RequestParam(defaultValue = "") String industry,
            @RequestParam(defaultValue = "") String location,
            @RequestParam(defaultValue = "") String role,
            @RequestParam(defaultValue = "") String skill,
            @RequestParam(defaultValue = "20") int limit) {
        return searchService.unified(q, type, industry, location, role, skill, limit);
    }
}
