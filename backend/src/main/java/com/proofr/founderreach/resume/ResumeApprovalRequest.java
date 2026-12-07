package com.proofr.founderreach.resume;

import com.proofr.founderreach.profile.ProfileRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record ResumeApprovalRequest(
        @NotNull @Valid ProfileRequest profile,
        @Size(max = 300) List<@NotBlank @Size(max = 160) String> approvedFieldPaths,
        @Size(max = 300) List<ResumeTypes.@Valid ReviewField> reviewFields) {
}       