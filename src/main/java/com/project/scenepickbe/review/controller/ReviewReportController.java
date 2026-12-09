package com.project.scenepickbe.review.controller;

import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.User;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.project.scenepickbe.common.apiPayload.ApiResponse;
import com.project.scenepickbe.common.swagger.DocSuccess;
import com.project.scenepickbe.review.dto.request.ReviewReportRequest;
import com.project.scenepickbe.review.dto.response.ReviewReportResponse;
import com.project.scenepickbe.review.service.ReviewReportService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/reviews")
@RequiredArgsConstructor
@Tag(name = "Review", description = "리뷰 관련 API")
public class ReviewReportController {
	private final ReviewReportService reports;

	@PostMapping("/{reviewId}/reports")
	@Operation(summary = "리뷰 신고 접수", description = "타인의 리뷰를 신고합니다. 동일 리뷰 중복 신고는 409입니다.")
	@DocSuccess(ReviewReportResponse.class)
	public ResponseEntity<ApiResponse<?>> report(@PathVariable Long reviewId,
		@AuthenticationPrincipal User user, @RequestBody @Valid ReviewReportRequest request) {
		return ResponseEntity.ok(ApiResponse.onSuccess(reports.report(reviewId, user.getUsername(), request)));
	}

	// Database errors must not expose the saved evidence or SQL to the caller.
	@ExceptionHandler(DataAccessException.class)
	public ResponseEntity<ApiResponse<?>> storageFailure() {
		return ResponseEntity.internalServerError()
			.body(ApiResponse.onFailure("COMMON500", "신고 접수에 실패했습니다. 잠시 후 다시 시도해 주세요.", null));
	}
}
