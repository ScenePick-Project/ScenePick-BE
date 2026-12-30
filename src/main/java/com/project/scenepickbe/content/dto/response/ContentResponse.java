package com.project.scenepickbe.content.dto.response;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.project.scenepickbe.content.enums.ContentType;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "ContentResponse", description = "작품 응답 DTO")
public class ContentResponse {

	@Schema(description = "별점을 남긴 회원이 있는 작품의 전체 기간 순위")
	public record RankedContent(Long contentId, String title, String posterImageUrl, ContentType contentType,
		@Schema(description = "회원별 평균 별점의 평균") BigDecimal averageRating,
		@Schema(description = "별점을 남긴 회원 수") Long ratingCount,
		@Schema(description = "별점 없는 리뷰를 포함한 리뷰 수") Long reviewCount,
		@Schema(description = "전체 평균을 반영한 순위 점수") BigDecimal rankingScore) {
	}

	@Schema(name = "ContentSummary", description = "작품 목록 항목")
	public record Summary(Long contentId, String title, String posterImageUrl, ContentType contentType) {
	}

	@Schema(name = "Basic", description = "작품 기본 정보")
	public record Basic(
		@Schema(description = "작품 ID")
		Long contentId,

		@Schema(description = "작품 제목")
		String title,

		@Schema(description = "포스터 이미지 URL")
		String posterImageUrl,

		@Schema(description = "줄거리 요약 (TV는 null)")
		String synopsis,

		@Schema(description = "장르 목록", example = "[\"ACTION\", \"ROMANCE\"]")
		List<String> genreList,

		@Schema(description = "기본 시즌 번호 (TV는 1, 영화는 null)")
		Integer defaultSeasonNo,

		@Schema(description = "시즌 리스트 (TV만 제공)")
		List<Season> seasonList
	) {
	}

	@Schema(name = "RatingSummary", description = "작품 리뷰 별점 집계")
	public record RatingSummary(
		@Schema(description = "평균 별점, 리뷰가 없으면 null. 미평가 리뷰는 0점으로 계산") BigDecimal averageRating,
		@Schema(description = "삭제되지 않은 전체 리뷰 수") Long ratingCount
	) {
	}

	@Schema(name = "Credit", description = "출연진 상세 정보")
	public record Credit(
		@Schema(description = "출연진 ID")
		Long creditId,

		@Schema(description = "활동명")
		String name,

		@Schema(description = "배역명")
		String charName,

		@Schema(description = "프로필 이미지 URL")
		String profileImageUrl
	) {
	}

	@Schema(name = "CreditList", description = "출연진 목록")
	public record CreditList(
		@Schema(description = "출연진 리스트")
		List<Credit> creditList
	) {
	}

	@Schema(name = "Season", description = "시즌 정보")
	public record Season(
		@Schema(description = "시즌 ID")
		Long seasonId,

		@Schema(description = "시즌 번호")
		Integer seasonNo,

		@Schema(description = "시즌 이름")
		String name,

		@Schema(description = "시즌 개요")
		String overview,

		@Schema(description = "시즌 포스터 이미지 URL")
		String posterImageUrl
	) {
	}

	@Schema(name = "SeasonList", description = "시즌 목록")
	public record SeasonList(
		@Schema(description = "시즌 리스트")
		List<Season> seasonList
	) {
	}

	@Schema(name = "Episode", description = "에피소드 상세 정보")
	public record Episode(
		@Schema(description = "에피소드 ID")
		Long episodeId,

		@Schema(description = "회차")
		Integer episodeNo,

		@Schema(description = "회차 제목")
		String title,

		@Schema(description = "회차 요약")
		String summary,

		@Schema(description = "회차 썸네일 이미지 URL")
		String stillImageUrl,

		@Schema(description = "방영일, yyyy-MM-dd (미확인 또는 미정이면 null)")
		LocalDate airDate
	) {
	}

	@Schema(name = "EpisodeList", description = "에피소드 목록")
	public record EpisodeList(
		@Schema(description = "에피소드 리스트")
		List<Episode> episodeList
	) {
	}
}
