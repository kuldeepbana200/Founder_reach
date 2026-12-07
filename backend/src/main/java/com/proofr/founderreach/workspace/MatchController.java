package com.proofr.founderreach.workspace;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches")
public class MatchController {
    private final MatchService service;
    public MatchController(MatchService service) { this.service = service; }

    @GetMapping
    public List<FounderMatch> matches() { return service.matches(); }
}
