package com.project.scenepickbe.content.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.project.scenepickbe.common.apiPayload.ApiResponse;
import com.project.scenepickbe.common.paging.CursorPaging;
import com.project.scenepickbe.common.swagger.DocSuccess;
import com.project.scenepickbe.content.dto.response.ContentResponse;
import com.project.scenepickbe.content.enums.ContentType;
import com.project.scenepickbe.content.service.ContentQueryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/contents")
@RequiredArgsConstructor
@Tag(name = "Content", description = "작품 관련 API")
public class ContentController {

	private final ContentQueryService contentQueryService;

	@Operation(summary = "전체 기간 작품 평점 순위", description = "유형별 상위 10개 작품을 조회합니다. 유형을 생략하면 영화와 드라마를 함께 집계합니다.")
	@SecurityRequirements
	@GetMapping("/ranking")
	public ResponseEntity<ApiResponse<List<ContentResponse.RankedContent>>> ranking(
		@RequestParam(required = false) ContentType contentType) {
		return ResponseEntity.ok(ApiResponse.onSuccess(contentQueryService.getRanking(contentType)));
	}

	@Operation(summary = "유형별 전체 작품 조회", description = "작품 ID 내림차순으로 기본 24개, 최대 48개를 조회합니다. 다음 요청에는 nextCursor를 cursorId로 전달합니다.")
	@SecurityRequirements
	@GetMapping("/browse")
	public ResponseEntity<ApiResponse<CursorPaging.Slice<ContentResponse.Summary, Long>>> browse(
		@RequestParam ContentType contentType, @RequestParam(required = false) Long cursorId,
		@RequestParam(required = false) Integer size) {
		return ResponseEntity.ok(ApiResponse.onSuccess(contentQueryService.browse(contentType, cursorId, size)));
	}

	@Operation(summary = "작품 기본정보 조회", description = "기본정보를 조회합니다.")
	@DocSuccess(ContentResponse.Basic.class)
	@GetMapping("/{contentId}")
	public ResponseEntity<ApiResponse<?>> getContentBasic(@PathVariable Long contentId) {
		return ResponseEntity.ok(ApiResponse.onSuccess(contentQueryService.getBasicInfo(contentId)));
	}

	@Operation(summary = "작품 리뷰 별점 집계 조회")
	@DocSuccess(ContentResponse.RatingSummary.class)
	@GetMapping("/{contentId}/rating-summary")
	public ResponseEntity<ApiResponse<?>> getRatingSummary(@PathVariable Long contentId) {
		return ResponseEntity.ok(ApiResponse.onSuccess(contentQueryService.getRatingSummary(contentId)));
	}

	@Operation(summary = "작품 출연진 조회", description = "영화 출연진 리스트를 조회합니다.")
	@GetMapping("/{contentId}/credits")
	@DocSuccess(ContentResponse.CreditList.class)
	public ResponseEntity<ApiResponse<?>> getContentCreditList(@PathVariable Long contentId) {
		return ResponseEntity.ok(ApiResponse.onSuccess(contentQueryService.getCredits(contentId)));
	}

	@Operation(summary = "작품 시즌 에피소드 조회", description = "시즌 에피소드 리스트를 조회합니다.")
	@GetMapping("/{contentId}/seasons/{seasonNo}/episodes")
	@DocSuccess(ContentResponse.EpisodeList.class)
	public ResponseEntity<ApiResponse<?>> getContentSeasonEpisodeList(@PathVariable Long contentId,
		@PathVariable Integer seasonNo) {
		return ResponseEntity.ok(ApiResponse.onSuccess(contentQueryService.getEpisodes(contentId, seasonNo)));
	}

	@Operation(summary = "작품 시즌 조회", description = "시즌 리스트를 조회합니다.")
	@GetMapping("/{contentId}/seasons")
	@DocSuccess(ContentResponse.SeasonList.class)
	public ResponseEntity<ApiResponse<?>> getContentSeasonList(@PathVariable Long contentId) {
		return ResponseEntity.ok(ApiResponse.onSuccess(contentQueryService.getSeasons(contentId)));
	}

	@Operation(summary = "작품 시즌 출연진 조회", description = "TV 시즌별 출연진 리스트를 조회합니다.")
	@GetMapping("/{contentId}/seasons/{seasonNo}/credits")
	@DocSuccess(ContentResponse.CreditList.class)
	public ResponseEntity<ApiResponse<?>> getContentSeasonCreditList(@PathVariable Long contentId,
		@PathVariable Integer seasonNo) {
		return ResponseEntity.ok(ApiResponse.onSuccess(contentQueryService.getSeasonCredits(contentId, seasonNo)));
	}
}
