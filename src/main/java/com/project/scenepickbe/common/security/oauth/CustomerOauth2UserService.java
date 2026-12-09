package com.project.scenepickbe.common.security.oauth;

import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.stereotype.Service;

// OAuth2와 OIDC의 계정 저장은 공통 성공 핸들러에서 처리한다.
@Service
public class CustomerOauth2UserService extends DefaultOAuth2UserService {
}
