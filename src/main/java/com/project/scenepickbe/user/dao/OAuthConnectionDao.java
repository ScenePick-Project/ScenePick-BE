package com.project.scenepickbe.user.dao;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.project.scenepickbe.user.vo.UserVo;

@Mapper
public interface OAuthConnectionDao {

	List<String> selectProviders(@Param("userId") String userId);

	UserVo selectUser(@Param("provider") String provider, @Param("providerId") String providerId);

	void insert(@Param("userId") String userId, @Param("provider") String provider,
		@Param("providerId") String providerId);
}
