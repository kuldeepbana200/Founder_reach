package com.proofr.founderreach.discovery;

import com.proofr.founderreach.profile.ProfileResponse;
import com.proofr.founderreach.profile.ProfileService;
import com.proofr.founderreach.workspace.MatchService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/discovery")
public class DiscoveryController {
    private final ProfileService profileService;
    private final MatchService matchService;

    public DiscoveryController(ProfileService profileService, MatchService matchService) {
        this.profileService = profileService;
        this.matchService = matchService;
    }

    @GetMapping("/matches")
    public List<DiscoveryCandidate> matches() {
        ProfileResponse profile = profileService.getProfile();
        if (profile == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Save your profile before searching for matches.");
        return matchService.sharedRecommendations();
    }

}
