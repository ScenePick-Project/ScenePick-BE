package com.project.scenepickbe.user.dao;

import com.project.scenepickbe.user.vo.UserVo;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UserDao {

	@Select("SELECT COUNT(*) FROM USERS WHERE USER_ID = #{userId} AND DEL_YN = 'N' AND BAN_YN = 'N'")
	boolean isActive(@Param("userId") String userId);

	int withdraw(@Param("userId") String userId);

	UserVo selectUserById(@Param("userId") String userId);

	int updatePassword(@Param("userId") String userId, @Param("currentPassword") String currentPassword,
		@Param("newPassword") String newPassword);

	// 회원가입
	void insertUser(@Param("vo") UserVo vo);

	// 아이디 중복 확인
	boolean existsByUserId(@Param("userId") String userId);

	// 이메일 중복 확인
	boolean existsByEmail(@Param("email") String email);

	// 회원 로그인 정보 조회
	UserVo selectUser(@Param("loginId") String loginId);

	// 소셜 정보로 사용자 조회
	UserVo selectUserByProvider(@Param("provider") String provider, @Param("providerId") String providerId);
}
