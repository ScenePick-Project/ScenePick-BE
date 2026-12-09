package com.project.scenepickbe.review.service;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.project.scenepickbe.common.apiPayload.code.exception.GeneralException;
import com.project.scenepickbe.common.apiPayload.code.status.ErrorStatus;
import com.project.scenepickbe.review.dao.ReviewReportDao;
import com.project.scenepickbe.review.dto.request.ReviewReportRequest;
import com.project.scenepickbe.review.dto.response.ReviewReportResponse;
import com.project.scenepickbe.review.vo.ReviewReportVo;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ReviewReportService {
	private final ReviewReportDao reports;

	@Transactional
	public ReviewReportResponse report(Long reviewId, String reporterId, ReviewReportRequest request) {
		var initial = reports.findReview(reviewId);
		if (initial == null) {
			throw new GeneralException(ErrorStatus.REVIEW_NOT_FOUND);
		}
		if (reporterId.equals(initial.getUserId())) {
			throw new GeneralException(ErrorStatus.REVIEW_REPORT_SELF);
		}
		var activeUsers = reports.lockActiveUsers(reporterId, initial.getUserId());
		if (!activeUsers.contains(reporterId)) {
			throw new GeneralException(ErrorStatus._UNAUTHORIZED);
		}
		if (!activeUsers.contains(initial.getUserId())) {
			throw new GeneralException(ErrorStatus.REVIEW_NOT_FOUND);
		}
		var review = reports.lockReview(reviewId);
		if (review == null) {
			throw new GeneralException(ErrorStatus.REVIEW_NOT_FOUND);
		}
		var report = new ReviewReportVo();
		report.setReviewId(reviewId);
		report.setReporterId(reporterId);
		report.setReportedUserId(review.getUserId());
		report.setReviewBody(review.getReviewBody());
		report.setReason(request.reason());
		try {
			if (reports.insertReport(report) != 1 || report.getReportId() == null) {
				throw new IllegalStateException("Report was not saved");
			}
		} catch (DuplicateKeyException e) {
			throw new GeneralException(ErrorStatus.REVIEW_REPORT_DUPLICATE);
		}
		return new ReviewReportResponse(report.getReportId());
	}
}
