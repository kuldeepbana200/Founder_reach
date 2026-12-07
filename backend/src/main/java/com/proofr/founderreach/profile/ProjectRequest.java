package com.proofr.founderreach.profile;

import jakarta.validation.constraints.Size;

public record ProjectRequest(
        @Size(max = 200) String title,
        @Size(max = 2000) String description,
        @Size(max = 1000) String technologies) {
}
