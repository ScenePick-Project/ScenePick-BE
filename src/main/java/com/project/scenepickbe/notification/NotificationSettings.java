package com.project.scenepickbe.notification;

import jakarta.validation.constraints.NotNull;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record NotificationSettings(
	@NotNull Boolean reviewLikeEnabled,
	@NotNull Boolean reviewBookmarkEnabled
) {
}
