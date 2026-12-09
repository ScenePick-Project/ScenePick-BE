package com.project.scenepickbe.review.vo;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ReviewReportVo {
	private Long reportId;
	private Long reviewId;
	private String reporterId;
	private String reportedUserId;
	private String reviewBody;
	private String reason;
}
