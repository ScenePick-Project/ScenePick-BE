package com.project.scenepickbe.review.dao;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.project.scenepickbe.review.vo.ReviewReportVo;
import com.project.scenepickbe.review.vo.ReviewVo;

@Mapper
public interface ReviewReportDao {
	ReviewVo findReview(Long reviewId);

	List<String> lockActiveUsers(@Param("reporterId") String reporterId,
		@Param("authorId") String authorId);

	ReviewVo lockReview(Long reviewId);

	int insertReport(ReviewReportVo report);
}
