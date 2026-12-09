package com.project.scenepickbe.review.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ReviewReportRequest(
	@NotNull @Pattern(regexp = "SPOILER|INAPPROPRIATE|ADVERTISEMENT") String reason
) {
}
